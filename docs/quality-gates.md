# 质量闸门

管辖代码：`tools/checks/`、`tools/gate.py`、`tools/check.py`、`tools/check_pr.py`、`tools/org_context/`、`.github/workflows/ci.yml`、`.github/context.toml`

<!-- 不在本仓：app/src/test/java -->

规则尽量做成会失败的检查，文字只留给机器判断不了的部分。闸门误报时先修闸门，不在文档里教人绕过。同一道闸门在本地和 CI 里跑的是同一个脚本。

## 三个时机

| 时机 | 跑什么 | 拦不拦 |
|---|---|---|
| 代理改完文件 | `tools/check.py --hook`，只看改过的文件 | 把问题告诉代理，不拦 |
| 提交前、推送前 | `tools/gate.sh --quick`、`tools/gate.sh` | 装了 git hook 就拦 |
| PR | CI 跑全部闸门 | 拦，以它为准 |

CI 只在 `main`、`develop` 的推送和 PR 上触发。PR 上另取基线版本的 `tools/`，对 PR 的树再查一遍，同一个 PR 删掉一项检查也躲不过这一遍。`tools/gate.sh` 在本地跑同一条命令，基线取本地找到的那一个。

CI 里拿哪个提交当基线只在 `tools/comparison_base.py` 决定，经 `.github/actions/comparison-base` 调用，`checks`、`scope`、`gate` 与冒烟的升级起点都用它。PR 上检出的是「目标分支并上本 PR」的合并提交时，基线取它的第一父提交，也就是这次检出里的目标分支；事件里记的 `pull_request.base.sha` 可能落后于它，拿旧的比会把别人已经合并的改动算到本 PR 头上。检出的不是这样的合并提交时才用事件里的值。推送上用推送前的提交，取不到时用 `origin/main`。

## CI 的缓存

缓存只有两样，都只由 `.github/workflows/ci-cache.yml` 在 `main` 上写，别的作业只读，所以 PR 之间用的是同一份，不会各存各的。

- 依赖缓存（`.github/actions/gradle-cache`）：Gradle 下载的件、转换结果和发行版。键由 `contracts/dependencies.toml`、Gradle 版本、这个动作和写缓存的工作流算出，依赖没变就不重存。`ci-cache` 在键缺失时把打包、设备测试包、lint、单测与 Robolectric 运行库解析一遍再存。
- 模拟器系统镜像（`.github/actions/emulator-image`）：一份。

`setup-gradle` 自带的缓存一律关掉，它按提交号每次另存。每个用 Gradle 的作业最后打印在缓存之外又下载了哪些依赖；依赖没变时应当是 0 个，不是 0 就说明 `ci-cache` 解析得不全。GitHub 的缓存总量上限是 10 GB，七天没人用的条目会被清掉。

## 内测版的签名

`.github/workflows/beta-package.yml` 只能在 Actions 页手动触发，编出签好名的安装包和校验值，放在这次运行的附件里，不发布。
钥匙和密码存在仓库的 `release` 环境，只有 `main` 上的运行读得到。工作流核对证书指纹，对不上就失败。
所有工作流都只读，所以下载附件、在设备上试过、建 Release 由维护者手动做。

发版前先升 `versionName`。应用里的「检查更新」只认正式 Release，所以标签用 `v主.次.修订`、不带 `-` 后缀，也不勾预发布。

## PR 上按改动范围跳过

只有目标分支是 `main`、`develop` 的 PR 会跳过检查，因为跳过的前提是基线全跑过；推送和叠在其他分支上的 PR 一律全跑。判定在 `tools/ci_scope.py`，PR 上用基线版本的那一份，基线没有时全跑。`gate` 用同一份脚本自己再算一次，和 `scope` 任务交来的不一致就失败。

| PR 里改到的全部路径 | 跳过 |
|---|---|
| 只有 `docs/` 下的 `.md`、`README.md`、各级 `AGENTS.md` | `engine`、`sanitize`、`android`、`unit` |
| 另外只有应用代码：`app/src/main/java`、`kotlin`、`res`、`AndroidManifest.xml`、`app/src/debug`、`app/src/test/java`、`kotlin` | `engine`、`sanitize` |
| 其他任何路径 | 不跳过 |

应用目录里这几处仍然全跑：`res/font`、`res/raw`（随包资源）、`app/src/test/kotlin/app/msime/android/testing`（测试夹具）、`SettingKeys.kt` 与 `SettingCatalog.kt`（引擎测试会读）。`tools/tests/test_ci_scope.py` 扫描 `tests/`（`tests/e2e/` 除外）里提到的 `app/` 路径，认得写全的路径与目录、相对词库目录的 `/../` 写法、Python 的 `"app" / "src"` 写法；其中有会被跳过的就失败。用变量拼出来的路径它认不出，给引擎测试加读文件时要自己核对这张表。

`checks` 任务从不跳过。应用单元测试整套跑，不按改动挑。`gate` 只接受判定为可跳过的任务以 `skipped` 结束；判定任务没成功、该跑的任务被跳过或取消，都算没过。`gate` 用的是基线的任务名单，所以改名或删除 `engine`、`sanitize`、`checks`、`android`、`unit` 要分两个 PR：先改脚本，再改工作流。

## 单元测试用的系统包

Robolectric 要的 `android-all-instrumented` 由 Gradle 按依赖解析，复制到应用模块构建目录下的 `robolectric-runtimes`，测试进程以离线方式从那里读，跑测试时不下载。每个 SDK 版本在 `app/build.gradle.kts` 里是一个配置，并在 `contracts/dependencies.toml` 登记。用例写了构建没提供的版本时，`RobolectricRuntimeTest` 失败并说明怎么加。

## 单元测试分两个作业

CI 用两个并行的 `unit` 作业跑应用单元测试，各跑约一半测试类、各一个测试进程；`android` 作业只编包和跑 lint。分组在 `tools/test_shard.py`：按类的全名取 CRC32 分组，每个作业排除另一组的类。名单里认不出的类不会被任何作业排除，两个作业都跑它，不会漏。带 `@Test` 的文件里有名单认不出的顶层类时，分组脚本和自测都失败，多半是声明写法认不出：单独写一行，仍不行就补 `tools/test_shard.py` 的 `_DECLARATION`。两个作业都通过，`gate` 才通过。

## 分支保护

下面两项只有仓库管理员能在分支保护里打开，仓内做不到：

- 把 CI 的 `gate` 设成必需检查，否则失败的 PR 仍然能合。
- 开启「需要代码负责人审查」，`.github/CODEOWNERS` 才生效。没开时，改坏 `ci.yml` 和检查脚本的 PR 只能靠人看出来。

## 闸门清单

| 闸门 | 守住什么 | 规则 | 实现 |
|---|---|---|---|
| 生成文件 | `contracts/settings/` 改了却没重新生成 | `settings` | `tools/check.py` |
| 设置契约 | 缺默认值、越界默认值、机密项没标记、与 Windows 默认值不同却没写理由 | `settings` | `tools/check.py` |
| 方案名字 | `schemes/` 和方案能力表之外的 `InputScheme::` | `api` | `tools/check.py` |
| 跨 JNI 的编号 | `engine` 包或声明 `external fun` 的文件里出现 `.ordinal`、`entries[`、`values()[` | `api` | `tools/check.py` |
| 快捷模式登记 | 引擎的引导字母与应用 `ime/QuickMode.kt` 的描述对不上、两个模式同一字母、模式类没进 `mode_order.def` | `mode-list` | `tools/check.py`（`mode-list`） |
| 输入服务只接线 | `core/MsimeInputService` 里出现 `KeyAction`、读设置项、词库文件或装载词库的类；按键分派模块 `ime/KeyDispatch.kt` 被删掉或改名、输入服务在 `core/` 与 `ime/` 都找不到也不过 | `service-wiring` | `tools/check.py`（`service-wiring`） |
| 会话只按顺序调用 | 会话实现（`engine/src/session.cpp`、拆出来的同名子目录、`engine/src` 里任何定义了 `Session` 成员的文件）里引用某一种模式或方案的头文件（`mode.h`、`scheme.h` 两个接口除外）、点名具体的模式类或方案类及其 `make_` 函数、`InputMode::` 超过现有的一处、出现空格与 `\0` 以外的字符常量、`Guide::`；一个会话实现文件都找不到也不过。点名 `InputScheme::` 由「方案名字」那一行管 | `session-wiring` | `tools/check.py`（`session-wiring`） |
| C API 只做转换 | `engine/src/capi.cpp` 与 `engine/src/capi/` 里出现 `Guide::`，或某个文件的 `InputMode::` 超过现有处数（新文件是 0 处，处数记在 `tools/checks/session_wiring.py`）；有 `msime/capi.h` 却找不到实现文件也不过 | `capi-wiring` | `tools/check.py`（`capi-wiring`） |
| 单测的启动类 | `app/src/main`、`debug`、`release` 三份清单登记的 `Application`，有一个不在 `robolectric.properties` 指定的类的继承链上。按简单类名往上走，只认 `class X : 父类(…)`（父类写在冒号后第一个），认不出就报错；合并后的清单仍由 `TestApplicationTest` 核对 | `test-application` | `tools/check.py`（`test-application`） |
| 自定义码表一个写方 | `app/src/main` 里除 `data/custom/SchemeFiles.kt` 与备份路径表外，在字符串里写 `helpcode/custom`（含同一行分两段拼）；备份路径表与 `BackupRepository` 之外用 `BackupPaths.HELPCODE`。跨行拼出来的认不出 | `single-writer` | `tools/check.py`（`single-writer`） |
| 引擎访问 | 在持锁取到的句柄之外调 `external`、带出句柄；`ime/EngineConfigurator.kt` 之外写引擎选项；带句柄的 `external` 没在 `contracts/engine_access.toml` 登记 | engine-access | `tools/check.py` |
| 按名字判断输入方案 | Android 端代码拿 `EngineScheme.X`、`ChineseScheme.X` 做 `==`、`!=`、`when` 分支、集合成员，或按名字导入取值；生成的换算文件 `ime/SchemeNumbers` 除外。只是选定某个方案（缺省、九宫格）不算 | `api` | `tools/check.py` |
| 设置键名 | `app/src/main` 的 Kotlin 里手写契约键名、存储键名或 `opt_` 开头的字面量；外部格式的字段名在 `contracts/boundaries.toml` 的 `[[external_name]]` 登记 | `settings` | `tools/check.py` |
| 已发布的设置 | 相对基线，存储键不见了，或类型、`stored_as`、默认值、枚举已有取值变了。新的一项写 `migrated_from` 并带迁移测试时放行 | `settings-ratchet` | `tools/check.py --base <基线>` |
| 代码位置 | 代码文件不在 `contracts/boundaries.toml` 登记的根目录里；`package` 与目录不一致 | `location` | `tools/check.py` |
| 构建依赖 | Gradle 模块、插件、仓库、依赖、下载地址没登记在 `contracts/dependencies.toml`，或在固定的块之外声明 | `dependency-registry` | `tools/check.py` |
| 依赖声明 | 打进安装包的直接依赖没在 `NOTICE.md` 写出 `group:artifact` 坐标；带 `UPSTREAM.md` 的外来源码目录没在 `NOTICE.md` 出现 | `notice` | `tools/check.py` |
| 依赖方向 | 视图引用引擎、服务互相引用、在 `net` 之外联网（含 JNI 目录；端到端测试页里的 `WebView` 除外）、在 `ime.EditorGateway` 之外写编辑框、在 `credentials`、`net` 之外引用密钥明文入口 | `dependency`、`api` | `tools/check.py` |
| 最低系统版本 | 构建脚本里的 `minSdk` 超过 `contracts/boundaries.toml` 的 `min_sdk_max`，或不是直接写出的数字 | `min-sdk` | `tools/check.py`（`min-sdk`） |
| 隐私许可 | `app/src/main` 里写盘的非私有方法既不收 `RecordPermit`、又没在 `contracts/privacy.toml` 登记；收了许可既不查 `current` 也不往下传；`engine/src` 里提交用户数据的函数既不收 `LearningPermit` 又没登记；另建 `PrivacyGate`、在方法之外取许可或把许可存成属性、把 `LearningPermit` 存成成员、绕过许可碰学习开关。`contracts/boundaries.toml` 的 `never_receives_typed_input` 列出收不到当前输入框里新打的内容的包：看的是新打的内容会不会传到它手里（别的包调它时传进来的也算），不看它引用谁；经手以前存下的内容不算，那些由各自的规则管。名单里的包可以用 `[[exempt_package]]` 写明理由整包登记一次，只免「写盘要许可」这一条，含没有单独登记的子目录，不含单独登记的子包；整包登记的包不许引用诊断日志与 `android.util.Log`（函数不再逐个过目，旧内容写进日志会随导出的日志带出去）；名单外的包整包登记直接报错，名单里的包经任何路径引用得到 `ime` 时登记也作废。`exempt` 可以比代码先登记一步：这次新加、还没用到的只提示；基线里就有却没用到的，改动碰了登记的那个文件或 `contracts/privacy.toml` 时报错，碰不到时只提示。不带 `--base` 时一律只提示，因为分不清是刚登记还是忘了删，判错会让两步之间的主干变红；CI 带 `--base`。看不见的几种见 [architecture.md](architecture.md) 的〈能不能留记录〉 | `privacy` | `tools/check.py` 的 `privacy` |
| 单测图形模式 | `app/src/test` 里用 `GraphicsMode.NATIVE`（注解或 `robolectric.properties`）；`tools/checks/apis.py` 点名的、只量字形而不载入引擎的用例除外；`app/src/test` 的 `skin/paint` 包做像素断言，整包放行，但包里只能引用 `app.msime.android.skin`，不能引用引擎或 `System.loadLibrary` | `api` | `tools/check.py` |
| 生长位置 | 出现没登记的引擎模块或 Android 包；`legacy` 例外表变长；超过登记的行数上限；上限的路径匹配不到文件 | `growth` | `tools/check.py` |
| 长文件提示 | 单个源文件超过 700 行（输入服务与会话实现超过 400 行）、这次改动又让它变长时打印提示，不拦；生成的文件、`.inc` 数据和 `engine/third_party` 不算 | — | `tools/check.py --base <基线>` |
| 只许收紧 | 相对基线放宽了上限、层次、引用权、例外表或源码根，或往 `never_receives_typed_input` 名单里加了包，而同一个改动里有产品代码 | `ratchet` | `tools/check.py --base <基线>` |
| 改闸门单独走 | 同一个改动里既改 `tools/`（词库构建 `tools/dictionary/` 除外，它按产品代码算）、`.github/`、`.githooks/`、`contracts/boundaries.toml`、`app/lint.xml`、`.editorconfig`、`.clang-format`，又改产品代码。只收紧上限、只删豁免的除外；基线还没有闸门文件时跳过 | `gate-scope` | `tools/check.py --base <基线>` |
| 代码里的汉字 | 代码里带汉字的字串超过 `tools/checks/han_literals.toml` 放行的条数 | `han-literal` | `tools/check.py` |
| 候选来源清单 | 引擎里在特性表外按来源名字做判断或另列一组来源；生成的清单与特性表不一致 | `source-list` | `tools/check.py` |
| 界面文字双语 | 有译文的语言缺一条、多一条，或字符串数组两边条目数不同；本来不翻译的写 `translatable="false"` | `translation` | `tools/check.py` |
| 语言 | 新增 Java 文件、引入 Rust | `language` | `tools/check.py` |
| 资源与二进制 | 随包文件、`res/raw`、`.jar`、`.aar` 和任何二进制文件没登记来源、许可，或 SHA256 对不上 | `asset` | `tools/check.py` |
| 读方 | 设置里的布尔开关、可选资源清单里的项没有任何应用或引擎代码提到它（只能证明有人提到，证明不了拨动它或导入之后行为真的跟着变） | `readers` | `tools/check.py`（`readers`） |
| 机密 | 提交了像密钥的字符串 | `secret` | `tools/check.py` |
| 文档 | 链接失效；写到的本仓路径、命令、设置键、名字找不到；`AGENTS.md` 超长；决策记录状态与目录不符；技能指针不同步；规格没登记管哪些代码；硬规则没标明由谁守；清单与来源对不上；相对基线分支，`.github/context-baseline.json` 多了条目 | `docs-link`、`docs-fact`、`docs-agents`、`docs-note`、`docs-skill`、`docs-claude` | `tools/check.py` |
| 规格会过期或缺一块 | 新增了用户看得到的设置（存进配置或是密钥，`internal` 里单列的除外）而没有任何规格写到它的键；改了设置的默认值、可选项、范围或删了设置，规格里写着旧值的那一行原样还在；规格用引号引用的界面文字代码里已经没有。规格只指向设置总表、没写具体值的不算。改规格，或在 PR 正文单独写一行「文档：不需要，理由」 | — | `tools/check_pr.py --base <基线>` |
| 改行为要带测试 | 改了 `engine/src` 或 `app/src/main` 的代码，却没有新增或改动任何测试的内容；测试的断言净减少 | `tests` | `tools/check.py --base <基线>` |
| 新测试咬得住 | 每个改到 `engine/` 或 `app/src/main` 的 `fix` 提交，拿它自己改的测试跑它修复前的代码：这个提交新增或改动的每条用例都要失败。守的是不变行为、修复前就通过的，在提交说明里逐条写一行 `Unchanged-behavior: <类名>.<用例名>: <理由>`，引擎测试写 `<目录>.<文件名>: <理由>`；理由里的文字与数字少于 4 个的不认；改动的测试文件里认出的用例数与 `@Test` 个数不一致时直接拦下；至少有一条新增或改动的用例在修复前失败。只改了辅助代码、没改任何用例时，要这些测试文件里有用例失败。没有这类提交而 PR 标题是 `fix` 时，拿整个 PR 对基线做同样的事，声明写在任一提交说明里；没有产品代码改动的 `fix` 直接拦下。编译不过、环境故障都不算失败。引擎侧改到的测试全是 `tests/<目录>/<名>_test.cpp` 时，只编译、只跑这些用例（`tests/run_tests.sh` 带上目标名），要跑的有一个没出现在结果里就算没跑成；动到夹具、黄金数据、`CMakeLists.txt`、共用头文件或别的文件时跑整套。公开检查里这一步最贵，只在同一个任务里前面的检查都通过时才跑；前面红了就报「红测没有跑」，任务照样红。应用单测只跑改到的测试类和它们的子类，只看 `app/src/test/` 下改到的文件，同一提交里的引擎用例不影响它；改到测试资源、或改到的测试源码里没有 `@Test` 时跑整套；只跑这些类没看到改到的用例失败时，再跑一次整套按整套的结果判。只跑这些类就失败了的，再把同一棵临时树换成修复后的文件、用同一组类跑一次，头一次红过的每一条（连子类继承来的）都要有一次真正通过，跳过、没跑到、初始化失败都不算，这次才出现的失败也不算通过。单测加载的本机引擎库按源文件并行编译，并行数默认是可用核数，`MSIME_BUILD_JOBS` 可以调低 | — | `tools/prove_red.sh` |
| 引擎测试 | 行为回归 | — | `tests/run_tests.sh` |
| 内存与未定义行为 | 越界、释放后使用、整数溢出 | — | 同一批测试加 ASan、UBSan；`tools/dictionary/tests` 是纯 Python 且要读整棵树，只在不带消毒器的那次跑 |
| 工作流权限与固定版本 | 工作流声明了只读以外的权限，或 action 没固定到提交号 | — | `tools/tests/test_workflows.py` |
| 改动行覆盖 | 引擎里新写的代码没有任何测试执行过 | — | `tools/changed_coverage.py` |
| 警告 | 编译警告当错误 | — | `engine/CMakeLists.txt`、Gradle |
| 格式与 lint | clang-format、ktlint、Android Lint | — | `tools/gate.sh` |
| 单元测试与 APK | Kotlin 逻辑、能不能编过 | — | Gradle |
| PR 正文 | 缺验证记录、缺独立审查结论、带 AI 生成标记；改了重放基准或 JVM 金样没写原因；新增构建依赖没写明 | — | `tools/check_pr.py` |

## 期望文件

`tests/golden/expected/` 与 `app/src/test/resources/golden/` 只在用户看得见的行为有意改变时更新。`check.py --base` 列出改动的期望文件，PR 正文「验证」一节要写一行「期望文件改动：原因」。

## 已知限制

下面这些改法闸门拦不住，靠独立审查：

- 规格写错了、或意思和代码对不上，闸门查不出来。它只保证写到的名字存在、行为变了时有人被问到、清单和来源一致。意思这一层靠独立审查。
- 引用核对只看代码里有没有这个标识符，非 Markdown 文件里出现过就算（`.github/context.toml` 的 `skip` 排除的除外）。不看：全小写的单个单词、中文名称、没加反引号的写法、非 shell 代码块、首段写错的目录、前缀写错的设置键。常见平台与库名在内置名单里，不核对。
- 联动只看三样：设置键、规格里写着的设置取值、规格用引号引用的界面文字。行为变了但规格用自己的话描述、没写这三样时，闸门看不见；期望文件的改动由「期望文件改动」那一行交代。
- `docs/settings.md` 的「规格」列按文件名顺序取一份提到该键的规格（表格第一列列出它的优先），可能不是最主要的那份。
- `docs/archive/` 里带仓外快照标记的文档不核对引用。
- 密钥拆成几段字符串再拼起来，机密扫描看不见。
- 改动行覆盖按总行数算 80%，大改动里可以有五分之一没执行过；没被编译到的头文件不计；JNI 桥与 Kotlin 不在范围内。
- 联网与写编辑框按名字查，经反射拼出类名、或经第三方库间接调用时看不见。
- 写盘方法同样按名字查。经别的文件里已登记的方法写用户输入（`spreading` 列出的几个除外）、往已登记的方法体里添新的写入、用没列出的写盘接口，都看不见。
- 构建脚本和 CMake 里可以写任意代码，闸门只核对声明和源码根；在里面关掉 lint、去掉 `-Werror`、改坏 `tests/run_tests.sh` 也看不见。
- 测试的内容有改动、断言数没减少就算带了测试，断言本身是否有用要人看。
- `app/src/main` 的 Kotlin 里写出契约的存储键名或 `opt_` 开头的字面量会被拦下；手写的默认值、拼接出来的键名看不见，契约之外的键（状态与统计数据）不受「已发布的设置」检查。
- `fix` 提交把类型写成别的，就不会要求它证明测试咬得住。
- 反查逐条判只到 Kotlin 的 `@Test` 用例；引擎测试按测试程序判，同一个程序里别的断言失败就算这个文件红。改了辅助函数而没改用例本身，这条用例不算改动。
- 用例单独跑能证明修复、整套里却因为别的类已经备好了它要的静态状态而不会红的，不拦。要拦住得每次跑整套，公开检查就缩短不了；以后有人把缺陷改回来，CI 里这条用例不会红。
- 同一个 PR 同时删掉 CI 里的基线检查步骤并改坏 PR 版本的检查时，只有代码负责人审查能挡。

## 不在闸门里的

下面几样机器判断不了，靠技能和独立审查：规格理解得对不对、测试断言的是不是真正的行为、界面好不好用、结构还要不要调整。
