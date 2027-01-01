#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>
#include <string_view>
#include <vector>

namespace msime::resources {

struct PackedEntry {
    std::string code;
    std::string text;
    std::string note;
    int64_t weight = 0;
    uint8_t flags = 0;
};

enum class OpenResult { kOk, kUnreadable, kNotADictionary, kUnsupportedVersion, kTruncated, kCorrupt };

enum class Integrity { kVerify, kAssumeVerified };

using CodeFilter = std::function<bool(std::string_view code)>;

class PackedDictionary {
  public:
    PackedDictionary() = default;
    ~PackedDictionary() { close(); }
    PackedDictionary(const PackedDictionary &) = delete;
    PackedDictionary &operator=(const PackedDictionary &) = delete;

    OpenResult open(const std::string &path, Integrity integrity = Integrity::kVerify);
    void close();
    bool is_open() const { return base_ != nullptr; }
    size_t size() const { return entry_count_; }

    std::vector<PackedEntry> lookup(std::string_view code, size_t limit) const;
    std::vector<PackedEntry> lookup_alias(std::string_view alias, size_t limit, const CodeFilter &accept = {}) const;
    std::vector<PackedEntry> lookup_prefix(std::string_view prefix, size_t limit, const CodeFilter &accept = {}) const;
    bool has_prefix(std::string_view prefix) const;
    std::vector<PackedEntry> lookup_text(std::string_view text, size_t limit) const;
    int64_t weight_at_rank(size_t rank) const;
    std::vector<std::string> heaviest_texts(size_t limit) const;

  private:
    struct Span {
        const unsigned char *data = nullptr;
        size_t size = 0;
    };
    struct KeyIndex {
        Span blocks;
        Span keys;
        size_t key_count = 0;
        size_t posting_count = 0;
        size_t block_count() const;
    };
    struct Key {
        std::string code;
        size_t first = 0;
        size_t count = 0;
    };

    OpenResult parse(Integrity integrity);
    template <class Visit> void walk_block(const KeyIndex &index, size_t block, std::string &code, Visit visit) const;
    std::vector<Key> block_keys(const KeyIndex &index, size_t block) const;
    bool block_start(const KeyIndex &index, size_t block, std::string_view &key) const;
    size_t block_at_or_before(const KeyIndex &index, std::string_view code) const;
    bool find(const KeyIndex &index, std::string_view code, Key &out) const;
    bool text_at(uint32_t id, std::string &out) const;
    bool read_entry(size_t index, PackedEntry &out) const;
    uint32_t text_id_of(size_t index) const;
    uint32_t weight_id_of(size_t index) const;
    struct KeyBlock {
        size_t block = static_cast<size_t>(-1);
        std::vector<Key> keys;
    };
    bool code_of(size_t index, std::string &out) const;
    bool code_of(size_t index, std::string &out, KeyBlock &cache) const;

    const unsigned char *base_ = nullptr;
    size_t length_ = 0;
    size_t entry_count_ = 0;
    size_t text_count_ = 0;
    size_t weight_count_ = 0;
    size_t weight_width_ = 0;
    size_t stride_ = 0;
    uint32_t flags_ = 0;
    KeyIndex codes_;
    KeyIndex aliases_;
    Span weights_;
    Span entries_;
    Span key_max_;
    Span text_blocks_;
    Span text_data_;
    Span reverse_;
    Span alias_postings_;
};

} // namespace msime::resources
