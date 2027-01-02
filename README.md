
<!-- 不在本仓：quanpin/quanpin_utils.cpp quanpin/fuzzy_pinyin.h contracts/punctuation/policy.h core/punctuation_policy.cpp shuangpin/shuangpin_profile.cpp crates/engine/src/nine_key.rs japanese/romaji_converter.cpp -->
<!-- 不在本仓：data/theme/Theme.kt ThemePreset.kt ThemePrefs.kt data/InputFeedbacks.kt input/keyboard/KeyView.kt CustomGestureView.kt KeyDefPreset.kt crates/client-core/src/clipboard.rs -->
> **WIP (Work In Progress)** — 本项目仍在开发中，功能与界面持续迭代，暂不保证稳定性。

# msime-android（水杉输入法）

一个**纯 Android 输入法**：中文名「水杉输入法」，英文名 msime-android；Material 3 界面（AndroidX + Material Components）+ 原生 C++17 输入引擎（JNI）。

> **界面规范**：UI 风格尽可能参考 **Gboard** 与 **fcitx5-android**，坚持简洁优雅；键盘、候选条、面板与设置页复用统一组件，不堆砌控件和弹窗。
>
> **开源协议**：本项目以 **GPL-3.0-only** 发布（见 `LICENSE`）。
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
├── engine/                  # C++17 引擎，可在主机上单独编译和测试
│   ├── include/msime/       # 公共头文件与 C 接口（capi.h、capi/）
│   ├── src/
│   │   ├── composition/     # 按键序列与组字状态
│   │   ├── schemes/         # 全拼、双拼、九宫格、五笔、注音、辅助码
│   │   ├── modes/           # 本地快捷模式
│   │   ├── lookup/          # 词格整句、简拼、补全、纠错
│   │   ├── providers/       # 混入候选（英文、字母词、emoji、短语等）
│   │   ├── arrangement/     # 候选排位、去重、固定位置
│   │   ├── learning/        # 用户词、调频、快捷短语的落盘
│   │   ├── punctuation/     # 标点策略
│   │   ├── output/          # 简繁、全半角、中英文间距
│   │   ├── neural/          # 神经重排的推理
│   │   ├── handwriting/     # 手写模型读取与识别（Zinnia）
│   │   └── resources/       # 词库、码表、模型的加载
│   └── third_party/kenlm/   # 语言模型读取库
├── app/src/main/
│   ├── cpp/                 # JNI 桥与 NDK CMakeLists（生成 libmsime.so）
│   ├── java/app/msime/android/
│   │   ├── core/、ime/、engine/          # 输入法服务、输入控制、引擎的 JNI 封装
│   │   ├── keyboard/、panels/、clipboard/  # 键盘、候选条与各面板
│   │   ├── settings/、home/、dictionary/   # 设置页、各子页面、词库页
│   │   ├── services/                     # 云候选、AI、翻译、语音、同步、检查更新
│   │   ├── net/、credentials/、privacy/    # 请求层、密钥存储、敏感输入判断
│   │   ├── handwriting/、neural/、resources/  # 手写、重排调度、可选资源下载与导入
│   │   └── data/、upgrade/               # 统计与备份等数据、从已发布版升级
│   └── assets/              # 随包词库、辅助码表、简繁字表
├── contracts/               # 设置项、跨语言枚举、模块依赖方向、资源登记
├── tools/                   # 词库生成、代码生成与质量检查
├── tests/                   # 主机端 C++ 测试与端到端脚本
└── docs/                    # 架构、功能规格
```

哪份信息归哪个模块、依赖方向和线程，见 [docs/architecture.md](docs/architecture.md)。

## 已实现功能

每一类功能的行为和边界写在 [docs/features/](docs/features/) 里，索引见 [docs/README.md](docs/README.md)。

**输入方案**
- 全拼（26 键）、双拼（9 套内置方案，可导入和编辑自定义方案）
- 九宫格（9 键）、14 键、18 键（按字母归组的组码键盘）
- 五笔 86 / 98 / 新世纪，支持混拼音、编码提示、Z 通配、四码自动上屏、第五码顶屏
- 注音（大千键盘，`zhuyin.msd` 约 19 万条）
- 日文：罗马音与 JIS 假名直输。日语词典需另外下载或导入，没装时只出假名
- 英文：独立的英文状态，补全、拼写纠错、自动补空格、音标与释义。短语词库需另外下载或导入
- 辅助码：自然码、小鹤、首右 2.0，可导入自定义码表；支持单码、双码、句中辅助码
- 本地快捷模式：快捷短语、日期时间、拆字、emoji、颜文字、符号、超级简拼、临时英文、临时日语、数字与算式、指令（`/` 引导，默认关闭）

**候选与学习**
- 简拼与全拼混拼、整句、长词补全、模糊音 11 条、全拼自动纠错 4 类、字母词（T恤、卡拉OK）
- 语言模型（KenLM）：可选，下载或导入后整句和补全按模型打分
- 神经整句重排与上下文候选重排：引擎自带的 C++ 推理，模型约 8.4 MB，需在应用里另外下载或导入
- 调频 5 种模式，中文、五笔、日文分别设置；置顶、固定位置、删除
- 词库页：查询、增删改、批量导入导出（拼音、五笔、英文、字母词、日语、快捷短语）
- 扩展词库：把 Rime 或 LibIME 文本词库各导入成一份，单独启用、停用、改名、删除

**联网与识别功能**

以下功能出厂全部关闭。联网功能开启前要确认发什么、发到哪里，请求失败不影响本地输入。密钥经 Android Keystore 加密保存。

- 云候选（Google 输入工具接口）
- AI 联想：OpenAI 兼容接口与多家服务商，另有从本地候选里挑选的 jev
- 候选翻译：哔哩哔哩、腾讯云、阿里云、小牛、DeepLX 兼容服务、AI 服务商。内置中英释义和自定义翻译文件不联网
- 语音输入：多家云端识别服务，或本地离线识别（sherpa-onnx，模型另外下载）；可选文本润色
- 同步：WebDAV 与 S3 兼容存储
- 手写：Zinnia 在设备上识别简体中文和英文，不联网识别；模型另外下载或导入

- 社区目录：不登录浏览、搜索和获取公开的键盘皮肤、短语和词库。第一次打开时说明连到哪里、送出什么，同意之前不发请求

检查更新只在点按钮时发请求。

**数据**
- 备份与恢复（ZIP），可从 Windows 版备份导入词库
- 从已发布版覆盖安装时迁移旧数据，见 [docs/features/upgrade.md](docs/features/upgrade.md)
- 输入统计（仅本机，默认关闭，从旧版带计数升级的保持开启）：字数、活跃时长、按键与选词次数
- 剪贴板历史（默认关闭）
- 触屏皮肤：导入、导出和管理，浅色与深色各用一套，见 [docs/features/skins.md](docs/features/skins.md)
- 插件包：按键音效、指令表、短语表、辅助码表、单词本、符号集，见 [docs/features/plugin-packs.md](docs/features/plugin-packs.md)

**没有做的**
- OCR 不做
- 社区里要登录的功能（发布、评分、收藏、举报、屏蔽作者）
- 专业词库包：生成脚本和资源登记在，引擎不读，应用里不提供下载
- 外部键盘主题包
- 应用内下载安装更新、手写的繁体模型、神经模型的桌面档、Google 矩阵整句
- 随包五笔码表截到每版 90,000 条

**本地工具**
- 中文标点策略（`，。？！；：（）【】、·￥……——`、成对引号、书名号嵌套、成对补全与跨过右半符号、智能标点、标点锁定）
- 全角/半角、简体/繁体（词级转换，台湾与香港写法）、中英文自动空格
- 表情面板按类别分页（表情、人物、动物、食物、活动、旅行、物品、符号、旗帜，共 1934 个 emoji）
- 符号面板 10 组（标点、数学、序号、单位、箭头、字母、假名、部件、数符、杂项，约 4800 个符号）
- 异步初始化：资源拷贝与词库加载在后台线程，键盘先出现，加载期间显示提示

**界面（Material 3 · Gboard 风格）**
- 应用主题 `Theme.Material3.DayNight.NoActionBar`，以水杉绿（#2E6B4F）为种子的 M3 色板，支持深色模式
- 首页、设置、词库页使用 MaterialCardView / MaterialButton / MaterialButtonToggleGroup / Chip / MaterialSwitch / MaterialAlertDialog
- **键盘 1:1 复刻 Gboard 18.6（小米 12S Pro 真机实测，411dp 宽）**：
  键宽 35dp、键高 50dp、横缝 6dp、竖缝 12dp、左右边距 5dp、圆角 6dp；
  首行数字提示 1–0、第二行 @ # $ - & - + ( )、第三行 ` " . : ; ! ?、
  Shift / 退格 / ?123 / 回车 55dp（?123 与回车为胶囊形）、空格 157dp、地球键与空格为白色键；
  顶部工具栏默认 5 个 24dp 图标（四宫格菜单 / 设置 / 简繁 / 剪贴板 / 表情，可在设置里编辑）中心距边缘 22.7dp；
  底部留 12dp（导航栏之上）；深色配色取自真机：面板 #1E1F25、字母键 #38393F、功能键 #404659、文字 #E2E2E9
- **顶部单行**（与 Gboard 一致）：组字时显示候选条（等宽单元 + 24dp 高 1dp 分隔线 + 首选 Medium 20sp + `⌄` 展开），
  上方左侧悬浮预编辑标签（「ni hao」，24dp 高、右上圆角）；空闲或点 `⌄` 时同一行切换为图标工具栏
- **中文组字态细节**：Shift 键变为「词」；回车键在搜索框显示放大镜、其余显示回车箭头；空格显示「拼音 / English」
- **图标与字体统一**：图标大多取自 Google Material Icons（keyboard_return、search、
  language、expand_more、chevron_left、settings、content_paste、translate、more_horiz、mood），上档与退格为自画，来源见 `NOTICE.md`；
  文字统一使用 Google **Noto Sans SC**（Regular 400 / Medium 500，各 2.5MB 子集，`tools/subset_font.py` 生成）
- **调试包**：`applicationIdSuffix ".dev"`（`app.msime.android.dev`），可与正式/上游安装共存；真机安装脚本 `tools/install_real.sh`

**主题配色（Material You）**
- 设置页的外观分类：「跟随系统取色」开关 + 8 个预设色（水杉绿 / 靛蓝 / 紫藤 / 樱花 / 琥珀 / 青碧 / 石墨 / 玫红）
- 跟随系统：API 31+ 读取系统动态强调色（`system_accent1_500`）作为种子；手动：使用所选种子色
- 统一用 `SchemeTonalSpot`（Material Color Utilities）生成 M3 色调方案：Activity 通过
  `DynamicColors.applyToActivityIfAvailable(content-based seed)` 应用，键盘/候选条/面板由同一方案派生
  （面板 = neutral tone 93/12，字母键 = 100/17，功能键 = primary tone 90/25，文字 = 10/90，提示 = neutralVariant 30/80）
- 设置、词库页是紧凑列表：小号分区标题 + 20dp 圆角卡片 + 行（标题/按需的说明/箭头）
  + MaterialSwitch + 分段按钮 + 紧凑 Chip
- 输入法在系统「屏幕键盘」中归类为 **中文（简体）**（单一 zh_CN 子类型）
- 应用图标：水杉树矢量自适应图标

**Android 交互（壳层参照 fcitx5-android）**
- 按键气泡预览（按下时在按键上方浮出放大气泡，可开关）
- 长按字母弹出 **替代键面板**（重音字母 / 大写 / 数字，fcitx5 PopupPreset，可滑动选择）
- 字母键上下滑动输入角标符号（方向可设：关闭 / 下滑 / 上滑）
- 按住删除键左右滑动直接删除与放回，上滑清空、下滑撤回；没有滑轨的场合长按连删（50ms 重复，fcitx5 重复节奏）
- 长按逗号 / 句号 / 空格 / 回车弹出 **fcitx5 风格菜单**（表情、符号、剪贴板、快捷短语、收起键盘等）
- 空格左右滑动：组字时翻候选页，空闲时移动光标
- 候选条：fcitx5 候选标签（1–9）/ 文本 / 注释三段式，分页箭头、滑动翻页、按下高亮
- 点击候选条 `⌄` 展开 **候选网格**（fcitx5 ExpandedCandidateView：翻页、退格、收起、长按操作）
- 长按候选弹出菜单：置顶 / 固定位置 / 删除 / 以词定字 / 查词典 / 翻译 / 朗读 / 复制，按候选能做的列出
- **选择器**（fcitx5 Picker）：分类标签 + 网格 + 左右滑动翻页 + 底部页码进度条 + 最近使用分类 + 底部 ABC/删除/空格/回车操作行
- **统一面板**：表情、颜文字、符号、剪贴板、最近使用用标签切换
- **剪贴板窗口**（fcitx5 ClipboardUi）：历史列表、置顶/取消置顶、删除、清空、空状态提示；容量 50/100/200/500/1000 可调（策略移植自 `../msime`）
- 中/英切换（可按应用记忆）、Shift 大写（可设保持大写）、简繁 / 标点 / 全半角快捷切换
- 单手模式、候选栏高度、滑动符号自定义
- 外接键盘：组字、翻页、选词与快捷键
- 密码输入框自动切英文；回车键按 EditorInfo 动作显示搜索 / 发送 / 下一项图标
- 按键反馈：音效与震动可设为「跟随系统 / 开启 / 关闭」，支持震动时长、振幅、音效音量
- 键盘外观：17 套键盘主题（跟随 Material You / Material Light·Dark / Pixel Light·Dark / Nord Dark / AMOLED 黑 / 透明深色 / 宣纸 / 杨柳青 / 秋桂 / 黛蓝 / 水杉 / 浅色 / 纸白 / 夜青 / 墨）、按键边框与描边、圆角、横纵间距、键盘高度百分比
- 首页在键盘可用前只有一个启用 / 切换按钮，可用后是试打框和常用入口；设置页按分类进子页，带搜索，可用繁体显示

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

随包的拼音、英文和五笔词库（`pinyin.msd`、`english.msd`、`wubi86.msd`、`wubi98.msd`、`wubixsj.msd`）是旧版从 MSIME-Windows 的 SQLite 词库导出的文件。来源、许可与没有查清的部分见 [NOTICE.md](NOTICE.md)；其中 `wubixsj.msd` 仍登记为 unknown。

其余词库由 `tools/dictionary/` 从锁定来源生成：同组织仓库 [`msime-seed-dicts`](https://github.com/metasequoiaime/msime-seed-dicts)
加 `tools/dictionary/sources.lock.json` 里按 SHA256 锁定的上游文件。各上游词库保留各自许可与署名。

```bash
python3 tools/dictionary/fetch.py
python3 tools/dictionary/build.py --seed ../msime-seed-dicts --out <仓外目录>
```

把生成目录顶层的 `.msd` 拷进 `app/src/main/assets/dict/`，上面那五份除外；登记见 [docs/assets.md](docs/assets.md)。

### 2. 构建 APK

```bash
bash gradlew assembleDebug   # 输出 app/build/outputs/apk/debug/app-debug.apk
```

NDK 构建由 `app/src/main/cpp/CMakeLists.txt` 驱动：引擎按 `engine/CMakeLists.txt` 编译，与 `jni_bridge.cpp` 和 `jni` 目录下的源文件
链接成 `libmsime.so`，ABI 为 `arm64-v8a`、`armeabi-v7a`、`x86_64`，最低系统版本 Android 9（API 28）。
本地语音识别用的 sherpa-onnx 由 Gradle 按固定版本下载并校验。

试用包（`assembleTrial`）和 `release` 同一套配置，不可调试，只在应用编号后缀 `.dev`、名字、图标和签名上不同，只带 `arm64-v8a`，
产物在 `app/build/outputs/apk/trial/`。要按时间自动取版本号并连校验值一起取出来：

```bash
bash tools/trial_apk.sh <输出目录>   # 出 APK 与 .sha256
```

设了下面四个环境变量时用它们签名，没设就出未签名包：`MSIME_SIGNING_STORE`（钥匙文件）、
`MSIME_SIGNING_STORE_PASSWORD`、`MSIME_SIGNING_KEY_ALIAS`、`MSIME_SIGNING_KEY_PASSWORD`。
每次用同一把钥匙，后一个包才能覆盖安装前一个。版本号取 `MSIME_VERSION_CODE`，
要比上一个包大。

内测版（构建类型 `beta`）是发给用户的包：应用编号 `app.msime.android.beta`，名字「水杉输入法内测版」
（打开后首页标题仍写「水杉输入法」），版本号取 `versionName`，签名环境变量和试用包相同，只带 `arm64-v8a`，产物在 `app/build/outputs/apk/beta/`。
它和 0.11.0 及更早的 `app.msime.android`、试用包都能同时装，数据各存各的。

`bash tests/e2e/trial.sh` 用一次性钥匙编两个 x86_64 试用包，在模拟器上核覆盖安装后数据还在，并跑冒烟用例。

### 2.1 在模拟器上运行（x86_64）

```bash
# 一次性准备：emulator + system image + AVD
sdkmanager "emulator" "system-images;android-34;default;x86_64"
echo no | avdmanager create avd -n msime_test -k "system-images;android-34;default;x86_64" -d pixel_5
# 构建、启动模拟器、安装并启用输入法
bash tools/run_emulator.sh
```

APK 默认包含 `arm64-v8a` / `armeabi-v7a` / `x86_64` 三个 ABI；`HomeActivity` 里有一个
测试输入框，点它即可唤出键盘。在模拟器或真机上怎么验证见技能 [verify-on-device](.agents/skills/verify-on-device/SKILL.md)。

### 3. 主机端引擎测试（无需 Android SDK）

```bash
bash tests/run_tests.sh
```

测试按引擎模块分目录放在 `tests/` 下。Kotlin 单元测试、各道检查的做法见 [docs/testing.md](docs/testing.md)。

## 引擎调用关系

```
系统回调 ──► ime（输入控制） ──► engine 包（JNI） ──► C API ──► 引擎会话
                  ▲                                            │
   视图 ◄── 界面状态 ◄────────────── 候选快照（带版本号）◄──────┘
                  ▲
   services（云候选、AI、翻译、语音）── 外部候选（带版本号）
```

引擎会话把一次按键依次交给方案、查询、混入来源和排位模块。JNI 是薄封装，同一套引擎逻辑在主机上直接测试。
手写识别和释义查表经各自的 C 接口调用，不经过会话。

## 与上游的对应

| 本仓库 | 来源 |
|---|---|
| `syllables.cpp` 音节表、切分图、ü 归一 | MSIME-Windows `quanpin/quanpin_utils.cpp` |
| `lookup/fuzzy.cpp` 模糊音规则与权重 | MSIME-Windows `quanpin/fuzzy_pinyin.h` |
| `punctuation/policy.cpp` 中文标点策略 | MSIME-Windows `contracts/punctuation/policy.h` + `core/punctuation_policy.cpp` |
| `schemes/shuangpin.cpp`、`shuangpin/tables.cpp` 9 套方案 | MSIME-Windows `shuangpin/shuangpin_profile.cpp` |
| `schemes/nine_key.cpp`、`lookup/nine_key.cpp`、`resources/grid.cpp` 键盘分组、SpellingTable、波束/先验 | msime `crates/engine/src/nine_key.rs` |
| `lookup/lattice.cpp`、`lookup/completion.cpp` 简拼混拼、整句、长词补全、打分 | msime `crates/engine` + MSIME-Windows `quanpin/` |
| `modes/` 日期时间/V 模式/Emoji/符号 | MSIME-Windows `local_modes/`、msime `local/` |
| `kana.cpp` 罗马音表 | MSIME-Windows `japanese/romaji_converter.cpp` |
| 词库数据（`*.msd`） | 拼音、英文、五笔来自 MSIME-Windows 的词库；其余来自 `msime-seed-dicts` 与 `tools/dictionary/sources.lock.json` 里的上游 |
| `ThemeManager` 键盘主题 / 令牌 | fcitx5-android `data/theme/Theme.kt`、`ThemePreset.kt`、`ThemePrefs.kt` |
| `InputFeedbacks` 按键反馈 | fcitx5-android `data/InputFeedbacks.kt` |
| `KeyPopup` / `KeyboardView` 交互 | fcitx5-android `input/popup/*`、`input/keyboard/KeyView.kt`、`CustomGestureView.kt`、`KeyDefPreset.kt` |
| `CandidateView` / `ExpandedCandidateView` | fcitx5-android `input/candidates/*` |
| `PanelView` 选择器 / `ClipboardPanel` | fcitx5-android `input/picker/*`、`input/clipboard/*` |
| `ClipboardHistory` 置顶 / 容量 / 校验 | 自有上游 `../msime` `crates/client-core/src/clipboard.rs` |

第三方代码和数据的来源与许可见 [NOTICE.md](NOTICE.md) 与 [contracts/assets.toml](contracts/assets.toml)。

## 开源协议与致谢

- 本项目：**GPL-3.0-only**（`LICENSE`）。此前按 LGPL-2.1-or-later 发布的版本仍按当时的许可提供。
- 壳层参考/改编自 **fcitx5-android**（LGPL-2.1-or-later，Copyright 2021-2026 Fcitx5 for Android Contributors），
  参考源码清单见 `NOTICE.md`；其许可证全文见 `LICENSE-fcitx5-android-LGPL-2.1.txt`。改编文件的标识写法见 `NOTICE.md`。
- 核心算法来自自有项目 `../msime`（Rust）与 `../MSIME-Windows`（C++），由本仓库 C++ 引擎实现；引擎中移植自 `../msime` 的部分
  在上游按 MPL-2.0 发布，见 `NOTICE.md`；
  剪贴板历史的置顶 / 排序 / 容量 / 文本校验策略移植自 `../msime`。
- 字体 Noto Sans SC（SIL OFL 1.1）、图标 Material Icons（Apache-2.0）。
- 通过 APK 获取本软件时，可按 GPL-3.0 第 6 节从 https://github.com/metasequoiaime/msime-android 取得对应源码，也可以向分发者索取。
