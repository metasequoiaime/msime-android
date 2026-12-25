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
| `contracts/boundaries.toml` | 模块之间允许的依赖方向，`tools/check.py` 据此检查 |
| `contracts/assets.toml` | 每个随包资源的来源、许可、SHA256 |

## 引擎模块

| 模块 | 只有它能改的信息 | 对外给什么 |
|---|---|---|
| `composition` | 按键序列、原始大小写、九键锁定的读音、组合版本号（进程内不重复） | 追加、删除、消耗前缀；只读视图 `CompositionView` |
| `options`（生成） | 引擎选项的当前值 | 按键名设置；数值越界夹到边界，枚举遇到不认识的值回默认值 |
| `resources` | 已加载的词库、码表、模型 | 不可变快照；换词库是换一份快照 |
| `schemes/` | 每种方案怎样把按键切成读音、按键怎样处置、自己有哪些能力 | 读音列表、读音快照的音节、预编辑文字、按键动作（接受、拒绝、上屏首选后清空、码表里只有一个词时上屏后清空、上屏首选后以此键开始新组合） |
| `modes/` | 每个本地快捷模式的引导条件与结果 | 是否接管这次查询，以及候选 |
| `lookup/` | 词格、简拼、补全、纠错的打分 | 带来源和分数的候选 |
| `providers/` | 混入候选的查询条件（英文、字母词、emoji、日期、短语等） | 带来源的候选 |
| `arrangement` | 候选的先后、去重、首页规则、固定位置的落点 | 最终候选列表 |
| `learning` | 用户词、调频计数、固定位置、删除记录、快捷短语及其落盘格式 | 选词、置顶、删除、导入、导出 |
| `punctuation` | 引号开合、上一个标点、智能标点的时间窗 | 标点文字 |
| `output` | 简繁表与地区、全半角、中英文间距 | 显示与上屏用的文字 |
| `query` | 没有自己的信息，是一次查询的只读快照：组合视图、选项、资源、当前时间、光标前文 | 快照 |
| `types` | 没有自己的信息，只放跨模块传递的纯数据和枚举，例如候选、输入方案；打分、去重、查表不放这里 | 类型定义 |
| `pipeline` | 没有自己的信息，是会话用到的调用顺序 | 本地候选、辅助码切分、是否被模式接管、组合中按标点 |
| `session` | 没有自己的规则，只按顺序调用上面的模块、执行按键动作 | 改组合、重查、版本号，以及各模块挂在会话上的状态 |
| `capi/` | 没有自己的信息，每个模块一个文件，把对外操作接到会话和模块上 | C API |

## 加一个对外操作

每层都在模块自己的文件里加，不改别的模块会改的文件：

| 层 | 写在哪里 |
|---|---|
| C API | `engine/include/msime/capi/<模块>.h` 声明，`engine/src/capi/<模块>.cpp` 实现。用 `session->session` 的 `composition()`、`edit()`、`requery()`、`republish()`、`state<T>()`；`state<T>()` 里放这个模块随会话保存的东西 |
| JNI | `app/src/main/cpp/jni/<模块>.cpp`，包含 `jni/support.h`；该头文件自动进编译 |
| Kotlin | `app/src/main/java/app/msime/android/engine/<模块>Native.kt`：一个同名 `object`，只放 `@JvmStatic external fun`；对外写成 `MsimeEngine` 的扩展函数，经 `withHandle` 取句柄并持有引擎的锁 |
| 名单 | `app/src/test/resources/golden/jni/<类的全名>.txt`。缺这个文件或符号对不上，单元测试或出包会报 |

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
  → modes、schemes、lookup、providers、arrangement、output、punctuation
    → query
      → composition、options、resources、learning 的只读视图
        → types
          → 基础工具（utf8、syllables）
```

同一层互不引用。写 `learning` 只能由 `session` 发起。

## Android 包

包名前缀 `app.msime.android`。

| 包 | 只有它能改的信息 | 说明 |
|---|---|---|
| `ime` | 中英日模式、当前面板、临时大写、按应用记忆的状态 | `MsimeInputService` 转交系统回调；`InputController` 是状态机；`EditorGateway` 是唯一写编辑框的地方 |
| `engine` | 原生会话句柄 | 唯一的 JNI 入口，只做转换 |
| `settings` | 设置项的存储值 | 键名和默认值由契约生成；不引用页面，也不碰 `credentials`、`services`、`theme` |
| `settings.ui` | 设置页的页面构件与表单状态 | 含设置页的 Activity；要读写密钥、发起连接测试时只从这里调 |
| `data` | 剪贴板历史、统计、文件导入导出、备份 | 每类数据一个仓库类 |
| `credentials` | 密钥 | Keystore 加密；明文只经 `TransportSecrets` 交给 `net`，且请求来源与绑定的一致，不引用 `settings`。设置页和 `services` 经 `CredentialEditor` 看状态、保存、删除，读不回明文 |
| `net` | 代理、超时、重试、日志脱敏 | 唯一发网络请求的地方 |
| `services/` | 每个外部服务的协议 | 云候选、AI、翻译、语音、同步、更新，各自一个子包，互不引用 |
| `handwriting` | 笔迹与识别器状态 | 识别器是接口，可以替换 |
| `keyboard`、`candidates`、`panels`、`home` | 只有自身的手势与滚动状态 | 视图：收状态、发动作 |
| `theme` | 当前配色 | 视图从这里取色 |

依赖方向：

```
ime
  → keyboard、candidates、panels、services、handwriting、data
    → engine、settings、credentials、net、theme

settings.ui
  → settings、theme、credentials（只用 CredentialEditor）、services（只用测试连接）
```

视图不引用 `ime`、`engine`、`services`；`services` 不引用视图。设置页不引用 `net`：「测试连接」调 `services` 提供的函数，拿回通过或失败类别。

`settings.ui` 含设置页的 Activity；`settings` 不引用 `settings.ui`。

## 线程

- 主线程：系统回调、引擎调用、界面。
- 后台线程：加载词库、文件、网络、慢速模型。后台只读不可变快照，结果带版本号回主线程。
- 服务销毁时取消全部后台工作。用户数据在选词当时已经落日志，不依赖正常退出。

## 往哪里长

加东西时先在这张表找位置。表里没有的，先改这份文档和 `contracts/boundaries.toml`，再写代码：没有登记的模块目录过不了检查。

| 要加什么 | 长在哪 | 通常还要动 | 不该动 |
|---|---|---|---|
| 一种输入方案 | `engine/src/schemes/` 一个文件 | 方案登记表 | `session`、别的方案 |
| 一个本地快捷模式 | `engine/src/modes/` 一个文件 | 模式顺序表、设置契约 | `session`、`lookup` |
| 一种混入候选 | `engine/src/providers/` 一个文件 | `arrangement` 的排位规则、设置契约 | 别的来源 |
| 一条排位规则 | `engine/src/arrangement/` | 无 | 来源与打分 |
| 一种用户数据 | `engine/src/learning/` 或 `data` 的一个仓库类 | 落盘格式的版本与迁移 | 别处直接写文件 |
| 一个设置项 | `contracts/settings/` | 用它的模块、设置页一行 | 手写键名或默认值 |
| 一个联网服务商 | 对应 `services/` 子包里一个适配类 | 服务商登记表、设置契约 | `net`、别的服务商 |
| 一个面板 | `panels` 一个类 | `ime` 的面板状态 | 别的面板、引擎 |

长歪了的信号，出现一个就先停下来看结构：

- 加一个功能要改三个以上模块的内部。
- `Session` 或 `MsimeInputService` 又多了一个分支。
- 同一个常量、格式或顺序在第二个地方写了一遍。
- 为了让新功能不影响旧功能，加了一个布尔参数。

不预先设计还用不到的扩展点。上表的每个位置在第一个真实功能需要它时才建目录，形状由那个功能推出来；第二个同类功能出现时再决定要不要抽象。

## 从现状到目标

现有代码按这份归属逐步迁移。没迁完的例外登记在 `contracts/boundaries.toml` 的 `legacy` 表，检查只允许这张表变短。
