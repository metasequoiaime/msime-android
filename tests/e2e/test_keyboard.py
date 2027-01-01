import unittest
from pathlib import Path

import driver
import keyboard

BOUNDS = (0, 0, 1080, 600)


def bottom_row(prefs):
    session = driver.Session(None, Path("."), prefs)
    rects = keyboard.key_rects(session.layout, BOUNDS, 2.625)
    last = max(rect[1] for rect in rects.values())
    return sorted((name for name in rects if rects[name][1] == last), key=lambda name: rects[name][0])


class BottomRowTest(unittest.TestCase):
    def test_the_default_row_has_the_language_key_before_the_comma(self):
        self.assertEqual(bottom_row({}), ["numpage", "lang", ",", "space", ".", "enter"])

    def test_separate_symbol_keys_put_the_language_key_after_the_period(self):
        self.assertEqual(bottom_row({"android.symbol_number_keys": "separate"}),
                         ["symbols", "numbers", ",", "space", ".", "lang", "enter"])

    def test_coming_back_to_the_letters_keeps_the_separate_row(self):
        session = driver.Session(None, Path("."), {"android.symbol_number_keys": "separate"})
        session.use_layout("numgrid")
        session.use_layout("qwerty")
        self.assertEqual(session.layout, "qwerty-separate")


if __name__ == "__main__":
    unittest.main()
