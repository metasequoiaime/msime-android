#include "msime/resources/packed_dictionary.h"

#include <algorithm>
#include <array>
#include <cstring>
#include <limits>
#include <queue>

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace msime::resources {

namespace {

constexpr char kMagic[8] = {'M', 'S', 'D', 'I', 'C', 'T', '\0', '\0'};
constexpr uint32_t kVersion = 1;
constexpr size_t kHeaderSize = 56;
constexpr size_t kSectionSize = 24;
constexpr size_t kCrcOffset = 52;
constexpr size_t kBlockKeys = 16;
constexpr size_t kBlockTexts = 16;
constexpr size_t kFanout = 64;
constexpr size_t kIdWidth = 3;

constexpr uint32_t kHasFlags = 1;
constexpr uint32_t kHasNotes = 2;
constexpr uint32_t kHasAliases = 4;

enum SectionId {
    kWeights = 1,
    kEntries,
    kKeyBlocks,
    kKeyData,
    kKeyMax,
    kTextBlocks,
    kTextData,
    kReverse,
    kAliasBlocks,
    kAliasData,
    kAliasPostings,
    kSectionEnd,
};

uint32_t read_le(const unsigned char *p, size_t width) {
    uint32_t value = 0;
    for (size_t i = 0; i < width; ++i) value |= static_cast<uint32_t>(p[i]) << (8 * i);
    return value;
}

uint32_t read_u32(const unsigned char *p) {
    return read_le(p, 4);
}

uint64_t read_u64(const unsigned char *p) {
    return static_cast<uint64_t>(read_u32(p)) | (static_cast<uint64_t>(read_u32(p + 4)) << 32);
}

using CrcTables = std::array<std::array<uint32_t, 256>, 8>;

CrcTables make_crc_tables() {
    CrcTables tables{};
    for (uint32_t i = 0; i < 256; ++i) {
        uint32_t crc = i;
        for (int bit = 0; bit < 8; ++bit) crc = (crc >> 1) ^ ((crc & 1) ? 0xEDB88320u : 0u);
        tables[0][i] = crc;
    }
    for (size_t slice = 1; slice < 8; ++slice) {
        for (size_t i = 0; i < 256; ++i) {
            tables[slice][i] = (tables[slice - 1][i] >> 8) ^ tables[0][tables[slice - 1][i] & 0xFF];
        }
    }
    return tables;
}

uint32_t crc32_update(uint32_t crc, const unsigned char *data, size_t size) {
    static const CrcTables t = make_crc_tables();
    crc = ~crc;
    while (size >= 8) {
        const uint32_t low = read_u32(data) ^ crc;
        const uint32_t high = read_u32(data + 4);
        crc = t[7][low & 0xFF] ^ t[6][(low >> 8) & 0xFF] ^ t[5][(low >> 16) & 0xFF] ^ t[4][low >> 24] ^
              t[3][high & 0xFF] ^ t[2][(high >> 8) & 0xFF] ^ t[1][(high >> 16) & 0xFF] ^ t[0][high >> 24];
        data += 8;
        size -= 8;
    }
    while (size-- > 0) crc = (crc >> 8) ^ t[0][(crc ^ *data++) & 0xFF];
    return ~crc;
}

bool read_varint(const unsigned char *data, size_t size, size_t &offset, size_t &value) {
    value = 0;
    for (int shift = 0; shift < 32; shift += 7) {
        if (offset >= size) return false;
        const unsigned char byte = data[offset++];
        value |= static_cast<size_t>(byte & 0x7F) << shift;
        if (byte < 0x80) return true;
    }
    return false;
}

bool read_front_coded(const unsigned char *data, size_t size, size_t &offset, std::string &current) {
    size_t shared = 0;
    size_t length = 0;
    if (!read_varint(data, size, offset, shared) || !read_varint(data, size, offset, length)) return false;
    if (shared > current.size() || length > size - offset) return false;
    current.resize(shared);
    current.append(reinterpret_cast<const char *>(data + offset), length);
    offset += length;
    return true;
}

bool read_block_head(const unsigned char *data, size_t size, size_t offset, std::string_view &out) {
    size_t shared = 0;
    size_t length = 0;
    if (!read_varint(data, size, offset, shared) || !read_varint(data, size, offset, length)) return false;
    if (shared != 0 || length > size - offset) return false;
    out = std::string_view(reinterpret_cast<const char *>(data + offset), length);
    return true;
}

bool starts_with(std::string_view text, std::string_view prefix) {
    return text.substr(0, prefix.size()) == prefix;
}

size_t blocks_for(size_t items, size_t per_block) {
    return items / per_block + (items % per_block ? 1 : 0);
}

struct Level {
    size_t offset;
    size_t size;
    size_t span;
};

std::vector<Level> max_levels(size_t block_count) {
    std::vector<Level> levels;
    for (size_t size = block_count, offset = 0, span = 1;; size = blocks_for(size, kFanout), span *= kFanout) {
        levels.push_back({offset, size, span});
        offset += size;
        if (size <= kFanout) return levels;
    }
}

} // namespace

size_t PackedDictionary::KeyIndex::block_count() const {
    return blocks_for(key_count, kBlockKeys);
}

void PackedDictionary::close() {
    if (base_) munmap(const_cast<unsigned char *>(base_), length_);
    base_ = nullptr;
    length_ = 0;
    entry_count_ = 0;
    text_count_ = 0;
    weight_count_ = 0;
    codes_ = {};
    aliases_ = {};
}

OpenResult PackedDictionary::open(const std::string &path, Integrity integrity) {
    close();
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return OpenResult::kUnreadable;
    struct stat info {};
    if (fstat(fd, &info) != 0 || !S_ISREG(info.st_mode)) {
        ::close(fd);
        return OpenResult::kUnreadable;
    }
    if (info.st_size == 0) {
        ::close(fd);
        return OpenResult::kTruncated;
    }
    void *mapped = mmap(nullptr, static_cast<size_t>(info.st_size), PROT_READ, MAP_PRIVATE, fd, 0);
    ::close(fd);
    if (mapped == MAP_FAILED) return OpenResult::kUnreadable;
    base_ = static_cast<const unsigned char *>(mapped);
    length_ = static_cast<size_t>(info.st_size);
    const OpenResult result = parse(integrity);
    if (result != OpenResult::kOk) close();
    return result;
}

OpenResult PackedDictionary::parse(Integrity integrity) {
    if (std::memcmp(base_, kMagic, std::min(length_, sizeof kMagic)) != 0) return OpenResult::kNotADictionary;
    if (length_ < kHeaderSize) return OpenResult::kTruncated;
    if (read_u32(base_ + 8) != kVersion) return OpenResult::kUnsupportedVersion;
    const uint64_t declared = read_u64(base_ + 40);
    if (declared > length_) return OpenResult::kTruncated;
    if (declared < length_) return OpenResult::kCorrupt;
    if (integrity == Integrity::kVerify) {
        const unsigned char zero[4] = {0, 0, 0, 0};
        uint32_t crc = crc32_update(0, base_, kCrcOffset);
        crc = crc32_update(crc, zero, sizeof zero);
        crc = crc32_update(crc, base_ + kCrcOffset + 4, length_ - kCrcOffset - 4);
        if (crc != read_u32(base_ + kCrcOffset)) return OpenResult::kCorrupt;
    }

    flags_ = read_u32(base_ + 12);
    entry_count_ = read_u32(base_ + 16);
    codes_.key_count = read_u32(base_ + 20);
    text_count_ = read_u32(base_ + 24);
    aliases_.key_count = read_u32(base_ + 28);
    weight_width_ = base_[32];
    weight_count_ = read_u32(base_ + 36);
    const size_t section_count = read_u32(base_ + 48);
    if ((weight_width_ != 2 && weight_width_ != 4) || base_[33] != kIdWidth || base_[34] != kBlockKeys) {
        return OpenResult::kCorrupt;
    }
    if (section_count > (length_ - kHeaderSize) / kSectionSize) return OpenResult::kCorrupt;

    Span sections[kSectionEnd];
    for (size_t i = 0; i < section_count; ++i) {
        const unsigned char *row = base_ + kHeaderSize + i * kSectionSize;
        const uint32_t id = read_u32(row);
        const uint64_t offset = read_u64(row + 8);
        const uint64_t size = read_u64(row + 16);
        if (offset > length_ || size > length_ - offset) return OpenResult::kCorrupt;
        if (id > 0 && id < kSectionEnd) sections[id] = {base_ + offset, static_cast<size_t>(size)};
    }
    weights_ = sections[kWeights];
    entries_ = sections[kEntries];
    codes_.blocks = sections[kKeyBlocks];
    codes_.keys = sections[kKeyData];
    codes_.posting_count = entry_count_;
    key_max_ = sections[kKeyMax];
    text_blocks_ = sections[kTextBlocks];
    text_data_ = sections[kTextData];
    reverse_ = sections[kReverse];
    aliases_.blocks = sections[kAliasBlocks];
    aliases_.keys = sections[kAliasData];
    alias_postings_ = sections[kAliasPostings];
    aliases_.posting_count = alias_postings_.size / kIdWidth;

    stride_ = kIdWidth + weight_width_ + ((flags_ & kHasFlags) ? 1 : 0) + ((flags_ & kHasNotes) ? kIdWidth : 0);
    const Level top = max_levels(codes_.block_count()).back();
    const bool sized = weights_.size == weight_count_ * 8 && entries_.size == entry_count_ * stride_ &&
                       codes_.blocks.size == (codes_.block_count() + 1) * 8 &&
                       key_max_.size == (top.offset + top.size) * 4 &&
                       text_blocks_.size == (blocks_for(text_count_, kBlockTexts) + 1) * 4 &&
                       reverse_.size == entry_count_ * kIdWidth &&
                       (!(flags_ & kHasAliases) || aliases_.blocks.size == (aliases_.block_count() + 1) * 8);
    if (!sized) return OpenResult::kCorrupt;
    if (!(flags_ & kHasAliases)) aliases_ = {};
    return OpenResult::kOk;
}

bool PackedDictionary::block_start(const KeyIndex &index, size_t block, std::string_view &key) const {
    const size_t offset = read_u32(index.blocks.data + block * 8);
    return read_block_head(index.keys.data, index.keys.size, offset, key);
}

template <class Visit>
void PackedDictionary::walk_block(const KeyIndex &index, size_t block, std::string &code, Visit visit) const {
    const size_t count = std::min(kBlockKeys, index.key_count - block * kBlockKeys);
    size_t offset = read_u32(index.blocks.data + block * 8);
    size_t first = read_u32(index.blocks.data + block * 8 + 4);
    code.clear();
    for (size_t i = 0; i < count; ++i) {
        size_t members = 0;
        if (!read_front_coded(index.keys.data, index.keys.size, offset, code) ||
            !read_varint(index.keys.data, index.keys.size, offset, members)) {
            return;
        }
        if (first > index.posting_count || members > index.posting_count - first) return;
        if (!visit(first, members)) return;
        first += members;
    }
}

std::vector<PackedDictionary::Key> PackedDictionary::block_keys(const KeyIndex &index, size_t block) const {
    std::vector<Key> keys;
    keys.reserve(kBlockKeys);
    std::string code;
    walk_block(index, block, code, [&](size_t first, size_t count) {
        keys.push_back({code, first, count});
        return true;
    });
    return keys;
}

size_t PackedDictionary::block_at_or_before(const KeyIndex &index, std::string_view code) const {
    size_t low = 0;
    size_t high = index.block_count();
    while (low < high) {
        const size_t middle = low + (high - low) / 2;
        std::string_view head;
        if (block_start(index, middle, head) && head <= code) {
            low = middle + 1;
        } else {
            high = middle;
        }
    }
    return low == 0 ? index.block_count() : low - 1;
}

bool PackedDictionary::find(const KeyIndex &index, std::string_view code, Key &out) const {
    const size_t block = block_at_or_before(index, code);
    if (block >= index.block_count()) return false;
    std::string current;
    bool found = false;
    walk_block(index, block, current, [&](size_t first, size_t count) {
        if (current < code) return true;
        found = current == code;
        if (found) out = {current, first, count};
        return false;
    });
    return found;
}

bool PackedDictionary::text_at(uint32_t id, std::string &out) const {
    if (id >= text_count_) return false;
    size_t offset = read_u32(text_blocks_.data + id / kBlockTexts * 4);
    out.clear();
    for (size_t i = 0; i <= id % kBlockTexts; ++i) {
        if (!read_front_coded(text_data_.data, text_data_.size, offset, out)) return false;
    }
    return true;
}

uint32_t PackedDictionary::text_id_of(size_t index) const {
    return read_le(entries_.data + index * stride_, kIdWidth);
}

uint32_t PackedDictionary::weight_id_of(size_t index) const {
    return read_le(entries_.data + index * stride_ + kIdWidth, weight_width_);
}

bool PackedDictionary::read_entry(size_t index, PackedEntry &out) const {
    if (index >= entry_count_) return false;
    const uint32_t weight_id = weight_id_of(index);
    if (weight_id >= weight_count_ || !text_at(text_id_of(index), out.text)) return false;
    out.weight = static_cast<int64_t>(read_u64(weights_.data + size_t{weight_id} * 8));
    const unsigned char *cursor = entries_.data + index * stride_ + kIdWidth + weight_width_;
    if (flags_ & kHasFlags) out.flags = *cursor++;
    if (flags_ & kHasNotes) {
        const uint32_t note = read_le(cursor, kIdWidth);
        if (note != 0 && !text_at(note - 1, out.note)) return false;
    }
    return true;
}

bool PackedDictionary::code_of(size_t index, std::string &out) const {
    KeyBlock cache;
    return code_of(index, out, cache);
}

bool PackedDictionary::code_of(size_t index, std::string &out, KeyBlock &cache) const {
    size_t low = 0;
    size_t high = codes_.block_count();
    while (low < high) {
        const size_t middle = low + (high - low) / 2;
        if (read_u32(codes_.blocks.data + middle * 8 + 4) <= index) {
            low = middle + 1;
        } else {
            high = middle;
        }
    }
    if (low == 0) return false;
    if (cache.block != low - 1) cache = {low - 1, block_keys(codes_, low - 1)};
    for (const auto &key : cache.keys) {
        if (index >= key.first && index - key.first < key.count) {
            out = key.code;
            return true;
        }
    }
    return false;
}

bool PackedDictionary::has_prefix(std::string_view prefix) const {
    if (!is_open() || codes_.block_count() == 0) return false;
    size_t block = block_at_or_before(codes_, prefix);
    if (block >= codes_.block_count()) block = 0;
    std::string code;
    bool reached = false;
    bool starts = false;
    for (size_t i = block; !reached && i < codes_.block_count() && i < block + 2; ++i) {
        walk_block(codes_, i, code, [&](size_t, size_t) {
            reached = code >= prefix;
            if (reached) starts = starts_with(code, prefix);
            return !reached;
        });
    }
    return starts;
}

int64_t PackedDictionary::weight_at_rank(size_t rank) const {
    if (!is_open() || rank >= entry_count_) return 0;
    std::vector<int64_t> weights;
    weights.reserve(entry_count_);
    for (size_t i = 0; i < entry_count_; ++i) {
        weights.push_back(static_cast<int64_t>(read_u64(weights_.data + size_t{weight_id_of(i)} * 8)));
    }
    const auto found = weights.begin() + static_cast<std::ptrdiff_t>(rank);
    std::nth_element(weights.begin(), found, weights.end(), std::greater<int64_t>());
    return *found;
}

std::vector<std::string> PackedDictionary::heaviest_texts(size_t limit) const {
    std::vector<std::string> texts;
    if (!is_open() || limit == 0) return texts;
    const int64_t lightest = limit < entry_count_ ? weight_at_rank(limit - 1) : std::numeric_limits<int64_t>::min();
    std::vector<uint32_t> ids;
    for (size_t i = 0; i < entry_count_; ++i) {
        const uint32_t weight_id = weight_id_of(i);
        if (weight_id >= weight_count_) continue;
        if (static_cast<int64_t>(read_u64(weights_.data + size_t{weight_id} * 8)) >= lightest) {
            ids.push_back(text_id_of(i));
        }
    }
    std::sort(ids.begin(), ids.end());
    ids.erase(std::unique(ids.begin(), ids.end()), ids.end());
    texts.reserve(ids.size());
    std::string text;
    for (const uint32_t id : ids) {
        if (text_at(id, text)) texts.push_back(text);
    }
    return texts;
}

std::vector<PackedEntry> PackedDictionary::lookup(std::string_view code, size_t limit) const {
    std::vector<PackedEntry> result;
    Key key;
    if (!is_open() || !find(codes_, code, key)) return result;
    for (size_t i = 0; i < key.count && result.size() < limit; ++i) {
        PackedEntry entry;
        entry.code = key.code;
        if (read_entry(key.first + i, entry)) result.push_back(std::move(entry));
    }
    return result;
}

std::vector<PackedEntry> PackedDictionary::lookup_alias(std::string_view alias, size_t limit,
                                                        const CodeFilter &accept) const {
    std::vector<PackedEntry> result;
    Key key;
    if (!is_open() || !(flags_ & kHasAliases) || !find(aliases_, alias, key)) return result;
    KeyBlock cache;
    for (size_t i = 0; i < key.count && result.size() < limit; ++i) {
        const size_t index = read_le(alias_postings_.data + (key.first + i) * kIdWidth, kIdWidth);
        PackedEntry entry;
        if (!code_of(index, entry.code, cache) || (accept && !accept(entry.code))) continue;
        if (read_entry(index, entry)) result.push_back(std::move(entry));
    }
    return result;
}

std::vector<PackedEntry> PackedDictionary::lookup_prefix(std::string_view prefix, size_t limit,
                                                         const CodeFilter &accept) const {
    std::vector<PackedEntry> result;
    if (!is_open() || limit == 0 || codes_.block_count() == 0) return result;

    size_t low = block_at_or_before(codes_, prefix);
    if (low >= codes_.block_count()) low = 0;
    size_t high = codes_.block_count();
    for (size_t left = low; left < high;) {
        const size_t middle = left + (high - left) / 2;
        std::string_view head;
        if (block_start(codes_, middle, head) && head.substr(0, prefix.size()) <= prefix) {
            left = middle + 1;
        } else {
            high = middle;
        }
    }

    struct Item {
        uint32_t weight;
        size_t order;
        int level;
        size_t position;
        size_t code;
        bool operator<(const Item &other) const {
            if (weight != other.weight) return weight < other.weight;
            return order > other.order;
        }
    };
    constexpr int kEntry = -1;
    const std::vector<Level> levels = max_levels(codes_.block_count());
    std::priority_queue<Item> queue;
    std::vector<std::string> codes;

    const auto push_node = [&](int level, size_t position) {
        const uint32_t weight = read_u32(key_max_.data + (levels[level].offset + position) * 4);
        const size_t order = read_u32(codes_.blocks.data + position * levels[level].span * 8 + 4);
        queue.push({weight, order, level, position, 0});
    };

    for (size_t block = low; block < high;) {
        int level = 0;
        while (level + 1 < static_cast<int>(levels.size()) && block % levels[level + 1].span == 0 &&
               block + levels[level + 1].span <= high) {
            ++level;
        }
        push_node(level, block / levels[level].span);
        block += levels[level].span;
    }

    while (!queue.empty() && result.size() < limit) {
        const Item item = queue.top();
        queue.pop();
        if (item.level > 0) {
            const size_t first = item.position * kFanout;
            const size_t last = std::min(first + kFanout, levels[item.level - 1].size);
            for (size_t child = first; child < last; ++child) push_node(item.level - 1, child);
        } else if (item.level == 0) {
            for (auto &key : block_keys(codes_, item.position)) {
                if (!starts_with(key.code, prefix) || (accept && !accept(key.code))) continue;
                for (size_t index = key.first; index < key.first + key.count; ++index) {
                    queue.push({weight_id_of(index), index, kEntry, index, codes.size()});
                }
                codes.push_back(std::move(key.code));
            }
        } else {
            PackedEntry entry;
            entry.code = codes[item.code];
            if (read_entry(item.position, entry)) result.push_back(std::move(entry));
        }
    }
    return result;
}

std::vector<PackedEntry> PackedDictionary::lookup_text(std::string_view text, size_t limit) const {
    std::vector<PackedEntry> result;
    if (!is_open()) return result;

    size_t low = 0;
    size_t high = blocks_for(text_count_, kBlockTexts);
    while (low < high) {
        const size_t middle = low + (high - low) / 2;
        std::string_view head;
        const size_t offset = read_u32(text_blocks_.data + middle * 4);
        if (read_block_head(text_data_.data, text_data_.size, offset, head) && head <= text) {
            low = middle + 1;
        } else {
            high = middle;
        }
    }
    if (low == 0) return result;
    const size_t block = low - 1;
    size_t offset = read_u32(text_blocks_.data + block * 4);
    std::string current;
    size_t id = block * kBlockTexts;
    for (;; ++id) {
        if (id >= text_count_ || id >= (block + 1) * kBlockTexts ||
            !read_front_coded(text_data_.data, text_data_.size, offset, current)) {
            return result;
        }
        if (current == text) break;
    }

    const auto entry_at = [&](size_t position) {
        return static_cast<size_t>(read_le(reverse_.data + position * kIdWidth, kIdWidth));
    };
    size_t first = 0;
    size_t last = entry_count_;
    while (first < last) {
        const size_t middle = first + (last - first) / 2;
        const size_t index = entry_at(middle);
        if (index < entry_count_ && text_id_of(index) < id) {
            first = middle + 1;
        } else {
            last = middle;
        }
    }
    for (size_t position = first; position < entry_count_ && result.size() < limit; ++position) {
        const size_t index = entry_at(position);
        if (index >= entry_count_ || text_id_of(index) != id) break;
        PackedEntry entry;
        if (read_entry(index, entry) && code_of(index, entry.code)) result.push_back(std::move(entry));
    }
    return result;
}

} // namespace msime::resources
