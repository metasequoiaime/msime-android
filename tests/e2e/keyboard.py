
def _row(*items):
    return list(items)


def _chars(text):
    return [(c, 1.0) for c in text]


WIDE = 55 / 35

QWERTY = [
    _chars("qwertyuiop"),
    _chars("asdfghjkl"),
    [("shift", WIDE)] + _chars("zxcvbnm") + [("delete", WIDE)],
    _row(("symbols", WIDE), (",", 1.0), ("lang", 1.0), ("space", 157 / 35), (".", 1.0), ("enter", WIDE)),
]

NINE = [
    _chars("123"),
    _chars("456"),
    _chars("789"),
    _row(("lang2", 1.2), ("0", 1.0), ("delete", 1.2)),
    _row(("symbols", 1.4), ("lang", 1.0), ("space", 3.2), (".", 1.0), ("enter", 1.4)),
]

ZHUYIN = [
    _chars("ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ"),
    _chars("ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ"),
    _chars("ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ"),
    _chars("ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ"),
    _row(("lang", 1.2), ("symbols", 1.1), (",", 1.0), ("space", 2.6), (".", 1.0), ("enter", 1.3), ("delete", 1.4)),
]

LAYOUTS = {"qwerty": QWERTY, "nine": NINE, "zhuyin": ZHUYIN}


def key_rects(layout, bounds, density):
    x0, y0, x1, y1 = bounds
    width, height = x1 - x0, y1 - y0

    def dp(value):
        return value * density

    usable = height - dp(5)
    rows = LAYOUTS[layout]
    out = {}
    if layout == "qwerty":
        side, hgap, vgap = dp(5), dp(6), dp(12)
        unit = (width - side * 2 - hgap * 9) / 10
        row_height = (usable - vgap * 3) / 4
        for r, row in enumerate(rows):
            y = r * (row_height + vgap)
            row_width = unit * sum(w for _, w in row) + hgap * (len(row) - 1)
            x = (width - row_width) / 2
            for name, weight in row:
                out[name] = (x0 + x, y0 + y, x0 + x + unit * weight, y0 + y + row_height)
                x += unit * weight + hgap
        return out
    pad, vgap = dp(6), dp(10)
    row_height = (usable - vgap * (len(rows) - 1)) / len(rows)
    for r, row in enumerate(rows):
        inner = width - pad * 2 - pad * (len(row) - 1)
        total = sum(w for _, w in row)
        x, y = pad, r * (row_height + vgap)
        for name, weight in row:
            key_width = inner * weight / total
            out[name] = (x0 + x, y0 + y, x0 + x + key_width, y0 + y + row_height)
            x += key_width + pad
    return out


def center(rect):
    return (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2


def candidate_point(bounds, density, index, page):
    x0, y0, x1, y1 = bounds
    width = x1 - x0
    page_size = max(4, min(8, int((width - 47 * density) / (60 * density) + 0.5)))
    if index >= page_size:
        raise ValueError(f"slot {index} is outside a page of {page_size}")
    y = (y0 + y1) / 2
    left = 24 * density if page > 0 else 0
    cell = (width - 68 * density - left) / page_size
    return x0 + left + (index + 0.5) * cell, y


def candidate_button(bounds, density, name):
    x0, y0, x1, y1 = bounds
    x = {"prev": x0 + 12 * density, "next": x1 - 56 * density, "expand": x1 - 22 * density}[name]
    return x, (y0 + y1) / 2


def expanded_point(bounds, density, target, columns=4):
    x0, y0, x1, y1 = bounds
    header = 42 * density
    buttons = {
        "prev": x0 + 25 * density,
        "next": x0 + 109 * density,
        "delete": x1 - 67 * density,
        "close": x1 - 25 * density,
    }
    if target in buttons:
        return buttons[target], y0 + header / 2
    top = y0 + header + density
    cell_width = (x1 - x0) / columns
    cell_height = (y1 - top) / 5
    row, column = divmod(target, columns)
    return x0 + (column + 0.5) * cell_width, top + (row + 0.5) * cell_height


def alt_point(overlay, key, density, count, index):
    columns = min(count, 6)
    rows = (count + columns - 1) // columns
    cell, pad = 42 * density, 4 * density
    width, height = columns * cell + pad * 2, rows * cell + pad * 2
    overlay_width = overlay[2] - overlay[0]
    key_center = (key[0] + key[2]) / 2 - overlay[0]
    left = max(pad, min(overlay_width - width - pad, round(key_center - width / 2)))
    top = round(key[1] - overlay[1]) - height - pad
    if top < 0:
        top = min(overlay[3] - overlay[1] - height, round(key[3] - overlay[1]) + pad)
    row, column = divmod(index, columns)
    return (overlay[0] + left + pad + (column + 0.5) * cell,
            overlay[1] + max(0, top) + pad + (row + 0.5) * cell)


def picker_point(bounds, density, index, columns=6):
    x0, y0, x1, y1 = bounds
    cell_height = 46 * density
    rows = max(1, int((y1 - y0 - 6 * density) / cell_height + 0.5))
    top = max(0, (y1 - y0 - rows * cell_height - 6 * density) / 2)
    row, column = divmod(index, columns)
    return x0 + (column + 0.5) * (x1 - x0) / columns, y0 + top + (row + 0.5) * cell_height
