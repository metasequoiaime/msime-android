import contextlib
import json
import os
import re
import subprocess
import time
import tomllib
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path
from xml.sax.saxutils import escape, quoteattr

import keyboard

PACKAGE = "app.msime.android.dev"
SETTING_CONTRACTS = Path(__file__).resolve().parents[2] / "contracts" / "settings"
PAGE = PACKAGE + "/app.msime.android.e2e.E2eActivity"
PAGE_APART = PAGE + "Apart"
SETTINGS = PACKAGE + "/app.msime.android.settings.SettingsActivity"
ID = PACKAGE + ":id/"

TIMEOUT = 30.0
OPEN_TIMEOUT = 180.0
HARDWARE_KEYBOARD_WAIT = 30.0
ROOT_ATTEMPTS = 5
PREF_TIMEOUT = 3.0
NO_FILE = "no such preferences file"
BEING_WRITTEN = "preferences are being written"

LOST_DEVICE = re.compile(
    r"^(?:adb(?:\.exe)?: |error: )(?:error: )?"
    r"(?:device (?:'[^'\n]*' )?not found|device offline|device unauthorized\.?|device still authorizing"
    r"|no devices/emulators found|closed|connect failed: closed|protocol fault[^\n]*|cannot connect to daemon[^\n]*"
    r"|unable to connect for \w+: [^\n]*)\r?$",
    re.M)
LONG_PRESS_SECONDS = 0.7
REBIND_SECONDS = 5


class Failure(Exception):
    def __init__(self, what, expected, actual):
        super().__init__(what)
        self.what, self.expected, self.actual = what, expected, actual


def require_owned(serial, environment):
    owned = environment.get("E2E_OWNED_SERIAL")
    if not owned or serial != owned:
        raise SystemExit("this wipes app data and changes system settings, so it only runs on the emulator that "
                         "emulator.sh started: bash tests/e2e/emulator.sh <command>")


class Unreachable(RuntimeError):
    pass


def become_root(adb, attempts=ROOT_ATTEMPTS):
    def ask(*args):
        try:
            return adb(*args).strip()
        except (RuntimeError, OSError, subprocess.SubprocessError):
            return ""

    uid = ask("shell", "id", "-u")
    for _ in range(attempts):
        if uid == "0":
            return True
        if "cannot run as root" in ask("root"):
            return False
        time.sleep(2)
        ask("wait-for-device")
        uid = ask("shell", "id", "-u")
    if uid:
        return uid == "0"
    raise Unreachable(f"设备连不上：adb root 试了 {attempts} 次，读不到 id")


class Device:
    def __init__(self, adb, serial):
        self.base = [adb] + (["-s", serial] if serial else [])

    def adb(self, *args, data=None, check=True, timeout=120):
        result = subprocess.run(self.base + list(args), input=data, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, timeout=timeout,
                                **({} if data is not None else {"stdin": subprocess.DEVNULL}))
        if result.returncode != 0:
            lost = LOST_DEVICE.search(result.stderr.decode(errors="replace"))
            if lost:
                raise Unreachable(f"设备连不上：adb {' '.join(args)}: {lost.group(0).strip()}")
        if check and result.returncode != 0:
            raise RuntimeError(f"adb {' '.join(args)}: {result.stderr.decode(errors='replace')}")
        return result.stdout

    def become_root(self):
        return become_root(lambda *args: self.adb(*args, check=False, timeout=30).decode(errors="replace"))

    def shell(self, command, data=None, check=True):
        return self.adb("shell", command, data=data, check=check).decode(errors="replace")

    def run_as(self, command, data=None, check=True):
        quoted = "'" + command.replace("'", "'\\''") + "'"
        if os.environ.get("E2E_ROOT_DATA"):
            home = f"/data/data/{PACKAGE}"
            return self.shell(f"cd {home} && su $(stat -c %u {home}) sh -c {quoted}", data=data, check=check)
        return self.shell(f"run-as {PACKAGE} sh -c {quoted}", data=data, check=check)


def keyboard_of(listed, package=PACKAGE):
    return next((name for name in listed.split() if name.startswith(package + "/")), None)


def default_keyboard(device):
    return device.shell("settings get secure default_input_method", check=False).strip()


def wrong_keyboard(current):
    return Failure(f"当前输入法是 {current}", f"{PACKAGE} 的输入法", current)


def load_average(device):
    fields = device.shell("cat /proc/loadavg", check=False).split()
    return float(fields[0]) if fields else float("inf")


def settle(device, limit=300, calm=4.0):
    started = time.monotonic()
    device.shell("settings put global hide_error_dialogs 1", check=False)
    while True:
        load = load_average(device)
        if load < calm or time.monotonic() - started > limit:
            break
        time.sleep(5)
    device.shell("am wait-for-broadcast-idle", check=False)
    return {"settled": load < calm, "load": load, "seconds": round(time.monotonic() - started, 1)}


def wait_for(what, probe, timeout=TIMEOUT):
    deadline = time.monotonic() + timeout
    while True:
        value = probe()
        if value is not None and value is not False:
            return value
        if time.monotonic() > deadline:
            raise Failure(what, "condition reached", f"timed out after {timeout:.0f}s")
        time.sleep(0.05)


CANDIDATE_BUTTONS = ("上一页", "下一页", "展开候选")


def _bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))


FORMER_TITLES = {"input.japanese_edit_by_kana": ("日语按假名编辑",)}
DICTIONARY_ENTRY = ("词库与短语", "用户词库与短语")


def setting_title(key):
    for path in sorted(SETTING_CONTRACTS.glob("*.toml")):
        for setting in tomllib.loads(path.read_text(encoding="utf-8")).get("setting", []):
            if setting["key"] == key:
                return setting["title"]
    raise Failure(f"setting {key}", "declared in contracts/settings", "not declared")


def read_settled(read, parse, what, listing):
    deadline = time.monotonic() + PREF_TIMEOUT
    while True:
        raw = ""
        try:
            raw = read()
            return parse(raw)
        except Unreachable:
            raise
        except (RuntimeError, ValueError, ET.ParseError) as error:
            if time.monotonic() > deadline:
                raise Failure(what, "a readable file", f"{str(raw)[:200]!r} {error}; files: {listing()}")
        time.sleep(0.1)


def parse_prefs(raw):
    if raw.strip() == NO_FILE:
        return []
    if raw.strip() == BEING_WRITTEN:
        raise ValueError(BEING_WRITTEN)
    return ET.fromstring(raw)


def read_prefs(run, path):
    backup = f"{path}.bak"
    command = (f"ls shared_prefs >/dev/null && if [ -f {backup} ]; then echo {BEING_WRITTEN}; "
               f"elif [ -f {path} ]; then cat {path}; elif [ -f {backup} ]; then echo {BEING_WRITTEN}; "
               f"else echo {NO_FILE}; fi")
    return read_settled(lambda: run(command), parse_prefs, f"preferences {path}", lambda: run("ls -a shared_prefs"))


def prefs_xml(prefs):
    lines = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", "<map>"]
    for key, value in prefs.items():
        name = quoteattr(key)
        if isinstance(value, bool):
            lines.append(f'<boolean name={name} value="{str(value).lower()}" />')
        elif isinstance(value, int):
            lines.append(f'<int name={name} value="{value}" />')
        else:
            lines.append(f"<string name={name}>{escape(value)}</string>")
    lines.append("</map>")
    return "\n".join(lines).encode()


def install(device, *arguments):
    device.adb("install", *arguments, timeout=600)
    time.sleep(REBIND_SECONDS)


def use_chinese(device):
    if device.shell("getprop persist.sys.locale").strip() == "zh-CN":
        return
    if not device.become_root():
        print("cannot set the language without root, cases that name Chinese texts will fail", flush=True)
        return
    device.shell("setprop persist.sys.locale zh-CN; setprop sys.boot_completed 0; setprop ctl.restart zygote")
    time.sleep(5)
    def restarted():
        try:
            return device.shell("getprop sys.boot_completed", check=False).strip() == "1"
        except Unreachable:
            return False

    wait_for("system restarted in Chinese", restarted, 180)


class Session:

    def __init__(self, device, shot_dir, prefs):
        self.device = device
        self.shot_dir = shot_dir
        self.prefs = prefs
        self.nonce = ""
        self._nodes = {}
        self.layout = "qwerty"
        if prefs.get("keyboard_type", 0) != 0:
            self.layout = {1: "nine"}[prefs["keyboard_type"]]
        elif prefs.get("chinese_scheme", 0) == 3:
            self.layout = "zhuyin"
        self.shots = []
        self.observed = []
        self.soft_keyboard = True
        self.keep_files = False
        self.component = PAGE
        self.connected = False
        self.log_since = None


    def reset(self, keep=False):
        d = self.device
        d.shell(f"am force-stop {PACKAGE}")
        night = "" if self.connected else "cmd uimode night no; "
        d.shell(night + "settings put system accelerometer_rotation 0; "
                "settings put system user_rotation 0; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        if not keep:
            swept = "" if self.keep_files else ("; for f in files/*; do case $f in files/dict|files/helpcode) ;; "
                                           "*) rm -rf \"$f\" ;; esac; done")
            d.run_as("rm -rf shared_prefs databases cache code_cache; mkdir -p shared_prefs files" + swept)
            d.run_as("cat > shared_prefs/msime_settings.xml", data=prefs_xml(self.prefs))
        self.put_soft_keyboard(self.soft_keyboard)
        d.shell("am wait-for-broadcast-idle", check=False)
        listed = wait_for("input method listed by the system", lambda: self.listed_keyboards())
        self.ime = keyboard_of(" ".join(listed))
        for other in listed:
            if other != self.ime and not self.connected:
                d.shell(f"ime disable {other}", check=False)
        d.shell(f"ime enable {self.ime}; ime set {self.ime}")
        current = default_keyboard(d)
        if current != self.ime:
            raise wrong_keyboard(current)
        if self.connected:
            self.log_since = d.shell("date +%s").strip() + ".000"
        else:
            d.adb("logcat", "-b", "all", "-c", check=False)

    def read_log(self, buffer, check=True):
        since = ["-T", self.log_since] if self.log_since else []
        return self.device.adb("logcat", "-b", buffer, "-d", *since, check=check).decode(errors="replace")

    def put_soft_keyboard(self, shown):
        self.device.shell(f"settings put secure show_ime_with_hard_keyboard {int(shown)}")

    def listed_keyboards(self):
        listed = self.device.shell("ime list -a -s").split()
        return listed if keyboard_of(" ".join(listed)) else None

    def require_default(self):
        current = default_keyboard(self.device)
        if current and not current.startswith(PACKAGE + "/"):
            raise wrong_keyboard(current)

    def start_page(self, field):
        self.nonce = uuid.uuid4().hex[:12]
        self._nodes = {}
        for _ in range(3):
            self.device.shell(f"am start -W -f 0x10008000 -n {self.component} --es field {field} --es nonce {self.nonce}")
            top = self.device.shell("dumpsys activity activities | grep topResumedActivity", check=False)
            if not top or "E2eActivity" in top:
                break
            self.device.shell("input keyevent KEYCODE_BACK")

    def open_without_editor(self):
        self.start_page("no_editor")
        wait_for("test page without an editor", self.state, 180)
        time.sleep(2)

    def open(self, field):
        self.start_page(field)
        if self.soft_keyboard:
            self.await_keyboard(field, OPEN_TIMEOUT)
        else:
            self.await_keyboard_if_it_comes(field)

    def await_keyboard(self, field, timeout):
        wait_for(f"test page '{field}' with keyboard",
                 lambda: (self.state() or {}).get("imeVisible") or self.require_default(), timeout)
        self.wait_ready()

    def await_keyboard_if_it_comes(self, field):
        wait_for(f"test page '{field}'", self.state, OPEN_TIMEOUT)
        try:
            self.await_keyboard(field, HARDWARE_KEYBOARD_WAIT)
        except Failure:
            self.require_default()
            self.observed.append("keyboard not shown before typing")

    def wait_ready(self):
        def ready():
            self._nodes = {}
            toolbar = self.find(ID + "toolbar")
            return toolbar is not None and len(toolbar) > 0 or self.require_default()
        wait_for("keyboard engine ready (toolbar shown)", ready, OPEN_TIMEOUT)

    def expect_keyboard(self, shown):
        def reached():
            state = self.state()
            return state is not None and state["imeVisible"] == shown
        wait_for(f"keyboard {'shown' if shown else 'hidden'}", reached)

    def committed_text(self):
        previous = []
        def settled():
            actual = self.result()
            if actual and actual["committed"] and not actual["preedit"] and previous == [actual]:
                return actual["committed"]
            previous[:] = [actual]
            return None
        return wait_for("text committed to the editor", settled)

    def use_layout(self, name):
        self.layout = name
        self._nodes = {}


    def state(self):
        raw = self.device.run_as("cat files/e2e_state.json 2>/dev/null", check=False)
        try:
            state = json.loads(raw)
        except ValueError:
            return None
        return state if state.get("nonce") == self.nonce else None

    def result(self):
        state = self.state()
        if state is None:
            return None
        text, start, end = state["text"], state["composingStart"], state["composingEnd"]
        if 0 <= start < end:
            units = text.encode("utf-16-le")
            preedit = units[start * 2:end * 2].decode("utf-16-le")
            committed = (units[:start * 2] + units[end * 2:]).decode("utf-16-le")
        else:
            preedit, committed = "", text
        return {"text": text, "committed": committed, "preedit": preedit,
                "cursor": state["selectionEnd"], "actions": state["actions"]}

    def expect(self, wanted, label="editor"):
        deadline = time.monotonic() + TIMEOUT / 2
        previous, stable = None, 0
        while True:
            actual = self.result()
            matches = actual is not None and all(actual[k] == v for k, v in wanted.items())
            stable = stable + 1 if actual == previous else 0
            previous = actual
            if matches and stable >= 2:
                break
            if time.monotonic() > deadline:
                if actual is not None:
                    actual = {k: actual[k] for k in wanted}
                self.observed.append({"expect": wanted, "actual": actual})
                raise Failure(label, wanted, actual)
        self.observed.append({"expect": wanted, "actual": {k: previous[k] for k in wanted}})

    def dump(self):
        out = self.device.shell("uiautomator dump --windows /sdcard/e2e.xml >/dev/null 2>&1; "
                                "cat /sdcard/e2e.xml; rm /sdcard/e2e.xml", check=False)
        try:
            return ET.fromstring(out[out.index("<?xml"):])
        except (ValueError, ET.ParseError):
            return ET.Element("displays")

    def find(self, resource_id=None, text=None, tree=None):
        for node in (tree if tree is not None else self.dump()).iter("node"):
            if node.get("package") != PACKAGE:
                continue
            if resource_id and node.get("resource-id") != resource_id:
                continue
            if text is not None and node.get("text") != text:
                continue
            return node
        return None

    def bounds(self, name, refresh=False):
        if refresh or name not in self._nodes:
            def shown():
                node = self.find(ID + name)
                return node if node is not None else self.require_default()
            node = wait_for(f"view {name}", shown)
            self._nodes[name] = _bounds(node)
        return self._nodes[name]

    def density(self):
        return wait_for("test page state", self.state)["density"]


    def tap_xy(self, point):
        self.device.shell(f"input tap {point[0]:.0f} {point[1]:.0f}")

    def key_rect(self, name):
        return keyboard.key_rects(self.layout, self.bounds("keyboard_view"), self.density())[name]

    def tap_key(self, name):
        self.tap_xy(keyboard.center(self.key_rect(name)))

    def type_keys(self, names):
        rects = keyboard.key_rects(self.layout, self.bounds("keyboard_view"), self.density())
        for name in names:
            before = self.result()
            self.tap_xy(keyboard.center(rects[name]))
            deadline = time.monotonic() + TIMEOUT / 6
            after = self.result()
            while after == before and time.monotonic() < deadline:
                time.sleep(0.05)
                after = self.result()
            if before and after and not before["preedit"] and after["preedit"]:
                rects = keyboard.key_rects(self.layout, self.bounds("keyboard_view", refresh=True), self.density())

    def hold(self, point, move_to=None, shot=None, seconds=LONG_PRESS_SECONDS):
        x, y = (int(v) for v in point)
        down = f"input motionevent DOWN {x} {y}; sleep {seconds}"
        if move_to:
            x, y = (int(v) for v in move_to)
        move = f"input motionevent MOVE {x} {y}; " if move_to else ""
        if shot:
            self.device.shell(down)
            self.shot(shot)
            down = "true"
        self.device.shell(f"{down}; {move}input motionevent UP {x} {y}")

    def swipe_key(self, name, direction, distance_dp=40):
        x, y = keyboard.center(self.key_rect(name))
        distance = distance_dp * self.density()
        dx, dy = {"up": (0, -1), "down": (0, 1), "left": (-1, 0), "right": (1, 0)}[direction]
        self.hold((x, y), move_to=(x + dx * distance, y + dy * distance), seconds=0)

    def candidate(self, index, long_press=False):
        def cell():
            strip = self.find(ID + "candidate_view", tree=self.dump())
            if strip is None:
                return None
            cells = sorted(_bounds(node) for node in strip.iter("node")
                           if node is not strip and node.get("content-desc") not in CANDIDATE_BUTTONS)
            return cells[index] if index < len(cells) else None

        x0, y0, x1, y1 = wait_for(f"candidate {index}", cell)
        point = ((x0 + x1) / 2, (y0 + y1) / 2)
        self.hold(point) if long_press else self.tap_xy(point)

    def candidate_edge(self):
        x0, y0, _, y1 = self.bounds("candidate_view")
        self.tap_xy((x0 + 12 * self.density(), (y0 + y1) / 2))

    def candidate_button(self, name):
        self.tap_xy(keyboard.candidate_button(self.bounds("candidate_view"), self.density(), name))

    def expanded(self, target, long_press=False):
        point = keyboard.expanded_point(self.bounds("expanded_container"), self.density(), target)
        self.hold(point) if long_press else self.tap_xy(point)

    def alternate(self, key, count, index):
        rect = self.key_rect(key)
        overlay = self.bounds("popup_overlay", refresh=True)
        target = keyboard.alt_point(overlay, rect, self.density(), count, index) if index else None
        self.hold(keyboard.center(rect), target, shot="held")

    def toolbar(self, name):
        described = {"menu": "功能菜单", "settings": "设置", "trad": "简繁", "clipboard": "剪贴板", "emoji": "表情",
                     "symbols": "符号", "punct": "中英标点", "width": "全半角", "hide": "收起键盘"}[name]
        factory = ["menu", "settings", "trad", "clipboard", "emoji"]
        def button():
            bar = self.find(ID + "toolbar")
            if bar is None:
                return None
            buttons = [n for n in bar if n.get("class") == "android.widget.ImageButton"]
            for node in buttons:
                if node.get("content-desc") == described:
                    return node
            if name in factory and len(buttons) == 5 and not any(n.get("content-desc") for n in buttons):
                return buttons[factory.index(name)]
            return None
        self._tap_node(wait_for(f"toolbar button {name}", button))

    def _tap_node(self, node):
        x0, y0, x1, y1 = _bounds(node)
        self.tap_xy(((x0 + x1) / 2, (y0 + y1) / 2))

    def tap_text(self, text):
        self._tap_node(wait_for(f"view with text {text}", lambda: self.find(text=text)))
        self._nodes = {}

    def wait_text(self, text):
        wait_for(f"view with text {text}", lambda: self.find(text=text) is not None)

    def wait_view(self, name, present=True):
        def reached():
            tree = self.dump()
            return len(tree) > 0 and (self.find(ID + name, tree=tree) is not None) == present
        wait_for(f"view {name} {'shown' if present else 'gone'}", reached)
        self._nodes = {}

    def picker(self, index, long_press=False):
        def grid():
            tree = self.dump()
            container = self.find(ID + "panel_container", tree=tree)
            if container is None:
                return None
            for node in container.iter("node"):
                if node.get("class") == "android.view.View" and len(node) == 0:
                    return _bounds(node)
            return None
        point = keyboard.picker_point(wait_for("picker grid", grid), self.density(), index)
        self.hold(point) if long_press else self.tap_xy(point)


    def copy(self, texts, sensitive=False):
        clips = [{"text": t, "sensitive": sensitive} for t in texts]
        self.device.run_as("cat > files/e2e_clips.tmp && mv files/e2e_clips.tmp files/e2e_clips.json",
                           data=json.dumps(clips).encode())
        wait_for("clips copied", lambda: (self.state() or {}).get("pendingClips") == 0, 60)

    def clipboard_rows(self):
        self.toolbar("clipboard")
        self.wait_view("panel_container")
        def rows():
            container = self.find(ID + "panel_container")
            if container is None:
                return None
            for scroll in container.iter("node"):
                if scroll.get("class") == "android.widget.ScrollView":
                    return [n.get("text") for n in scroll.iter("node") if n.get("text")]
            empty = [n for n in container.iter("node") if n.get("text") == "复制的文字会显示在这里"]
            return [] if empty else None
        found = wait_for("clipboard rows", rows)
        self.shot("clipboard")
        self.shell("input keyevent KEYCODE_BACK")
        self.wait_view("panel_container", present=False)
        return found

    def expect_clipboard(self, first=None, present=(), absent=()):
        rows = self.clipboard_rows()
        wanted = {"first": first, "present": list(present), "absent": list(absent)}
        actual = {"rows": rows[:6]}
        self.observed.append({"expect": wanted, "actual": actual})
        if ((first is not None and rows[:1] != [first]) or any(t not in rows for t in present)
                or any(t in rows for t in absent)):
            raise Failure("clipboard history", wanted, actual)

    def stored_prefs(self, file="msime_settings"):
        root = read_prefs(self.device.run_as, f"shared_prefs/{file}.xml")
        return {node.get("name"): node.text if node.tag == "string" else node.get("value") for node in root}

    def pref(self, name, file="msime_settings"):
        return self.stored_prefs(file).get(name)

    def expect_pref(self, name, check, description, file="msime_settings"):
        deadline = time.monotonic() + PREF_TIMEOUT
        while True:
            actual = self.pref(name, file)
            if check(actual) or time.monotonic() > deadline:
                break
        self.observed.append({"expect": f"{name} {description}", "actual": actual})
        if not check(actual):
            raise Failure(f"stored {name}", description, actual)

    def scroll_to(self, *texts):
        for _ in range(20):
            tree = self.dump()
            found = [node for node in (self.find(text=text, tree=tree) for text in texts) if node is not None]
            if found:
                return found[0]
            page = self.find(tree=tree)
            if page is None:
                continue
            x0, y0, x1, y1 = _bounds(page)
            x, height = x0 + (x1 - x0) // 50, y1 - y0
            self.device.shell(f"input swipe {x} {y0 + height * 3 // 4} {x} {y0 + height // 4} 400")
        raise Failure("text " + " / ".join(texts), "on the screen", "not found after scrolling")

    def open_settings(self, page, anchor=None):
        d = self.device
        at = f" --es anchor {anchor}" if anchor else ""
        if not d.become_root():
            raise Failure("adb root", "root", "this device cannot run adbd as root")
        d.shell(f"am start -W -f 0x10008000 -n {SETTINGS} --es page {page}{at}")
        wait_for(f"settings page {page}",
                 lambda: "SettingsActivity" in d.shell("dumpsys activity activities | grep topResumedActivity",
                                                       check=False))
        self._nodes = {}

    def toggle_setting(self, page, anchor, storage, wanted):
        self.open_settings(page, anchor)
        time.sleep(2)
        self._flip(anchor, (storage,))
        self.expect_pref(storage, lambda v: v == wanted, wanted)
        self.shot(f"setting-{storage}")

    def _row_switch(self, *titles):
        tree = self.dump()
        label = next((node for node in (self.find(text=title, tree=tree) for title in titles) if node is not None), None)
        switches = [n for n in tree.iter("node")
                    if n.get("package") == PACKAGE and n.get("class") == "android.widget.Switch"]
        if label is None or not switches:
            return None
        height = lambda n: _bounds(n)[3] - _bounds(n)[1]
        middle = lambda n: (_bounds(n)[1] + _bounds(n)[3]) / 2
        below = [n for n in switches if middle(n) >= _bounds(label)[1]]
        own = min(below, key=middle, default=None)
        return own if own is not None and height(own) == max(map(height, switches)) else None

    def _flip(self, anchor, storages):
        title = setting_title(anchor)
        titles = (title, *FORMER_TITLES.get(anchor, ()))
        self.scroll_to(*titles)
        switch = wait_for(f"switch in the row of {title}", lambda: self._row_switch(*titles))
        before = self.stored_prefs()
        self._tap_node(switch)
        wait_for(f"a new value of {'/'.join(storages)}", lambda: self.stored_prefs() != before)
        after = self.stored_prefs()
        changed = sorted(k for k in {*before, *after} if before.get(k) != after.get(k))
        if not set(changed) <= set(storages):
            raise Failure(f"switch of {anchor}", f"only {'/'.join(storages)} changed", ", ".join(changed))

    def _stored(self, storages):
        for storage in storages:
            value = self.pref(storage)
            if value is not None:
                return value
        return None

    def choose_switch(self, page, anchor, storages, wanted):
        self.open_settings(page, anchor)
        time.sleep(2)
        for _ in range(2):
            self._flip(anchor, storages)
            if self._stored(storages) == wanted:
                break
        self._expect_stored(anchor, storages, wanted)

    def choose_option(self, page, anchor, storages, titles, labels, wanted):
        self.open_settings(page, anchor)
        time.sleep(2)
        for label in labels:
            self._tap_node(self.scroll_to(*titles))
            self._nodes = {}
            self.tap_text(label)
            time.sleep(2)
        wait_for(f"{wanted} stored for {anchor}", lambda: self._stored(storages) == wanted)
        self._expect_stored(anchor, storages, wanted)

    def _expect_stored(self, anchor, storages, wanted):
        actual = self._stored(storages)
        self.observed.append({"expect": f"{anchor} {wanted}", "actual": actual})
        if actual != wanted:
            raise Failure(f"stored {anchor}", wanted, actual)
        self.shot(f"setting-{anchor}")

    def menu_item(self, *texts):
        self.toolbar("menu")
        self.wait_text("收起")
        self._tap_node(self.scroll_to(*texts))
        self._nodes = {}

    def add_phrase(self, code, text):
        self.menu_item(*DICTIONARY_ENTRY)
        wait_for("dictionary page", self.add_entry_button)
        self.dictionary_tab("快捷短语")
        self._tap_node(wait_for("add entry button", self.add_entry_button))
        with self.plain_keyboard():
            for index, value in ((1, code), (0, text)):
                self._tap_node(wait_for("phrase fields", self.entry_fields)[index])
                self.device.shell(f"input text {value}")
                wait_for(f"{value} in its field", lambda: self.entry_fields()[index].get("text") == value)
            if "mInputShown=true" in self.device.shell("dumpsys input_method | grep mInputShown", check=False):
                self.device.shell("input keyevent KEYCODE_BACK")
            self.tap_text("保存")
        def listed():
            return any(n.get("text", "").startswith(text) and f"[{code}]" in n.get("text", "")
                       for n in self.dump().iter("node"))
        wait_for(f"phrase {code} listed", listed)
        self.shot("phrase-added")

    def add_entry_button(self):
        return next((n for n in self.dump().iter("node")
                     if n.get("package") == PACKAGE and n.get("content-desc") == "新增词条"), None)

    def dictionary_tab(self, label):
        for _ in range(4):
            tree = self.dump()
            tab = self.find(text=label, tree=tree)
            if tab is not None:
                self._tap_node(tab)
                return
            first = self.find(text="全拼", tree=tree)
            if first is not None:
                x0, y0, _, y1 = _bounds(first)
                y = (y0 + y1) // 2
                self.device.shell(f"input swipe {x0 + 800} {y} {x0} {y} 300")
        raise Failure(f"tab {label}", "on the dictionary page", self.screen())

    def entry_fields(self):
        for window in self.dump().iter("window"):
            nodes = list(window.iter("node"))
            if any(n.get("text") == "新增词条" for n in nodes):
                fields = [n for n in nodes if n.get("class") == "android.widget.EditText"]
                if len(fields) == 3:
                    return fields
        return None

    @contextlib.contextmanager
    def plain_keyboard(self):
        others = [k for k in self.device.shell("ime list -a -s").split() if k != self.ime]
        if not others:
            raise Failure("a second keyboard", "listed by the system", "only the keyboard under test")
        self.device.shell(f"ime enable {others[0]}; ime set {others[0]}")
        try:
            yield
        finally:
            self.device.shell(f"ime set {self.ime}; ime disable {others[0]}")

    def screen(self):
        top = self.device.shell("dumpsys activity activities | grep topResumedActivity", check=False).strip()
        texts = [n.get("text") or n.get("content-desc") for n in self.dump().iter("node")]
        return {"top": top, "texts": [t for t in texts if t][:60]}

    def note_vibrations(self):
        self.vibrations_before = set(self.vibrations())

    def expect_vibration(self, milliseconds):
        wanted = f"duration={milliseconds}}}"
        new = [line for created, line in self.vibrations().items() if created not in self.vibrations_before]
        self.observed.append({"new vibrations": len(new)})
        if not any(wanted in line for line in new):
            raise Failure("vibrator history of the app", f"a new entry with {wanted}", new[-3:])
        log = self.device.adb("logcat", "-d").decode(errors="replace")
        if "android.permission.VIBRATE" in log:
            raise Failure("logcat", "no permission complaint", "android.permission.VIBRATE mentioned")

    def vibrations(self):
        out = self.device.shell("dumpsys vibrator_manager")
        if not out.strip():
            raise RuntimeError("dumpsys vibrator_manager printed nothing")
        return {line.split("createTime: ")[1].split(",")[0]: line.strip()
                for line in out.splitlines() if PACKAGE in line and "createTime: " in line}


    def ime_pid(self):
        return self.device.shell(f"pidof {PACKAGE}", check=False).strip()

    def kill_ime(self):
        old = self.ime_pid()
        if not old:
            raise Failure("input method process before the kill", "a process id", "none found")
        self.device.shell("input keyevent KEYCODE_HOME")
        self.device.run_as(f"kill -9 {old}", check=False)
        wait_for("old process gone", lambda: old not in self.ime_pid().split())
        self.device.shell(f"ime set {self.ime}")

    def rotate(self, landscape):
        self.device.shell(f"settings put system user_rotation {1 if landscape else 0}")
        def rotated():
            state = self.state()
            return state and (state["width"] > state["height"]) == landscape and state["imeVisible"]
        wait_for("rotation", rotated, 30)
        self.wait_ready()

    def night(self):
        self.device.shell("cmd uimode night yes")

    def shot(self, name):
        path = self.shot_dir / f"{name}.png"
        path.write_bytes(self.device.adb("exec-out", "screencap", "-p"))
        self.shots.append(path)
        return path

    def crashes(self):
        log = self.read_log("crash")
        return log if PACKAGE in log else ""

    def anrs(self):
        log = self.read_log("events")
        if not log.strip():
            raise RuntimeError("the events buffer is empty, so it cannot show that nothing stopped responding")
        return [line for line in log.splitlines() if "am_anr" in line]

    def full_log(self):
        return self.read_log("all", check=False)

    def check_log(self, words):
        pid = self.ime_pid().split()
        log = self.device.adb("logcat", "-d", f"--pid={pid[0]}", check=False).decode(errors="replace") if pid else ""
        if not log:
            raise Failure("logcat of the input method process", "a non-empty log", "nothing to check")
        found = [w for w in words if w in log]
        if found:
            raise Failure("typed text in logcat", "none", found)

    def walk_screens(self, name):
        def focused():
            out = self.device.shell("dumpsys window | grep mCurrentFocus", check=False)
            return PACKAGE + "/" in out and "E2eActivity" not in out
        wait_for(f"{name} screen", focused, 30)
        def texts():
            found = [n.get("text") for n in self.dump().iter("node")
                     if n.get("package") == PACKAGE and n.get("text")]
            return found or None

        def settled():
            last = []
            def same():
                current = texts()
                if current is not None and current == (last[-1] if last else None):
                    return current
                last.append(current)
                return None
            return wait_for(f"{name} views", same, 90)

        previous, unmoved = None, 0
        for number in range(1, 20):
            current = settled()
            if current == previous:
                unmoved += 1
                if unmoved == 2:
                    return
            else:
                unmoved = 0
                previous = current
                self.shot(f"{name}-{number:02d}")
                self.observed.append({"screen": f"{name}-{number:02d}", "texts": current})
            x0, y0, x1, y1 = _bounds(self.find(tree=self.dump()))
            x, height = x0 + (x1 - x0) // 50, y1 - y0
            self.device.shell(f"input swipe {x} {y0 + height * 3 // 4} {x} {y0 + height // 4} 400")
        raise Failure(f"{name} screen", "a last page", "still scrolling after 19 swipes")
