# 模拟器与设备上的端到端测试

`run.py` 用 `adb` 从软键盘操作调试包，再从只存在于调试包的测试页（`app/src/debug`）读回结果。
需要 Python 3.11 以上和 Android SDK（`platform-tools`、`emulator`、`cmdline-tools`、
`system-images;android-34;default;x86_64`，Apple 芯片用 `arm64-v8a`）。SDK 与 NDK 的装法见
[根目录 README](../../README.md)。Windows 上在 Git Bash 里跑，下面命令里的 `python3` 换成 `python`。

## 系统镜像

用不带谷歌应用的 `default` 镜像。带谷歌应用的镜像（例如 `google_apis`）预装 Gboard 和一批谷歌应用：
开机后它们在后台做初始化，机器忙到弹出“系统界面没有响应”盖住编辑框；默认输入法还会被改回 Gboard，
用例报“当前输入法是 ...”。

在自己机器上换别的镜像（`E2E_IMAGE`）可以跑，但要预期上面两种失败。`run.py` 每条用例开始时停用其他输入法，
挡不住系统在用例中途改回去。`E2E_IMAGE` 只在新建 AVD 时生效：已经有 `msime_e2e` 时先删掉它，或用 `E2E_AVD` 换一个名字。

## 跑法

```bash
bash gradlew assembleDebug
export ANDROID_HOME=<SDK 目录>
bash tests/e2e/batch.sh app/build/outputs/apk/debug/app-debug.apk build/results/typing
```

脚本只在自己启动的模拟器上工作，因为它们会卸载调试包、清应用数据、改系统语言和几项系统设置。
`emulator.sh` 用专用的 AVD（`E2E_AVD`，默认 `msime_e2e`，不存在时新建），挑一个空闲端口无界面启动，
跑完命令后只关它自己启动的那个进程。下面几种情况它直接报错退出：同名 AVD 不是它建的、该 AVD 已经在运行、
`E2E_PORT` 指定的端口上已有设备。`run.py` 和 `upgrade.py` 在别的设备或真机上拒绝运行。

其他环境变量：`E2E_IMAGE`、`E2E_DEVICE`（新建 AVD 用，默认 `pixel_6`）、`E2E_MEMORY`（默认 1536 MB）、
`E2E_ACCEL`（`auto`、`on`、`off`）。x86_64 镜像在 Linux 上需要 KVM；没有时设 `E2E_ACCEL=off`，会慢很多倍。
每次都冷启动（`-no-snapshot`），`E2E_CORES` 默认 4。

`run.py` 在第一条用例前关掉系统的错误弹窗，等设备负载降下来（最多 300 秒，超时照常开始并记下），
再做一次不计分的预热：开页面、弹键盘、打一个键。这两步的耗时（含首次解开词库）写在结果目录的 `warmup.json`。
出现过“应用没有响应”会记在结果里，是被测应用的就判失败。

只跑几个用例时，让 `emulator.sh` 直接带 `run.py`：

```bash
bash tests/e2e/emulator.sh \
  python3 tests/e2e/run.py --apk app/build/outputs/apk/debug/app-debug.apk -k 'smoke*'
```

| 参数 | 含义 |
|---|---|
| `-k 名称` | 只跑匹配的用例，可用通配符，可重复 |
| `--shard I/N` | 跑 N 份里的第 I 份，结果写到 `results-IofN.json` |
| `-s 设备号` | 默认取 `ANDROID_SERIAL` |
| `--apk 路径` | 先安装这个调试包 |
| `--out 目录` | 结果与截图（默认 `build/e2e`） |
| `--adb 路径` | adb 可执行文件 |
| `--cases 文件` | 换一个用例文件 |
| `--keep-data` | 用例开始前不清应用数据，升级检查用 |
| `--list` | 列出用例 |

有用例失败、出错，或标了已知失败却通过时，退出码非零。失败会打印用例、步骤、期望值、实际值和当时的截图，
没通过的用例在自己的结果目录里留两份日志：`logcat.txt` 只有与输入法有关的行，
`logcat-full.txt` 是全的。

每条用例开始时停用模拟器里的其他输入法，把被测应用设为默认并读回确认；等键盘时发现默认输入法换了人，
当场失败并写出当前是哪一个。用例期间应用崩溃一律算失败，标了已知失败的也一样。

用例按中文文字找按钮和条目，模拟器是英文时 `run.py` 先把系统语言切成中文。

仓库的 `e2e` 工作流每周跑一次全部用例，也可以在 Actions 页手动触发，不挡 PR。机器没有硬件虚拟化时它第一步就失败，
报「不支持」。结果与截图在它的产物里。

## 冒烟与升级检查

```bash
ANDROID_HOME=<SDK 目录> bash tests/e2e/smoke.sh --base origin/main
```

它构建当前树的调试包，在模拟器上各打一次拼音、五笔和英文，并检查崩溃日志。给了 `--base` 时先装基线的包、
造一条短语、学一个词、改一个设置，把它设为默认输入法，再覆盖安装当前的包，核对数据和默认输入法都还在。
`--base` 不是一个存在的提交时报错；基线里还没有测试页时跳过升级检查，并打印一行说明。没有旧包可比时，
改为把当前的包在自己上面再覆盖安装一次，核对设置和默认输入法还在（结果在 `reinstall/`）。
两个包在同一台机器上打，签名相同。结果、截图和 `logcat.txt` 在 `build/smoke`。

调试包已经打好时用 `--apk 当前.apk`，基线的用 `--base-apk 基线.apk`，脚本就不再构建。

PR 改了 `app/src/main`、`app/src/debug`、`app/build.gradle.kts`、`engine/` 或 `tests/e2e/` 时（纯文档改动除外），
`e2e-smoke` 工作流跑同一个脚本。它还不是合并的必需项。

## 设备上的单元用例

`app/src` 下有 `androidTest` 源码集时，`smoke.sh` 先构建它，在同一台模拟器上跑 `connectedDebugAndroidTest`
（不留常驻的构建进程），把跑了几条、哪几条失败写在输出末尾，XML 结果在 `build/smoke/instrumented`。
一条都没跑到也算没过。没有这个源码集时打印一行“跳过”。

## 用例文件

| 文件 | 内容 |
|---|---|
| `cases.py` | 打字主流程（默认） |
| `cases_editors.py` | 编辑框行为：多行框回车、网页输入框、行内补全 |
| `cases_smoke.py`、`cases_upgrade_*.py` | 冒烟与升级检查 |

行内补全与网页输入框由测试页模拟（后者是 WebView），不是真浏览器。

## 跑一批并打包结果

```bash
ANDROID_HOME=<SDK 目录> bash tests/e2e/batch.sh app-debug.apk build/results/editors --cases tests/e2e/cases_editors.py
```

`batch.sh` 启动模拟器、装包、跑用例文件，并把结果打包成 `build/results/editors.tar.gz`。

## 脚本自己的测试

不需要设备和 SDK（用假的 `adb` 与 `emulator`）：

```bash
python3 -m unittest discover -s tests/e2e
```

## 加一条用例

在 `cases.py` 的 `CASES` 末尾追加，驱动不用改。

```python
case("scheme-wubi-hello", ("type", "wqvb"), expect("", "wqvb"), ("key", "space"), expect("你好", ""),
     prefs={"chinese_scheme": 2})
```

`expect(committed, preedit)` 分别核对组合区之外和之内的文字，另有关键字参数核对 `text`、`cursor`、`actions`
（编辑器动作号）。打字与点候选之间放一个 `expect`，用例才会等键盘。

`field` 选测试页的编辑框：`text`、`multiline`、`search`、`nolearn`、`short_message`、`email_subject`、
`web_multiline`、`uri`、`person_name`、`email`、`long_message`、`web_edit`、`password`、`visible_password`、
`web_password`、`number_password`、`send_multiline`（带发送动作的多行框）、`bare_multiline`（未指定动作的
多行框）、`address`（在光标后补全并选中）、`web_page`（WebView 多行框，带一个用脚本清空它的按钮）。

`prefs` 在应用启动前写进它的设置。

| 步骤 | 参数 |
|---|---|
| `type` | 当前布局上的字符：字母、九宫格数字、注音、空格 |
| `key` | `space`、`delete`、`enter`、`shift`、`lang`、`symbols`、`,`、`.` |
| `hold_key`、`swipe_key` | 键；键与方向 |
| `alternate` | 键、弹层备选个数、要滑到的下标 |
| `cand`、`cand_long`、`cand_edge` | 当前页的格子；`cand_edge` 点它的左缘 |
| `cand_button` | `next`、`prev`、`expand` |
| `expanded`、`expanded_long` | 格子号，或 `next`、`prev`、`delete`、`close` |
| `toolbar` | `menu`、`settings`、`trad`、`clipboard`、`emoji` |
| `tap_text`、`wait_text` | 界面上的文字 |
| `wait_view`、`wait_gone` | 键盘里的视图 id |
| `picker` | 表情或符号网格的格子 |
| `copy`、`copy_sensitive` | 让测试页放进剪贴板的文字 |
| `clipboard` | 剪贴板面板里应有的条目：`first`、`present`、`absent` |
| `pref` | 存储名、检查函数、说明、设置文件 |
| `toggle_setting`、`add_phrase` | 开关名称；编码与短语 |
| `layout` | 屏幕上的布局与设置不同时，例如密码框 |
| `field`、`rotate`、`night`、`kill_ime`、`shell`、`shot`、`call` | 见 `run.py` |

候选文字画在画布上，用例读不到。要证明某个候选是什么，就把它上屏；截图（`shot`）只留外观，不作断言。

`known_fail="原因"` 保留还没修的缺陷的用例。它报 `XFAIL`；修好后报 `XPASS` 并使整轮失败，直到去掉标记。
`XFAIL` 只说明用例失败了，要看结果里的 `actual` 确认是因为写明的原因。

## 几何位置

按键、候选和网格位置由 `keyboard.py` 按设备报告的视图边界、用与视图相同的算法算出。布局改了，这里要同步改。
