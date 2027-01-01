
def _row(*items):
    return list(items)


def _chars(text):
    return [(c, 1.0) for c in text]


WIDE = 55 / 35

QWERTY = [
    _chars("qwertyuiop"),
    _chars("asdfghjkl"),
    [("shift", WIDE)] + _chars("zxcvbnm") + [("delete", WIDE)],
    _row(("numpage", WIDE), ("lang", 1.0), (",", 1.0), ("space", 10.63 - WIDE * 2 - 3), (".", 1.0), ("enter", WIDE)),
]

QWERTY_SEPARATE = QWERTY[:3] + [
    _row(("symbols", 1.2), ("numbers", 1.2), (",", 0.9), ("space", 3.65), (".", 0.9), ("lang", 1.28), ("enter", 1.5)),
]

NINE_SIDE = 0.8
NINE_COLUMN = 0.15

NINE = [
    _chars("123") + [("delete", NINE_SIDE)],
    _chars("456") + [("retype", NINE_SIDE)],
    _chars("789") + [("0", NINE_SIDE)],
    _row(("symbols", 1.0), ("numbers", 1.0), ("space", 2.55), ("lang", 1.0), ("enter", 1.2)),
]

ZHUYIN = [
    _chars("ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ"),
    _chars("ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ"),
    _chars("ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ"),
    _chars("ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ"),
    _row(("lang", 1.2), ("symbols", 1.1), (",", 1.0), ("space", 2.6), (".", 1.0), ("enter", 1.3), ("delete", 1.4)),
]

def _grouped(top, middle, low):
    groups = lambda names: [(name, 1.0) for name in names.split()]
    return [groups(top), groups(middle), [("sep", WIDE)] + groups(low) + [("delete", WIDE)], QWERTY[3]]


NUMBER = [
    _chars("123") + [("delete", 1.0)],
    _chars("456-"),
    _chars("789") + [("space", 1.0)],
    [("letters", 1.0), ("0", 1.0), (".", 1.0), ("enter", 1.0)],
]

K14 = _grouped("qw er ty ui op", "as df gh jk l", "zx cv bn m")
K18 = _grouped("q we rt y u io p", "a sd fg h jk l", "z xc v bn m")

NUMBER_PAGE = [
    _chars("1234567890"),
    _chars("-/:;()$@\"#"),
    [("full", 1.5)] + _chars(".,\\?!") + [("dot", 1.0), ("delete", 1.5)],
    [("letters", 1.2), ("numbers", 1.0), ("+", 1.0), ("space", 2.6), ("=", 1.0), ("%", 1.0), ("lock", 1.0),
     ("enter", 1.2)],
]

NUMBER_GRID = [
    _chars("123") + [("delete", NINE_SIDE)],
    _chars("456") + [(".", NINE_SIDE)],
    _chars("789") + [("@", NINE_SIDE)],
    _row(("symbols", 1.0), ("letters", 1.0), ("0", 1.0), ("space", 1.2), ("enter", 1.0)),
]

LAYOUTS = {"numpage": NUMBER_PAGE, "numgrid": NUMBER_GRID, "qwerty": QWERTY,
           "qwerty-separate": QWERTY_SEPARATE, "nine": NINE, "zhuyin": ZHUYIN, "k14": K14, "k18": K18, "number": NUMBER}


def key_rects(layout, bounds, density):
    x0, y0, x1, y1 = bounds
    width, height = x1 - x0, y1 - y0

    def dp(value):
        return value * density

    usable = height - dp(5)
    rows = LAYOUTS[layout]
    out = {}
    if layout in ("qwerty", "qwerty-separate"):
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
    column = layout in ("nine", "numgrid")
    pad, vgap = dp(6), dp(12 if column else 10)
    if layout == "numpage":
        side, hgap, vgap = dp(5), dp(4), dp(12)
        row_height = (usable - vgap * (len(rows) - 1)) / len(rows)
        for r, row in enumerate(rows):
            inner = width - side * 2 - hgap * (len(row) - 1)
            total = sum(w for _, w in row)
            x, y = side, r * (row_height + vgap)
            for name, weight in row:
                out[name] = (x0 + x, y0 + y, x0 + x + inner * weight / total, y0 + y + row_height)
                x += inner * weight / total + hgap
        return out
    row_height = (usable - vgap * (len(rows) - 1)) / len(rows)
    for r, row in enumerate(rows):
        start = width * NINE_COLUMN if column and r < len(rows) - 1 else 0
        inner = width - start - pad * 2 - pad * (len(row) - 1)
        total = sum(w for _, w in row)
        x, y = start + pad, r * (row_height + vgap)
        for name, weight in row:
            key_width = inner * weight / total
            out[name] = (x0 + x, y0 + y, x0 + x + key_width, y0 + y + row_height)
            x += key_width + pad
    return out


def center(rect):
    return (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2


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
    def dp(value):
        return int(value * density + 0.5)

    pad = dp(4)
    overlay_width = overlay[2] - overlay[0]
    room = overlay_width - pad * 4
    widest = max(1, room // dp(32))
    rows = (count + widest - 1) // widest
    columns = (count + rows - 1) // rows
    cell_width, cell_height = min(dp(42), room // columns), dp(42)
    width, height = columns * cell_width + pad * 2, rows * cell_height + pad * 2
    center = (key[0] + key[2]) / 2 - overlay[0]
    right_half = center * 2 > overlay_width
    preferred = columns - 1 if right_half else 0
    left = max(pad, min(overlay_width - width - pad, round(center - cell_width * (preferred + 0.5)) - pad))
    top = max(0, round(key[1] - overlay[1]) - height - pad)
    under = max(0, min(columns - 1, int((center - left - pad) // cell_width)))
    inward = -1 if right_half else 1
    order = sorted(range(columns), key=lambda at: (abs(at - under), 0 if (at - under) * inward > 0 else 1))
    row, column = divmod(index, columns)
    return (overlay[0] + left + pad + (order[column] + 0.5) * cell_width,
            overlay[1] + top + pad + (rows - 1 - row + 0.5) * cell_height)


def picker_point(bounds, density, index, columns=8):
    x0, y0, x1, _ = bounds
    row, column = divmod(index, columns)
    return x0 + (column + 0.5) * (x1 - x0) / columns, y0 + (row + 0.5) * 44 * density
