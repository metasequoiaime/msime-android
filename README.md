> **WIP (Work In Progress)** — 本项目仍在开发中，功能与界面持续迭代，暂不保证稳定性。

# msime-android（水杉输入法）

<!-- 不在本仓：MSIME-Windows/scripts/build-dictionary.py quanpin/quanpin_utils.cpp quanpin/fuzzy_pinyin.h contracts/punctuation/policy.h core/punctuation_policy.cpp shuangpin/shuangpin_profile.cpp crates/engine/src/nine_key.rs japanese/romaji_converter.cpp -->
<!-- 不在本仓：data/theme/Theme.kt ThemePreset.kt ThemePrefs.kt data/InputFeedbacks.kt input/keyboard/KeyView.kt CustomGestureView.kt KeyDefPreset.kt crates/client-core/src/clipboard.rs -->

一个**纯 Android 输入法**：中文名「水杉输入法」，英文名 msime-android；Material 3 界面（AndroidX + Material Components）+ 原生 C++17 输入引擎（JNI）。

> **界面规范**：UI 风格尽可能参考 **Gboard** 与 **fcitx5-android**，坚持简洁优雅；键盘、候选条、面板与设置页复用统一组件，不堆砌控件和弹窗。
>
> **开源协议**：本项目以 **LGPL-2.1-or-later** 发布（见 `LICENSE`）。
> 界面与交互壳层参考/改编自 [fcitx5-android](https://github.com/fcitx5-android/fcitx5-android)
> （LGPL-2.1-or-later，Copyright 2021-2026 Fcitx5 for Android Contributors），
> 仅使用其 Android 壳层设计，**核心输入算法全部为本项目自有 C++ 引擎**。
> 详细致谢与文件对应关系见 `NOTICE.md`。
算法来自两个上游项目的移植与重写：

- `../msime`（Rust 跨平台版）→ 提取 Android 壳子的交互模型与**九宫格 / 14 键 / 18 键**、简拼混输、整句、
  前缀补全、模糊音、用户词库学习、V 模式、本地混输等算法，**全部用 C++ 重写**（原项目无 Rust 留在本仓库）。
- `../MSIME-Windows`（C++ Windows 版）→ 引入其核心功能：全拼/双拼（9 套方案）/五笔 86、中文标点策略
  （成对引号、书名号嵌套、成对标点）、简繁转换、英文候选、剪贴板历史、符号/Emoji/颜文字、日期时间、快捷短语、
  日文罗马音等。

## 目录结构

```
msime-android/
├── engine/                       # C++17 核心引擎（可独立在主机上编译测试）
│   ├── include/msime/            # 公共头文件
│   │   ├── utf8.h                # UTF-8/16/32 转换、字符分类
│   │   ├── zhuyin.h              # 大千注音键盘、音节解析、注音解码
│   │   ├── helpcode.h            # 辅助码（形码）表
│   │   ├── syllables.h           # 429 个完整音节、音节切分/图枚举、ü 归一
│   │   ├── fuzzy.h               # 11 条模糊音规则（位掩码与 Windows 设置一致）
│   │   ├── dictionary.h          # 紧凑二进制词库（拼音/英文/五笔通用）
│   │   ├── shuangpin.h           # 9 套双拼方案（小鹤/自然码/首道/微软/搜狗/紫光/智能ABC/国标/加加）
│   │   ├── lattice.h             # 候选解码：全拼、简拼/混拼、模糊、整句 Viterbi、前缀补全
│   │   ├── nine_key.h            # 九宫格/14键/18键 SpellingTable + 波束搜索 + 英文 T9
│   │   ├── japanese.h            # 罗马音 → 平假名/片假名
│   │   ├── local_modes.h         # 日期时间/Emoji/颜文字/符号/快捷短语/V 模式/数字转换
│   │   ├── punctuation.h         # 中文标点策略、全半角、简繁转换
│   │   ├── user_dictionary.h     # 用户词库 + 调频持久化
│   │   ├── session.h             # 会话状态机（组字、候选、选词、学习、模式切换）
│   │   └── capi.h                # 稳定 C 接口（JNI 与主机测试共用）
│   └── src/                      # 对应实现
├── app/                          # Android 应用
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── cpp/                  # JNI 桥 + NDK CMakeLists（编译 engine 为 libmsime.so）
│       ├── java/app/msime/android/
│       │   ├── core/             # MsimeInputService、MsimeEngine(JNI)、AssetInstaller、PanelView（选择器）
│       │   ├── keyboard/         # KeyboardLayouts、KeyboardView、KeyPopup、CandidateView、ExpandedCandidateView、PreeditChip
│       │   ├── input/            # InputFeedbacks（按键音效/震动反馈）
│       │   ├── settings/         # SettingsStore、SettingsActivity
│       │   ├── clipboard/        # ClipboardHistory、ClipboardPanel（剪贴板窗口）
│       │   ├── dictionary/       # DictionaryActivity（用户词库/快捷短语管理）
│       │   └── home/             # HomeActivity（启用引导/状态检查）
│       ├── res/                  # 布局、字符串、主题、method.xml、图标
│       └── assets/dict/          # 词库：pinyin.dict / english.dict / wubi.dict
├── tools/build_dict.py           # 从 MSIME-Windows 的 SQLite 词库导出紧凑二进制词库
└── tests/                        # 主机端 C++ 测试（无需 Android SDK）
```

## 已实现功能

**输入方案**
- 全拼（26 键）、双拼（9 套方案可切换）
- 九宫格（9 键）、14 键、18 键（按字母归组的组码键盘，与 msime 的 `KeyGrid` 一致）
- 五笔 86 / 98 / 新世纪（码表来自 MSIME-Windows `msime.db` 的 `wubi86` / `wubi98` / `wubixsj` 表，设置中切换）
- 注音（大千 bopomofo 键盘，声母/介音/韵母/声调键，`zhuyin.dict` 9 万条）
- 辅助码（形码筛选）：自然码 / 小鹤 / 蓝天小雨点 / 首右 2.0 / 首右 Plus / 拼音加加
  （全拼末尾大写字母：单码 `aE` 优先匹配、双码 `aEK` 严格筛选；词表来自 MSIME-Windows `helpcodes/`）
- 简拼与全拼混拼（`nh`、`nhao`、`zhly` 等，基于词库 `jp` 索引 + token 过滤）
- 整句输入（音节图 + 词格 Viterbi，多字词长度奖励）
- 长词前缀补全（4 字以上首选词补全更长词）
- 模糊音 11 条（z/zh、c/ch、s/sh、n/l、f/h、r/l、an/ang、en/eng、in/ing、ian/iang、uan/uang）
- 大写开头原样候选
- 日文罗马音（平假名/片假名，拗音、促音、拨音、长音）

**候选与学习**
- 精确词、模糊词、简拼词、整句、前缀、用户词统一打分排序
- 选词自动学习到用户词库（TSV 持久化，重启保留）
- 部分候选消耗前缀输入、剩余输入继续组字（`nihaoshijie` 选「你好」后剩 `shijie`）
- 候选长按：置顶该候选（固定到首位）/ 从用户词库删除
- 用户词库导入导出（DictionaryActivity 剪贴板）
- 九宫格：按音节频度先验的波束搜索、多切分路径、前缀补全、英文 T9

**界面与交互**
- 工具栏快捷切换：中/英、简/繁、中/英标点、全/半角、设置
- 表情面板按类别分页（表情/人物/动物/食物/活动/旅行/物品/符号/旗帜，共 1935 个 emoji）
- 符号面板 10 组（标点/数学/序号/单位/箭头/字母/假名/部件/数符/杂项，约 4800 个符号）
- 智能标点：中文标点后按空格自动转为英文标点并消耗空格
- 输入统计（仅本机，默认关闭，从旧版带计数升级的保持开启）：字数、活跃时长、按键与选词次数，从设置里的「输入统计」进页面开关、查看、清空
- 异步初始化：资源拷贝与词库加载在后台线程，键盘先出现，加载期间显示「词库加载中…」
- 深色模式配色、按键震动反馈

**本地混输与工具**
- 中文标点策略（`，。？！；：（）【】、·￥……——`、成对引号 `“”‘’`、书名号嵌套 `《》〈〉`）
- 全角/半角、简体/繁体（常用字表）切换
- 成对标点自动补全
- 日期时间（`rq`/`riqi`/`date`、`sj`/`shijian`/`time`、`xq`/`xingqi`/`week`、`rqsj`/`datetime`）
- Emoji、颜文字（关键字触发，如 `weixiao`/`微笑`）
- 快捷短语（编码 + 内容，可增删）
- V 模式：算术表达式（`v1+2*3` → 7）、中文数字/大写金额
- 英文候选与补全（6 万词，英文模式独立输入；中文候选尾部混入）
- 符号面板（7 组：常用/标点/数学/序号/单位/箭头/假名）
- 剪贴板历史（自动记录 + 面板选择/删除）
- 输入法设置页、词库管理页、启用引导页

**界面（Material 3 · Gboard 风格）**
- 应用主题 `Theme.Material3.DayNight.NoActionBar`，以水杉绿（#2E6B4F）为种子的 M3 色板，支持深色模式
- 首页、设置、词库页使用 MaterialCardView / MaterialButton / MaterialButtonToggleGroup / Chip / MaterialSwitch / MaterialAlertDialog
- **键盘 1:1 复刻 Gboard 18.6（小米 12S Pro 真机实测，411dp 宽）**：
  键宽 35dp、键高 50dp、横缝 6dp、竖缝 12dp、左右边距 5dp、圆角 6dp；
  首行数字提示 1–0、第二行 @ # $ - & - + ( )、第三行 ` " . : ; ! ?、
  Shift / 退格 / ?123 / 回车 55dp（?123 与回车为胶囊形）、空格 157dp、地球键与空格为白色键；
  顶部工具栏 5 个 24dp 图标（四宫格菜单 / 设置 / 简繁 / 剪贴板 / 表情）中心距边缘 22.7dp；
  底部留 12dp（导航栏之上）；深色配色取自真机：面板 #1E1F25、字母键 #38393F、功能键 #404659、文字 #E2E2E9
- **顶部单行**（与 Gboard 一致）：组字时显示候选条（等宽单元 + 24dp 高 1dp 分隔线 + 首选 Medium 20sp + `⌄` 展开），
  上方左侧悬浮预编辑标签（「ni hao」，24dp 高、右上圆角）；空闲或点 `⌄` 时同一行切换为图标工具栏
- **中文组字态细节**：Shift 键变为「词」；回车键在搜索框显示放大镜、其余显示回车箭头；空格显示「拼音 / English」
- **图标与字体统一**：全部图标取自 Google Material Icons（arrow_upward、backspace、keyboard_return、search、
  language、expand_more、chevron_left、settings、content_paste、translate、more_horiz、mood、四宫格）；
  文字统一使用 Google **Noto Sans SC**（Regular 400 / Medium 500，各 2.5MB 子集，`tools/subset_font.py` 生成）
- **调试包**：`applicationIdSuffix ".dev"`（`app.msime.android.dev`），可与正式/上游安装共存；真机安装脚本 `tools/install_real.sh`

**主题配色（Material You）**
- 设置 → 主题：「跟随系统取色」开关 + 8 个预设色（水杉绿 / 靛蓝 / 紫藤 / 樱花 / 琥珀 / 青碧 / 石墨 / 玫红）
- 跟随系统：API 31+ 读取系统动态强调色（`system_accent1_500`）作为种子；手动：使用所选种子色
- 统一用 `SchemeTonalSpot`（Material Color Utilities）生成 M3 色调方案：Activity 通过
  `DynamicColors.applyToActivityIfAvailable(content-based seed)` 应用，键盘/候选条/面板由同一方案派生
  （面板 = neutral tone 93/12，字母键 = 100/17，功能键 = primary tone 90/25，文字 = 10/90，提示 = neutralVariant 30/80）
- 首页、设置、词库页全部改为 Gboard 式紧凑列表：小号分区标题 + 20dp 圆角卡片 + 图标行（图标/标题/副标题/箭头）
  + MaterialSwitch + 分段按钮 + 紧凑 Chip
- 输入法在系统「屏幕键盘」中归类为 **中文（简体）**（单一 zh_CN 子类型）
- 应用图标：水杉树矢量自适应图标

**Android 交互（壳层参照 fcitx5-android）**
- 按键气泡预览（按下时在按键上方浮出放大气泡，可开关）
- 长按字母弹出 **替代键面板**（重音字母 / 大写 / 数字，fcitx5 PopupPreset，可滑动选择）
- 字母键上下滑动输入角标符号（方向可设：关闭 / 下滑 / 上滑）
- 长按退格连删（50ms 重复，fcitx5 重复节奏）；删除左滑清空组字 / 删一字
- 长按逗号 / 句号 / 空格 / 回车弹出 **fcitx5 风格菜单**（表情、符号、剪贴板、快捷短语、收起键盘等）
- 空格左右滑动：组字时翻候选页，空闲时移动光标
- 候选条：fcitx5 候选标签（1–9）/ 文本 / 注释三段式，分页箭头、滑动翻页、按下高亮
- 点击候选条 `⌄` 展开 **候选网格**（fcitx5 ExpandedCandidateView：翻页、退格、收起、长按操作）
- 长按候选弹出菜单：置顶 / 从用户词库删除 / 复制
- **选择器**（fcitx5 Picker）：分类标签 + 网格 + 左右滑动翻页 + 底部页码进度条 + 最近使用分类 + 底部 ABC/删除/空格/回车操作行
- **剪贴板窗口**（fcitx5 ClipboardUi）：历史列表、置顶/取消置顶、删除、清空、空状态提示；容量 50/100/200/500/1000 可调（策略移植自 `../msime`）
- 中/英切换、Shift 大写（可设保持大写）、简繁 / 标点 / 全半角快捷切换
- 密码输入框自动切英文；回车键按 EditorInfo 动作显示搜索 / 发送 / 下一项图标
- 按键反馈：音效与震动可设为「跟随系统 / 开启 / 关闭」，支持震动时长、振幅、音效音量
- 键盘外观：8 套键盘主题（跟随 Material You / Material Light·Dark / Pixel Light·Dark / Nord Dark / AMOLED 黑 / 透明深色）、按键边框与描边、圆角、横纵间距、键盘高度百分比
- 首页为启用 / 选择输入法状态检查清单，设置页含「键盘与交互」「主题」「剪贴板容量」「开源许可与致谢」

## 构建

### 开发环境

先装 Git 和 Python 3.11 以上，再让自检列出还缺什么、每一项怎么装（Windows 上命令是 `python`）：

```bash
python3 -B tools/gate.py --doctor
```

需要的工具：CMake 3.18 以上、make、g++、JDK 17（到 21）、Android SDK（platform 34、SDK 里的 CMake 3.22.1、接受许可）、
clang-format 18、ktlint 1.8.0（`bash tools/install-ktlint.sh`）。只在模拟器或真机上验证时另需 adb、emulator 和系统镜像。
NDK 由 Gradle 在首次构建时自动下载。

| 系统 | 能做什么 |
|---|---|
| Linux | 全部。CI 跑在 Ubuntu 上 |
| macOS | 系统自带的 gcov 是 LLVM 版本，完整闸门里的覆盖率一步需要 GCC 的 gcov。macOS 没有持续验证 |
| Windows | 引擎测试要 g++ 和 make，在 WSL2 里做；单元测试和构建 APK 用 `gradlew.bat` |

克隆后运行一次 `tools/setup-hooks.sh`，让提交和推送自动跑闸门。各道闸门查什么见 [docs/quality-gates.md](docs/quality-gates.md)。

### 1. 重新生成词库（可选，已随仓库提供）

词库源数据统一使用同组织仓库 [`metasequoiaime/msime-seed-dicts`](https://github.com/metasequoiaime/msime-seed-dicts)
（`sources/`、`custom/`），不要使用来源不明的旧词库或本地临时导出。固定 seed-dicts commit 并保留其
`NOTICE.md` 与 `upstream.lock.json`；各上游词库保留各自许可与署名（rime-ice GPL-3.0、万象 CC BY 4.0、
SCOWL、ECDICT MIT 等）。

当前流程先由 `MSIME-Windows/scripts/build-dictionary.py` 读取 seed-dicts 生成 SQLite，再导出 Android 资产：

```bash
# 1) 克隆词库种子仓（与本仓、MSIME-Windows 同级）
git clone https://github.com/metasequoiaime/msime-seed-dicts ../msime-seed-dicts
# 2) 用 seed-dicts 构建 MSIME-Windows 的 SQLite 词库（依赖见 MSIME-Windows 贡献指南）
python3 ../MSIME-Windows/scripts/build-dictionary.py --dictionary ../msime-seed-dicts
# 3) 导出 Android 紧凑二进制词库
python3 tools/build_dict.py ../MSIME-Windows/MetasequoiaImeDict/out app/src/main/assets/dict
```

导出策略见 `tools/build_dict.py`：按长度与权重截断，约 26.8 万拼音词条 / 6 万英文词 / 9 万五笔码（合计约 13 MB）。
如需完全摆脱 Windows 仓构建链路，可另开 issue 直接接入 `msime-seed-dicts` 构建器。

### 2. 构建 APK

```bash
bash gradlew assembleDebug   # 输出 app/build/outputs/apk/debug/app-debug.apk
```

NDK 构建由 `app/src/main/cpp/CMakeLists.txt` 驱动：把 `engine/src/*.cpp` 与 `jni_bridge.cpp` 编成 `libmsime.so`
（`ANDROID_STL=c++_static`，仅依赖 `log`），ABI 为 `arm64-v8a`、`armeabi-v7a`、`x86_64`。

### 2.1 在模拟器上运行（x86_64）

```bash
# 一次性准备：emulator + system image + AVD
sdkmanager "emulator" "system-images;android-34;default;x86_64"
echo no | avdmanager create avd -n msime_test -k "system-images;android-34;default;x86_64" -d pixel_5
# 构建、启动模拟器、安装并启用输入法
bash tools/run_emulator.sh
```

APK 默认包含 `arm64-v8a` / `armeabi-v7a` / `x86_64` 三个 ABI；`HomeActivity` 顶部有一个
测试输入框，点它即可唤出键盘。已实测：全拼 `nihao` → 你好、九宫格 `64426` → 你好、
简繁切换、中文标点与空格智能转换、Emoji 分类面板与插入。

### 3. 主机端引擎测试（无需 Android SDK）

```bash
bash tests/run_tests.sh
```

覆盖：音节切分、模糊音、标点策略、数字/V 模式、双拼编解码、全拼/简拼/混拼/整句、前缀候选与剩余组字、
用户词库学习、九宫格（含 14 键、英文 T9、长句）、五笔、日文罗马音、英文模式、繁体输出、符号面板。

## 引擎调用关系

```
Kotlin 键盘/候选视图
   │  Key 事件
   ▼
MsimeInputService ──► MsimeEngine (JNI) ──► capi.cpp ──► Session
                                                   │
             ┌─────────────────────────────────────┼──────────────────────────┐
             ▼                                     ▼                          ▼
     decode_quanpin / decode_readings        NineKeyDecoder           本地混输（日期/Emoji/短语/V）
     (lattice.cpp)                           (nine_key.cpp)
             │                                     │
             ▼                                     ▼
      Dictionary（pinyin/english/wubi）    UserDictionary（学习/持久化）
```

`Session` 是唯一状态机：维护 `raw_` 组字串、`candidates_`、`PunctuationPolicy` 状态、模式与选项；
JNI 只是薄封装（`jni_bridge.cpp` → `capi.cpp`），因此同一套引擎逻辑可在主机上直接测试。

## 与上游的对应

| 本仓库 | 来源 |
|---|---|
| `syllables.cpp` 音节表、切分图、ü 归一 | MSIME-Windows `quanpin/quanpin_utils.cpp` |
| `fuzzy.cpp` 模糊音规则与权重 | MSIME-Windows `quanpin/fuzzy_pinyin.h` |
| `punctuation/policy.cpp` 中文标点策略 | MSIME-Windows `contracts/punctuation/policy.h` + `core/punctuation_policy.cpp` |
| `shuangpin.cpp` 9 套方案 | MSIME-Windows `shuangpin/shuangpin_profile.cpp` |
| `nine_key.cpp` 键盘分组、SpellingTable、波束/先验 | msime `crates/engine/src/nine_key.rs` |
| `lattice.cpp` 简拼混拼、整句、前缀补全、打分 | msime `crates/engine` + MSIME-Windows `quanpin/` |
| `modes/` 日期时间/V 模式/Emoji/符号 | MSIME-Windows `local_modes/`、msime `local/` |
| `japanese.cpp` 罗马音表 | MSIME-Windows `japanese/romaji_converter.cpp` |
| 词库数据（`pinyin.dict`/`english.dict`/`wubi.dict`） | MSIME-Windows `MetasequoiaImeDict/out/msime.db`、`english.db` |
| `ThemeManager` 键盘主题 / 令牌 | fcitx5-android `data/theme/Theme.kt`、`ThemePreset.kt`、`ThemePrefs.kt` |
| `InputFeedbacks` 按键反馈 | fcitx5-android `data/InputFeedbacks.kt` |
| `KeyPopup` / `KeyboardView` 交互 | fcitx5-android `input/popup/*`、`input/keyboard/KeyView.kt`、`CustomGestureView.kt`、`KeyDefPreset.kt` |
| `CandidateView` / `ExpandedCandidateView` | fcitx5-android `input/candidates/*` |
| `PanelView` 选择器 / `ClipboardPanel` | fcitx5-android `input/picker/*`、`input/clipboard/*` |
| `ClipboardHistory` 置顶 / 容量 / 校验 | 自有上游 `../msime` `crates/client-core/src/clipboard.rs` |

> 说明：Rust 引擎中依赖神经重排（ONNX）、云候选、语音、手写、OCR 等重型模块未移植；
> 本仓库聚焦 Android 本地输入法的完整可用闭环。


## 开源协议与致谢

- 本项目：**LGPL-2.1-or-later**（`LICENSE`）。
- 壳层参考/改编自 **fcitx5-android**（LGPL-2.1-or-later，Copyright 2021-2026 Fcitx5 for Android Contributors），
  参考源码清单见 `NOTICE.md`；其许可证全文见 `LICENSE-fcitx5-android-LGPL-2.1.txt`。
- 核心算法来自自有项目 `../msime`（Rust）与 `../MSIME-Windows`（C++），由本仓库 C++ 引擎实现；
  剪贴板历史的置顶 / 排序 / 容量 / 文本校验策略移植自 `../msime`。
- 字体 Noto Sans SC（SIL OFL 1.1）、图标 Material Icons（Apache-2.0）。
- 通过 APK 获取本软件时，可向分发者索取对应源码以遵守 LGPL-2.1 第 6 条要求。
