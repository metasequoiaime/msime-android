# 架构

管辖代码：`contracts/boundaries.toml`

划分的依据是信息：每份会变的状态和每个设计决定只归一个模块，读它、改它、守它的代码都在那个模块里。判断一次改动放得对不对，问「改掉这一个决定要打开几个模块」，答案应该是一个。

## 总览

```
系统回调 → ime（输入控制） → engine 包（JNI） → C API → 引擎会话
                ↑                                      │
   视图 ← 界面状态 ←──────────── 候选快照（带版本号）←─┘
                ↑
   services（云、AI、翻译、语音）── 外部候选（带版本号）
```

`contracts/` 放两种语言或多个工具都要知道的定义：

| 文件 | 定义 |
|---|---|
| `contracts/settings/` | 每个设置项的键名、类型、默认值、范围、作用域、是否机密、对应的 Windows 键。C++ 与 Kotlin 两边的代码由它生成 |
| `contracts/enums.toml` | 跨 JNI 的枚举与各成员的编号。`tools/generate_settings.py` 由它和设置契约生成两种语言的枚举，含引擎方案编号 `EngineScheme`、设置页存的方案编号 `ChineseScheme` 和两者唯一的换算 |
| `contracts/boundaries.toml` | 模块之间允许的依赖方向，`tools/check.py` 据此检查 |
| `contracts/assets.toml` | 每个随包资源的来源、许可、SHA256 |

## 引擎模块

| 模块 | 只有它能改的信息 | 对外给什么 |
|---|---|---|
| `composition` | 按键序列、原始大小写、九键锁定的读音、组内光标、已选部分、是否在列单字、组合版本号（进程内不重复） | 追加、删除、移动光标、消耗前缀、撤销选词；只读视图 `CompositionView` |
| `options`（生成） | 引擎选项的当前值 | 按键名设置；数值越界夹到边界，枚举遇到不认识的值回默认值 |
| `resources` | 已加载的词库、码表、模型 | 不可变快照；换词库是换一份快照。英文短语表挂在英文词库上，随它进查询快照；释义与音标表经 `msime/capi/gloss.h` 只读打开，不经会话 |
| `schemes/` | 每种方案怎样把按键切成读音、按键怎样处置 | 读音列表、读音快照的音节、预编辑文字、按键动作（接受、拒绝、上屏首选后清空、码表里只有一个词时上屏后清空、上屏首选后以此键开始新组合） |
| `modes/` | 每个本地快捷模式的引导字母、可用条件、收哪些键与结果；引导与通用按键在 `modes/local_mode` | 这个键收不收、是否接管这次查询、候选、空格与回车怎么处置、当前有哪些模式可进 |
| `date_formats` | 日期时间关键词、每类写法与顺序、ISO 周 | T 模式与混入候选共用的同一份文字；农历由 Android 侧经查询快照里的回调给 |
| `shuangpin/` | 各双拼方案的键位表与解码 | 方案切读音与本地模式换算拼音共用 |
| `lookup/` | 词格、简拼、补全、纠错、上屏后下一个词的打分 | 带来源和分数的候选 |
| `providers/` | 混入候选的查询条件（英文、字母词、emoji、日期、短语等） | 带来源的候选 |
| `arrangement` | 候选的先后、去重、首页规则、固定位置的落点 | 最终候选列表 |
| `handwriting` | 手写模型的格式与识别；内含上游 Zinnia 源码 | 按笔画给出按得分排列的单字；不经 `session` |
| `learning` | 用户词、调频计数、固定位置、删除记录、快捷短语及其落盘格式；调频方式怎么按词库取、哪些选词计个人次数 | 选词、置顶、删除、导入、导出 |
| `punctuation` | 引号开合、上一个标点、智能标点的时间窗 | 标点文字 |
| `kana` | 罗马字的拼法、假名单位的切分与改写 | 读音音节、按假名拆分和删除后的按键 |
| `output` | 简繁表与地区、全半角、中英文间距 | 显示与上屏用的文字 |
| `neural` | 神经模型的文件格式、推理与上下文缓存、结果什么时候还能用 | 换过顺序的词库词和迟到的整句，经 `arrangement` 送回；见〈神经模型〉 |
| `query` | 没有自己的信息，是一次查询的只读快照：组合视图、选项、资源、当前时间、光标前文 | 快照 |
| `types` | 没有自己的业务状态，只放跨模块传递的纯数据和枚举（候选、输入方案），以及候选来源的特性表 `candidate_source.h`；打分、去重、查表不放这里，有两处例外：方案能力表 `types/scheme_traits.h`，因为同一层的 `output`、`modes` 也要问它，放进 `schemes/` 就引用不到；大写字母开头是否原样写下的判断在 `types/input.h`，因为 `pipeline` 与 `providers` 都要问它，它只用到这一层的输入模式 | 类型定义、`traits_of(scheme)`、`Source` 与每个来源的性质 |
| `pipeline` | 主要是会话用到的调用顺序；还放着几样没归到各自模块的信息：单字母时全拼算不算词、混入来源各自的开关与取法、按方案怎样收尾 | 本地候选、辅助码切分、是否被模式接管、组合中按标点 |
| `session` | 没有自己的规则，只按顺序调用上面的模块、执行按键动作 | 改组合、重查、版本号，以及各模块挂在会话上的状态 |
| `capi/` | 每个模块一个文件，把对外操作接到会话和模块上；例外有两处：回车时组合里留下什么，判断写在 `capi/english.cpp`；组合要结束时剩下的字怎么办，判断写在 `capi/leave.cpp` | C API |

## 加一个对外操作

每层都在模块自己的文件里加，不改别的模块会改的文件：

| 层 | 写在哪里 |
|---|---|
| C API | `engine/include/msime/capi/<模块>.h` 声明，`engine/src/capi/<模块>.cpp` 实现。用 `session->session` 的 `composition()`、`edit()`、`requery()`、`republish()`、`state<T>()`；`state<T>()` 里放这个模块随会话保存的东西 |
| JNI | `app/src/main/cpp/jni/<模块>.cpp`，包含 `jni/support.h`；该头文件自动进编译 |
| Kotlin | `app/src/main/java/app/msime/android/engine/<模块>Native.kt`：一个同名 `private object`，只放 `@JvmStatic external fun`；对外写成同一文件里 `MsimeEngine` 的扩展函数，经 `withHandle` 取句柄并持有引擎的锁 |
| 名单 | `app/src/test/resources/golden/jni/<类的全名>.txt`。缺这个文件或符号对不上，单元测试或出包会报 |

候选来源的性质只写在 `types/candidate_source.h` 的 `MSIME_SOURCES` 里：一行一个来源、一列一件事。枚举、名字常量和特性表都从这张清单展开，所以加来源只能加一行，少一列、两个来源同名、在清单外给枚举添项都编译不过。引擎里不写来源名字符串，不在表外列一组来源。云、AI 和应用自己造的 `sense`、`panel` 各占一行，其余外部来源共用空名那一行；`producer` 一列区分引擎产出的来源和可以从外部提交的来源。

混进普通候选的来源在同一张表的 `blend` 一列登记，`MSIME_BLENDS` 列出全部种类，每种恰好对一个来源。全键（`pipeline/local_candidates.cpp`）和九宫格（`pipeline/grid_candidates.cpp`）各用一个不带 `default` 的 `switch` 决定怎么取，某一路不混的种类也要写出来；排位仍是两套规则，全键的逐种写在 `arrangement/mixed.cpp`。加一种时这三处编译不过；`arrange` 收下了却没给位置，`tests/arrangement/blend_placement_test.cpp` 按种类逐个报红。

应用侧要问的性质（记进最近使用、截短显示、长按不给查词与翻译、不自动翻译、进 AI 重排池、应用自造）由 `tools/generate_sources.py` 从同一张表生成 `data/CandidateSources.kt` 与 `engine/ShortenedSources.kt`，应用用 `source.usedAs(...)` 问，不按来源名判断。`tools/checks/source_lists.py` 拦表外的名单，也拦生成文件与表对不上。

候选记两样：出自哪个来源（`origin`），和后来经过什么处理（学过的词改按用户词对待、九键筛选过）；性质按处理后的结果取。排位先后不在表里。

快捷模式有哪些，引擎只看两处：`types/mode_guide.h` 的 `Guide`（引导字母，`Mode::guide()` 只能返回它）和 `modes/mode_order.def`（分派次序）。应用侧对每个模式要知道的标题、日语模式下的标题、示例、用哪套键盘、下滑是否输入算式字符、上屏词是否记进最近使用，只写在 `ime/QuickMode.kt`，一项必须写全。`tools/checks/mode_list.py` 拦四种漏登记：`Guide` 与 `QuickMode` 的字母对不上、两个模式同一个字母、有模式类没进 `mode_order.def`。

## 原生指针与引擎选项

原生指针（会话、各种模型）只存在 `engine.NativeHandle` 里：`use` 持锁交出指针，`release` 销毁一次并清零，之后的 `use` 拿到 0，C API 对 0 回空结果。锁的保证分三层。

编译不过：`MsimeEngine` 没有别的句柄属性，拿指针只能经 `withHandle`；`private object` 里的 `external` 别的文件调不到。

`tools/check.py` 拦下：不在持锁取到的句柄上调 `external`；把句柄存起来、返回或交给别的函数；在持锁块的另一层 lambda 里用句柄（开线程、提交任务、`post`、协程、`lazy`、返回 lambda，连立即执行的 `let`、`repeat` 也一并拦，检查分不出哪些会延后）；`external` 放在别的文件调得到的地方、句柄不在第一个参数、`external` 所在对象被起别名。

拦不住：检查按文本认写法，反射、经 `javaClass` 之类间接取到对象、在持锁块之外另造一个同名的函数接住句柄这类刻意绕开的代码它看不出；不带句柄的 `external` 有没有上锁、一个公开方法是否从头到尾只上一次锁（分两次 `withHandle` 中间可能插进后台线程的写入），没有检查。

两个例外是神经重排任务的 `nativeJobCancel` 和 `nativeJobFree`：取消要在后台还在跑这个任务时生效，加锁会让打字线程等模型。

引擎选项只由 `ime/EngineConfigurator.kt` 写：保存的设置整套下发、学习开关、工具栏开关、按键时的智能标点与成对标点、输入模式与外接键盘临时换方案。别处要改选项时调用这个文件里的函数，每个函数只许一个调用文件。哪些函数算写选项，从 `contracts/engine_access.toml` 推出：带句柄的 `external` 都要登记改不改选项，engine 包里直接或间接调到改选项那一组的函数就是写口，叫什么名字都一样。`engine/TraditionalText.kt` 例外，它开一个自己的引擎只做繁简转换，不碰键盘那一个。

一次按键的处理顺序：

1. 当前方案和模式给出这个键的动作；接受时 `composition` 追加，版本号换新。要上屏的文字随结果交回。
2. `session` 组一份查询快照：组合视图、选项、资源、当前时间、光标前文。快照之后不再变。
3. `modes` 按固定顺序问每个模式是否接管；接管的给出候选，跳到第 5 步。
4. 当前方案切出读音，`lookup` 与 `providers` 各自给候选，互不知道对方。
5. `arrangement` 统一去重、排位。
6. `output` 转成要显示的文字，连同版本号交出去。

外部候选只有一个入口：带版本号送进来，版本号和当前组合一致才参与第 5 步，不一致就丢弃。每个来源一个位子，后交的替换先交的，可以撤回；位置只有首选之后与首页末位两种，排位和去重用简体底词，最后一步转换。同一批候选无论以什么顺序到达，排出来的结果相同。用户已经在选词时，高亮的候选不因外部候选到达而换成别的词。

依赖方向：

```
session
  → pipeline
  → modes、schemes、lookup、providers、arrangement、output、punctuation、handwriting
    → query
      → composition、options、resources、learning 的只读视图
        → date_formats、shuangpin
        → types
          → 基础工具（utf8、syllables、numerals、kana）
```

同一层互不引用。写 `learning` 只能由 `session` 发起。

## 神经模型

键盘档神经模型在每一层各占一个自己的目录：引擎 `engine/src/neural`（公开头文件 `engine/include/msime/neural`）、JNI `app/src/main/cpp/jni/neural_jni.cpp`、应用 `neural` 包（原生声明在 `engine/neural` 子包）、测试 `tests/neural` 与应用测试的 `neural` 包、设置契约 `contracts/settings/neural.toml`。只有它能改的信息：模型文件格式、推理与上下文缓存、什么时候算和结果还能不能用。

它只引用别人，别人不引用它：引擎层次表里它在最上层，应用包依赖表里没有别的包列它。引擎侧经 `arrangement` 的两个通用入口送回结果（换一组词库词的顺序、放一条迟到的整句），都带组合版本号。应用端唯一的装配点是 `app/src/main/resources/META-INF/services/` 下的三个登记文件，宿主经 `ServiceLoader` 找到它的 `KeyboardExtension`、`ResourceProvider` 与 `SettingAsset`。没装模型时不排任务、不读前文、不调引擎。

要整件拿掉：

1. 删 `engine/src/neural/`、`engine/include/msime/neural/`、`app/src/main/cpp/jni/neural_jni.cpp`、`app/src/main/java/app/msime/android/neural/`、`app/src/main/java/app/msime/android/engine/neural/`、`app/src/test/kotlin/app/msime/android/neural/`、`tests/neural/`、`app/src/test/resources/golden/jni/app.msime.android.engine.neural.NeuralNative.txt`、`app/src/main/resources/META-INF/services/` 下的三个文件、`contracts/settings/neural.toml`。
2. `contracts/boundaries.toml` 删 `["neural"],` 与 `neural = [...]` 两行。
3. `app/src/main/java/app/msime/android/settings/ui/StoredSettings.kt` 删 `followed` 里 `AssociationSentenceNeuralKeyboard` 那一项，`settings/SettingNeeds.kt` 删两个神经开关的条件与 `NEURAL_MODEL_ASSET`。
4. `app/src/test/resources/golden/published-settings.txt` 删两个设置键的行。
5. 运行 `python3 tools/generate_settings.py`。

## Android 包

包名前缀 `app.msime.android`。

| 包 | 只有它能改的信息 | 说明 |
|---|---|---|
| `ime` | 中英日模式、当前面板、临时大写、翻译框的原文与译文 | `InputController` 是状态机；`EditorGateway` 是唯一写编辑框的地方，翻译框开着时由 `TranslateBox` 让它改写到框里；接线见〈输入服务〉 |
| `engine` | 原生会话句柄和模型指针 | 唯一的 JNI 入口，只做转换；见〈原生指针与引擎选项〉 |
| `settings` | 设置项的存储值；每项设置要满足什么才起作用（`SettingNeeds`） | 键名和默认值由契约生成，读设置传整个键（`read(SettingKeys.名字)`、`choose(SettingKeys.名字)`），键名与默认值分开手传过不了检查（写回或单取默认值不拦；默认值先存进别的变量或常量、用 import 别名省掉 `SettingKeys.`、经自写函数转手，这几种检查认不出，靠审查）；不引用页面，也不碰 `credentials`、`services`、`theme` |
| `settings.ui` | 设置页的页面构件与表单状态 | 含设置页的 Activity；要读写密钥、发起连接测试时只从这里调 |
| `data` | 剪贴板历史、统计、文件导入导出、备份、按应用记忆的状态（`AppModeRepository`） | 每类数据一个仓库类 |
| `privacy` | 当前输入框能不能留下记录 | `PrivacyGate` 判断，`RecordPermit` 是它发出的许可；不引用任何包 |
| `credentials` | 密钥 | Keystore 加密；明文只经 `TransportSecrets` 交给 `net`，且请求来源与绑定的一致。设置页和 `services` 经 `CredentialEditor` 看状态、保存、删除，读不回明文 |
| `net` | 代理、超时、重试、日志脱敏 | 唯一发网络请求的地方 |
| `packs` | 本机装了哪些插件包、启用与次序；插件包的压缩包安全规则和清单格式 | 各功能按类向它取启用的包，不读它的目录 |
| `community` | 社区接口的地址、参数、返回形状与错误码；本机匿名账号与会话；列表的翻页、搜索、分类与去重状态 | 接口只交出本应用自己的数据类型，见 [community.md](features/community.md) |
| `resources` | 每项按需下载的资源装没装、版本、文件位置；资源清单 | 使用方只拿就绪目录或「没装」。下载经 `net`；换上或删除后回调使用方 |
| `services/` | 每个外部服务的协议 | 云候选、AI、翻译、语音、同步、更新，各自一个子包，互不引用 |
| `online` | 只有联网服务账号页的界面状态 | 设置页进入的专用页：填服务商、密钥，测试连接 |
| `handwriting` | 笔迹与识别器状态 | 识别器是接口，可以替换 |
| `neural` | 神经推理的装配与排期 | 经 `ServiceLoader` 接入宿主；别的包不引用它 |
| `keyboard`、`candidates`、`panels`、`home` | 只有自身的手势与滚动状态 | 视图：收状态、发动作 |
| `skin` | 触屏皮肤设计的格式、本机有哪些皮肤、浅色与深色各用哪套、设计怎么画（`skin.paint`）、内置键盘主题各自的明暗与配色 | 设计是不可变数据；别的模块只经它的接口读写皮肤和选择；画法不认识键盘与面板；只引用 `settings` |
| `theme` | 当前配色 | 视图从这里取色 |
| `upgrade` | 旧版应用留在设备上的数据是什么格式、接过来了多少 | 唯一认识旧格式的地方；读出来交给各模块已有的导入接口 |
| 根包 | 没有自己的信息 | 只放名字已被系统或用户桌面记住、不能改名的组件，逐个文件登记在 `contracts/boundaries.toml`；别的包不引用它 |

依赖方向：

```
ime
  → keyboard、candidates、panels、services、handwriting、data、upgrade
    → resources
      → engine、settings、credentials、net、theme

settings.ui
  → settings、credentials（只用 CredentialEditor）、services（只用测试连接和润色地址的判断）、theme
```

视图不引用 `ime`、`engine`、`services`；`services` 不引用视图。设置页不引用 `net`：「测试连接」调 `services` 提供的函数，拿回通过或失败类别。`home` 里的备份页和同步页可以引用 `services`：它们要调用同步服务。

设置页（`settings.ui`，含它的 Activity）可以引用 `settings`、`theme`、`credentials`、`services`；`settings` 不引用它。

## 能不能留记录

密码框与带 `IME_FLAG_NO_PERSONALIZED_LEARNING` 的输入框里，用户的动作不落盘。这个判断只在 `privacy.PrivacyGate` 做一次，结果是一张许可：`permit()` 在敏感输入框里返回空。

- 写用户输入的方法要收一个非空的 `RecordPermit`：剪贴板历史、最近使用、按应用语言、统计计数、词库的置顶、删除、固定与加词。`RecordPermit` 是 `sealed interface`，别的包实现不了，漏传编译不过。
- 许可不是一张过期不了的票：`current` 每次按发它的那个 `PrivacyGate` 现在看着的输入框回答。写方动手前查 `current`，所以谁把许可存起来，到了密码框它也写不进去。
- 诊断事件加一项必须回答 `followsInput`，没有默认值；回答为真的事件，`DiagnosticLog.record` 拿不到当前有效的许可就丢掉。
- 引擎自动学习有一个总开关，只经 `ime` 的 `MsimeEngine.allowLearning(permit, wanted)` 设置。`EngineConfigurator.apply` 必须收许可，下发存储的设置时跳过学习开关。
- 引擎里面同样要许可：`learning` 里由选词、回车引起的写方法收 `const LearningPermit &`（`types/learning_permit.h`），只有 `LearningPermit::when(options.learning_enabled)` 造得出来，漏传编译不过。使用者点名要做的动作（置顶、删除、固定、加词、导入、恢复）不看学习开关，在 `contracts/privacy.toml` 里按函数登记。
- 许可现拿现用。两处收下时已经查过、数据晚一步才用的（统计攒着的计数落盘、按应用语言记下的当前输入框）登记在 `contracts/privacy.toml` 的 `holders` 与 `deferred`。自己跟踪输入框的地方（输入服务、语音）登记在 `gates`，别处另建 `PrivacyGate` 会得到一个没见过输入框、一律放行的实例。
- `tools/check.py` 找 `engine/src` 里提交用户数据的函数和 `app/src/main` 里写盘的方法：直接写文件、偏好、数据库或调名字像写入的 JNI，或经同一文件里的私有方法写。这样的非私有方法要么收许可，要么在 `contracts/privacy.toml` 的 `exempt` 里登记并写明为什么写的不是用户打的东西；归属表 `never_receives_typed_input` 列出的包收不到当前输入框里新打的内容，可以用 `exempt_package` 整包登记一次，同样写理由；整包登记的包不许引用诊断日志与 `android.util.Log`。收了 `RecordPermit` 的函数要么查 `current`、要么把它往下传。
- 这道检查按文字认代码，下面几种它看不见，靠审查：已登记的函数体里新增写入；调别的文件里的写方（`privacy.toml` 的 `spreading` 列了名字的除外）；引擎里换个变量名提交、写在头文件或类体里的提交；`LearningPermit::when` 的实参只查是否提到 `learning_enabled`。

联网不归这里：`net` 的 `NetworkGate` 在发请求前问。

## 线程

- 主线程：系统回调、引擎调用、界面。
- 后台线程：加载词库、文件、网络、慢速模型。后台只读不可变快照，结果带版本号回主线程。
- 随包释义、音标和短语释义在单独一个线程上查，主线程只读查到的缓存；没查到之前不标注，也不发在线请求。表文件按内存映射读。服务销毁后仍在路上的结果和资源通知一律丢弃。
- 装载或卸载会改变引擎候选的数据（短语词库、日语词典、语言模型）之后，经 `MsimeEngine.listChanged` 让服务重画候选条；新增这类装载走同一处。设置改动、词库与辅助码的装载在应用设置时同步完成，由调用方随后重画。
- 服务销毁时取消全部后台工作。用户数据在选词当时已经落日志，不依赖正常退出。

## 离开组合

组合要结束时，Android 端只向引擎报告发生了什么（`contracts/enums.toml` 的 `Departure`，`engine/LeaveNative.kt`），剩下的字怎么办只在 `engine/src/capi/leave.cpp` 决定。应用拿回要上屏的文字，另有两个回答：编辑框里显示的组合文字要不要撤掉，回车要不要继续交给应用。失焦时编辑框里已显示的文字留不留由设置决定，在 `ime` 处理。

| 事件 | 什么时候 | 引擎的处置 |
|---|---|---|
| `InputSwitched` | 切换语言、换输入方案或键盘布局 | 快捷模式丢弃，框里也删掉；其余同 `FieldLeft`。框里没有预编辑时，上屏键入的字母 |
| `Confirmed` | 软键盘回车 | 中文拼音组字上屏已选的字和剩下的字母（九键类上屏读音字母），回车不交给应用；注音、日文、快捷模式只确认，回车不交给应用；其余按当前方案确认后交给应用 |
| `HardwareConfirmed` | 外接键盘回车 | 中文且没有模式接管时上屏原文，否则同软键盘的确认 |
| `FullPinyinRequested` | 外接键盘 Shift+回车（双拼） | 上屏整串全拼；读不出音节时同 `HardwareConfirmed` |
| `TextInserted` | 要插入别的文字（符号、面板、剪贴板、直接标点） | 按高亮结束组合 |
| `SoftKeyboardTookOver` | 外接键盘临时换全键盘后碰了软键盘 | 上屏原文 |
| `Cancelled` | Esc、快捷模式里按返回键 | 丢弃拼音，已选的字上屏 |
| `NewInput` | 进入输入框 | 丢弃拼音；重启输入连接后框里没有已选的字时写回。同一连接上重新开始输入时，先按 `InputSwitched` 处理 |
| `FieldLeft` | 收起键盘、光标移走 | 全拼、双拼、五笔和英文组合给出键入的字母，九键、14 键、18 键给出读音，拼音类另给去掉分隔符的全拼，框里显示全拼时用它；注音、日文和快捷模式丢弃引擎里的组合，框里显示的留着 |
| `Replaced` | 翻译结果替换组合 | 丢弃拼音，已选的字排在译文前 |

组合里有选出的前几段词时（[逐段选词](features/android-shell.md#逐段选词)），每种离开方式都把它们交回，引擎同时记学习。整段清空不算离开组合：左滑删除连已选的字一起丢掉，走 `discardComposition`，不记学习。

加一种离开方式：在契约里加一项；`leave.cpp` 的 `switch` 不写默认分支，漏了编译不过；上面的表缺了哪一项，`DepartureTableTest` 红。各入口在各方案下的实际结果由 `LeavingContrastTest` 固定。

## 输入服务

`core/MsimeInputService` 只做两件事：接系统回调，按次序创建各模块并登记。回调之间的先后由 `ServiceWiringContrastTest` 固定。

| 改什么 | 只改哪里 |
|---|---|
| 按键、长按、点选候选、外接键盘按键交给谁 | `ime/KeyDispatch` |
| 视图怎么搭、候选条与预编辑怎么刷新、面板与展开候选怎么开合 | `ime/KeyboardScreen` |
| 引擎装哪些词库与短语文件、次序 | `ime/EngineStartup` |
| 设置项下发到引擎和视图的次序 | `ime/SettingsApplication` |
| 工具栏与编辑面板、单手、滑动符号、工具动作、菜单条目 | `ime/ChromeToolbar`、`ChromeOneHanded`、`ChromeSwipeSymbols`、`ChromeTools`、`ChromeMenu`；套用次序和“工具栏重建了”的通知只在 `ime/KeyboardChrome` |

新的 `KeyboardFeature` 在服务里 `features.add`，新的 `KeyboardPanel` 用 `panels.register`，新的 `KeyboardExtension` 写进 `META-INF/services`。三样漏了，`RegisteredFeaturesTest` 红。服务里出现按键动作、读设置或词库文件，`tools/check.py` 不过。

## 往哪里长

加东西时先在这张表找位置。表里没有的，先改这份文档和 `contracts/boundaries.toml`，再写代码：没有登记的模块目录过不了检查。

| 要加什么 | 长在哪 | 通常还要动 | 不该动 |
|---|---|---|---|
| 一种输入方案 | `engine/src/schemes/` 一个文件，`schemes/scheme.h` 里声明它的 `make_` 函数 | 两个设置契约里的方案取值；设置页不提供它时在 `contracts/enums.toml` 的 `schemes.keyboard_only` 写上，名字不止一个单词时在 `cpp_names` 写 C++ 名；`schemes/registry.cpp` 的 `make_scheme`；`types/scheme_traits.h` 的一行；引擎与应用两份能力对照测试的期望。漏写这些，生成器报错、引擎编译不过或对照测试红。漏写下面两处不报错，表现为打不出字：自带词库要在 `capi/handle.h` 装上，并让 Android 端按能力加载；自带键盘布局要接进 `keyboard/`。Android 端按能力问引擎（`engine/SchemeNative.kt`），只在选定方案时写方案名 | `session`、别的方案；`schemes/` 之外按能力问 `traits_of`，不点名方案 |
| 一个本地快捷模式 | `engine/src/modes/` 一个文件 | 模式顺序表、`types/mode_guide.h` 的引导字母、应用 `ime/QuickMode.kt` 的一项、设置契约 | `session`、`lookup`、应用里别处 |
| 一种混入候选 | `engine/src/providers/` 一个文件；`MSIME_BLENDS` 与来源表各加一项 | 两处取候选的 `switch`、`arrangement/mixed.cpp` 的排位规则、设置契约 | 别的来源 |
| 一条排位规则 | `engine/src/arrangement/` | 无 | 来源与打分 |
| 一种候选来源 | `engine/include/msime/types/candidate_source.h` 的 `MSIME_SOURCES` 加一行 | 取候选的地方；跑 `tools/generate_sources.py`；对照测试写这一行的期望值 | 别的模块 |
| 一种用户数据 | `engine/src/learning/` 或 `data` 的一个仓库类 | 落盘格式的版本与迁移；写用户输入的方法收 `RecordPermit` | 别处直接写文件 |
| 一个设置项 | `contracts/settings/` | 用它的模块、设置页一行 | 手写键名或默认值 |
| 一个联网服务商 | 对应 `services/` 子包里一个适配类 | 服务商登记表、设置契约 | `net`、别的服务商 |
| 一种插件包 | `packs/PackKind.kt` 加一项，内容的读法在 `packs/` 一个文件 | 包格式与校验见 [plugin-packs.md](features/plugin-packs.md)；使用这种内容的模块 | 别的包种类 |
| 一类旧版数据 | `upgrade/` 一个 `Legacy*.kt` | `upgrade/NoteKind.kt` 写带不过来时的提示；规格 [upgrade.md](features/upgrade.md) | 别的类别的读法、引擎 |
| 一项备份内容 | `data/backup/` | 归档路径与清单；规格 [backup-and-sync.md](features/backup-and-sync.md)；老版本备份仍能导入 | 产生这份数据的模块的内部 |
| 一个面板 | `panels` 一个类，实现 `KeyboardPanel` | 服务里 `panels.register` 一行（漏了 `RegisteredFeaturesTest` 红）；进菜单面板分页的加 `PanelTab` 一项；`ime` 的面板状态 | 别的面板、引擎 |

长歪了的信号，出现一个就先停下来看结构：

- 加一个功能要改三个以上模块的内部。
- `Session` 又多了一个分支，或 `MsimeInputService` 里出现了系统回调与登记之外的东西。
- 同一个常量、格式或顺序在第二个地方写了一遍。
- 为了让新功能不影响旧功能，加了一个布尔参数。

不预先设计还用不到的扩展点。上表的每个位置在第一个真实功能需要它时才建目录，形状由那个功能推出来；第二个同类功能出现时再决定要不要抽象。

## 从现状到目标

现有代码按这份归属逐步迁移。没迁完的例外登记在 `contracts/boundaries.toml` 的 `legacy` 表，检查只允许这张表变短。
