import json
import re
import subprocess
import time
import uuid
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape, quoteattr

import keyboard

PACKAGE = "app.msime.android.dev"
IME = PACKAGE + "/app.msime.android.core.MsimeInputService"
PAGE = PACKAGE + "/app.msime.android.e2e.E2eActivity"
ID = PACKAGE + ":id/"

TIMEOUT = 30.0
LONG_PRESS_SECONDS = 0.7


class Failure(Exception):
    def __init__(self, what, expected, actual):
        super().__init__(what)
        self.what, self.expected, self.actual = what, expected, actual


def require_owned(serial, environment):
    owned = environment.get("E2E_OWNED_SERIAL")
    if not owned or serial != owned:
        raise SystemExit("this wipes app data and changes system settings, so it only runs on the emulator that "
                         "emulator.sh started: bash tests/e2e/emulator.sh <command>")


class Device:
    def __init__(self, adb, serial):
        self.base = [adb] + (["-s", serial] if serial else [])

    def adb(self, *args, data=None, check=True, timeout=120):
        result = subprocess.run(self.base + list(args), input=data, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, timeout=timeout,
                                **({} if data is not None else {"stdin": subprocess.DEVNULL}))
        if check and result.returncode != 0:
            raise RuntimeError(f"adb {' '.join(args)}: {result.stderr.decode(errors='replace')}")
        return result.stdout

    def shell(self, command, data=None, check=True):
        return self.adb("shell", command, data=data, check=check).decode(errors="replace")

    def run_as(self, command, data=None, check=True):
        quoted = "'" + command.replace("'", "'\\''") + "'"
        return self.shell(f"run-as {PACKAGE} sh -c {quoted}", data=data, check=check)


def default_keyboard(device):
    return device.shell("settings get secure default_input_method", check=False).strip()


def wrong_keyboard(current):
    return Failure(f"当前输入法是 {current}", IME, current)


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


def _bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))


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


def use_chinese(device):
    if device.shell("getprop persist.sys.locale").strip() == "zh-CN":
        return
    device.adb("root")
    device.adb("wait-for-device")
    if device.shell("id -u").strip() != "0":
        print("cannot set the language without root, cases that name Chinese texts will fail", flush=True)
        return
    device.shell("setprop persist.sys.locale zh-CN; setprop sys.boot_completed 0; setprop ctl.restart zygote")
    time.sleep(5)
    wait_for("system restarted in Chinese",
             lambda: device.shell("getprop sys.boot_completed", check=False).strip() == "1", 180)
    device.adb("unroot")
    device.adb("wait-for-device")


class Session:

    def __init__(self, device, shot_dir, prefs):
        self.device = device
        self.shot_dir = shot_dir
        self.prefs = prefs
        self.nonce = ""
        self.page = 0
        self._nodes = {}
        self.layout = "qwerty"
        if prefs.get("keyboard_type", 0) != 0:
            self.layout = {1: "nine"}[prefs["keyboard_type"]]
        elif prefs.get("chinese_scheme", 0) == 3:
            self.layout = "zhuyin"
        self.shots = []
        self.observed = []


    def reset(self, keep=False):
        d = self.device
        d.shell(f"am force-stop {PACKAGE}")
        d.shell("cmd uimode night no; settings put system accelerometer_rotation 0; "
                "settings put system user_rotation 0; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        if not keep:
            d.run_as("rm -rf shared_prefs databases cache code_cache; mkdir -p shared_prefs files; "
                     "for f in files/*; do case $f in files/dict|files/helpcode) ;; *) rm -rf \"$f\" ;; esac; done")
            d.run_as("cat > shared_prefs/msime_settings.xml", data=prefs_xml(self.prefs))
        d.shell("am wait-for-broadcast-idle", check=False)
        listed = wait_for("input method listed by the system", lambda: self.listed_keyboards())
        for other in listed:
            if other != IME:
                d.shell(f"ime disable {other}", check=False)
        d.shell(f"ime enable {IME}; ime set {IME}")
        current = default_keyboard(d)
        if current != IME:
            raise wrong_keyboard(current)
        d.adb("logcat", "-b", "all", "-c", check=False)

    def listed_keyboards(self):
        listed = self.device.shell("ime list -a -s").split()
        return listed if IME in listed else None

    def require_default(self):
        current = default_keyboard(self.device)
        if current and current != IME:
            raise wrong_keyboard(current)

    def open(self, field):
        self.nonce = uuid.uuid4().hex[:12]
        self._nodes = {}
        self.page = 0
        for _ in range(3):
            self.device.shell(f"am start -W -f 0x10008000 -n {PAGE} --es field {field} --es nonce {self.nonce}")
            top = self.device.shell("dumpsys activity activities | grep topResumedActivity", check=False)
            if not top or "E2eActivity" in top:
                break
            self.device.shell("input keyevent KEYCODE_BACK")
        wait_for(f"test page '{field}' with keyboard",
                 lambda: (self.state() or {}).get("imeVisible") or self.require_default(), 180)
        self.wait_ready()

    def wait_ready(self):
        def ready():
            self._nodes = {}
            toolbar = self.find(ID + "toolbar")
            return toolbar is not None and len(toolbar) > 0 or self.require_default()
        wait_for("keyboard engine ready (toolbar shown)", ready, 180)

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
        self.page = 0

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
        point = keyboard.candidate_point(self.bounds("candidate_view"), self.density(), index, self.page)
        self.hold(point) if long_press else self.tap_xy(point)

    def candidate_edge(self):
        x0, y0, _, y1 = self.bounds("candidate_view")
        self.tap_xy((x0 + 12 * self.density(), (y0 + y1) / 2))

    def candidate_button(self, name):
        self.tap_xy(keyboard.candidate_button(self.bounds("candidate_view"), self.density(), name))
        self.page += {"next": 1, "prev": -1}.get(name, 0)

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
            empty = [n for n in container.iter("node") if n.get("text", "").startswith("剪贴板历史为空")]
            return [] if empty else None
        found = wait_for("clipboard rows", rows)
        self.shot("clipboard")
        self.tap_text("收起" if self.find(text="收起") is not None else "ABC")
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

    def pref(self, name, file="msime_settings"):
        raw = self.device.run_as(f"cat shared_prefs/{file}.xml 2>/dev/null", check=False)
        try:
            root = ET.fromstring(raw)
        except ET.ParseError:
            return None
        for node in root:
            if node.get("name") == name:
                return node.text if node.tag == "string" else node.get("value")
        return None

    def expect_pref(self, name, check, description, file="msime_settings"):
        deadline = time.monotonic() + 3
        while True:
            actual = self.pref(name, file)
            if check(actual) or time.monotonic() > deadline:
                break
        self.observed.append({"expect": f"{name} {description}", "actual": actual})
        if not check(actual):
            raise Failure(f"stored {name}", description, actual)

    def scroll_to(self, text):
        for _ in range(20):
            tree = self.dump()
            node = self.find(text=text, tree=tree)
            if node is not None:
                return node
            page = self.find(tree=tree)
            if page is None:
                continue
            x0, y0, x1, y1 = _bounds(page)
            x, height = x0 + (x1 - x0) // 50, y1 - y0
            self.device.shell(f"input swipe {x} {y0 + height * 3 // 4} {x} {y0 + height // 4} 400")
        raise Failure(f"text {text}", "on the screen", "not found after scrolling")

    def toggle_setting(self, title):
        self.toolbar("settings")
        self.scroll_to(title)
        time.sleep(1)
        self._tap_node(wait_for(f"setting {title}", lambda: self.find(text=title)))
        self.shot("setting-toggled")

    def add_phrase(self, code, text):
        self.toolbar("menu")
        self.tap_text("用户词库与短语")
        self.wait_text("用户词库")
        self.scroll_to("添加快捷短语")
        def fields():
            found = [n for n in self.dump().iter("node")
                     if n.get("package") == PACKAGE and n.get("class") == "android.widget.EditText"]
            return found if len(found) == 2 else None
        for index, value in enumerate((code, text)):
            self._tap_node(wait_for("phrase fields", fields)[index])
            self.device.shell(f"input text {value}")
        self.device.shell("input keyevent KEYCODE_BACK")
        self._tap_node(self.scroll_to("添加快捷短语"))
        self.scroll_to(f"[{code}]  {text}")
        self.shot("phrase-added")

    def note_vibrations(self):
        self.vibrations_before = set(self.vibrations())

    def expect_vibration(self, milliseconds):
        wanted = f"duration={milliseconds}}}"
        new = [line for created, line in self.vibrations().items() if created not in self.vibrations_before]
        self.observed.append({"new vibrations": len(new)})
        if not any(wanted in line for line in new):
            raise Failure("vibrator history of the app", f"a new entry with {wanted}", new[-3:])
        log = self.device.adb("logcat", "-d", check=False).decode(errors="replace")
        if "android.permission.VIBRATE" in log:
            raise Failure("logcat", "no permission complaint", "android.permission.VIBRATE mentioned")

    def vibrations(self):
        out = self.device.shell("dumpsys vibrator_manager", check=False)
        return {line.split("createTime: ")[1].split(",")[0]: line.strip()
                for line in out.splitlines() if PACKAGE in line and "createTime: " in line}


    def ime_pid(self):
        return self.device.shell(f"pidof {PACKAGE}", check=False).strip()

    def kill_ime(self):
        old = self.ime_pid()
        self.device.shell("input keyevent KEYCODE_HOME")
        self.device.run_as(f"kill -9 {old}", check=False)
        wait_for("old process gone", lambda: old not in self.ime_pid().split())
        self.device.shell(f"ime set {IME}")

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
        log = self.device.adb("logcat", "-b", "crash", "-d", check=False).decode(errors="replace")
        return log if PACKAGE in log else ""

    def anrs(self):
        log = self.device.adb("logcat", "-b", "events", "-d", check=False).decode(errors="replace")
        return [line for line in log.splitlines() if "am_anr" in line]

    def full_log(self):
        return self.device.adb("logcat", "-b", "all", "-d", check=False).decode(errors="replace")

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
