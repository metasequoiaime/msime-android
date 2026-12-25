# 质量闸门

管辖代码：`tools/checks/`、`tools/gate.py`、`tools/check.py`、`tools/check_pr.py`、`tools/org_context/`、`.github/workflows/ci.yml`、`.github/context.toml`

<!-- 不在本仓：app/src/test/java SettingCatalog.kt tools/dictionary/ -->

规则尽量做成会失败的检查，文字只留给机器判断不了的部分。闸门误报时先修闸门，不在文档里教人绕过。同一道闸门在本地和 CI 里跑的是同一个脚本。

## 三个时机

| 时机 | 跑什么 | 拦不拦 |
|---|---|---|
| 代理改完文件 | `tools/check.py --hook`，只看改过的文件 | 把问题告诉代理，不拦 |
| 提交前、推送前 | `tools/gate.sh --quick`、`tools/gate.sh` | 装了 git hook 就拦 |
| PR | CI 跑全部闸门 | 拦，以它为准 |

CI 只在 `main`、`develop` 的推送和 PR 上触发。PR 上另取基线版本的 `tools/`，对 PR 的树再查一遍，同一个 PR 删掉一项检查也躲不过这一遍。`tools/gate.sh` 在本地跑同一条命令，基线取本地找到的那一个。

## PR 上按改动范围跳过

只有目标分支是 `main`、`develop` 的 PR 会跳过检查，因为跳过的前提是基线全跑过；推送和叠在其他分支上的 PR 一律全跑。判定在 `tools/ci_scope.py`，PR 上用基线版本的那一份，基线没有时全跑。`gate` 用同一份脚本自己再算一次，和 `scope` 任务交来的不一致就失败。

| PR 里改到的全部路径 | 跳过 |
|---|---|
| 只有 `docs/` 下的 `.md`、`README.md`、各级 `AGENTS.md` | `engine`、`sanitize`、`android`、`unit` |
| 另外只有应用代码：`app/src/main/java`、`kotlin`、`res`、`AndroidManifest.xml`、`app/src/debug`、`app/src/test/java`、`kotlin` | `engine`、`sanitize` |
| 其他任何路径 | 不跳过 |

应用目录里这几处仍然全跑：`res/font`、`res/raw`（随包资源）、`app/src/test/kotlin/app/msime/android/testing`（测试夹具）、`SettingKeys.kt` 与 `SettingCatalog.kt`（引擎测试会读）。`tools/tests/test_ci_scope.py` 扫描 `tests/`（`tests/e2e/` 除外）里提到的 `app/` 路径，认得写全的路径与目录、相对词库目录的 `/../` 写法、Python 的 `"app" / "src"` 写法；其中有会被跳过的就失败。用变量拼出来的路径它认不出，给引擎测试加读文件时要自己核对这张表。

`checks` 任务从不跳过。应用单元测试整套跑，不按改动挑。`gate` 只接受判定为可跳过的任务以 `skipped` 结束；判定任务没成功、该跑的任务被跳过或取消，都算没过。`gate` 用的是基线的任务名单，所以改名或删除 `engine`、`sanitize`、`checks`、`android`、`unit` 要分两个 PR：先改脚本，再改工作流。

## 单元测试分两个作业

CI 用两个并行的 `unit` 作业跑应用单元测试，各跑约一半测试类、各一个测试进程；`android` 作业只编包和跑 lint。分组在 `tools/test_shard.py`：按类的全名取 CRC32 分组，每个作业排除另一组的类。名单里认不出的类不会被任何作业排除，两个作业都跑它，不会漏。带 `@Test` 的文件里有名单认不出的顶层类时，分组脚本和自测都失败，多半是声明写法认不出：单独写一行，仍不行就补 `tools/test_shard.py` 的 `_DECLARATION`。两个作业都通过，`gate` 才通过。

## 分支保护

下面两项只有仓库管理员能在分支保护里打开，仓内做不到：

- 把 CI 的 `gate` 设成必需检查，否则失败的 PR 仍然能合。
- 开启「需要代码负责人审查」，`.github/CODEOWNERS` 才生效。没开时，改坏 `ci.yml` 和检查脚本的 PR 只能靠人看出来。

## 闸门清单

| 闸门 | 守住什么 | 规则 | 实现 |
| --- | --- | --- | --- |
| 生成文件 | `contracts/settings/` 改了却没重新生成 | `settings` | `tools/check.py` |
| 设置契约 | 缺默认值、越界默认值、机密项没标记、与 Windows 默认值不同却没写理由 | `settings` | `tools/check.py` |
| 设置键名 | `app/src/main` 的 Kotlin 里手写契约键名、存储键名或 `opt_` 开头的字面量；外部格式的字段名在 `contracts/boundaries.toml` 的 `[[external_name]]` 登记 | `settings` | `tools/check.py` |
| 已发布的设置 | 相对基线，存储键不见了，或类型、`stored_as`、默认值、枚举已有取值变了。新的一项写 `migrated_from` 并带迁移测试时放行 | `settings-ratchet` | `tools/check.py --base <基线>` |
| 代码位置 | 代码文件不在 `contracts/boundaries.toml` 登记的根目录里；`package` 与目录不一致 | `location` | `tools/check.py` |
| 构建依赖 | Gradle 模块、插件、仓库、依赖、下载地址没登记在 `contracts/dependencies.toml`，或在固定的块之外声明 | `dependency-registry` | `tools/check.py` |
| 依赖方向 | 视图引用引擎、服务互相引用、在 `net` 之外联网（含 JNI 目录；端到端测试页里的 `WebView` 除外）、在 `ime.EditorGateway` 之外写编辑框、在 `credentials`、`net` 之外引用密钥明文入口 | `dependency`、`api` | `tools/check.py` |
| 单测图形模式 | `app/src/test` 里用 `GraphicsMode.NATIVE`（注解或 `robolectric.properties`） | `api` | `tools/check.py` |
| 生长位置 | 出现没登记的引擎模块或 Android 包；`legacy` 例外表变长；超过登记的行数上限；上限的路径匹配不到文件 | `growth` | `tools/check.py` |
| 只许收紧 | 相对基线放宽了上限、层次、引用权、例外表或源码根，而同一个改动里有产品代码 | `ratchet` | `tools/check.py --base <基线>` |
| 改闸门单独走 | 同一个改动里既改 `tools/`（词库构建 `tools/dictionary/` 除外，它按产品代码算）、`.github/`、`.githooks/`、`contracts/boundaries.toml`、`app/lint.xml`、`.editorconfig`、`.clang-format`，又改产品代码。只收紧上限、只删豁免的除外；基线还没有闸门文件时跳过 | `gate-scope` | `tools/check.py --base <基线>` |
| 语言 | 新增 Java 文件、引入 Rust | `language` | `tools/check.py` |
| 资源与二进制 | 随包文件、`res/raw`、`.jar`、`.aar` 和任何二进制文件没登记来源、许可，或 SHA256 对不上 | `asset` | `tools/check.py` |
| 机密 | 提交了像密钥的字符串 | `secret` | `tools/check.py` |
| 文档 | 链接失效；写到的本仓路径、命令、设置键、名字找不到；`AGENTS.md` 超长；决策记录状态与目录不符；技能指针不同步；规格没登记管哪些代码；硬规则没标明由谁守；清单与来源对不上；相对基线分支，`.github/context-baseline.json` 多了条目 | `docs-link`、`docs-agents`、`docs-note`、`docs-skill`、`docs-claude`、`docs-fact` | `tools/check.py` |
| 规格会过期或缺一块 | 新增了用户看得到的设置（存进配置或是密钥，`internal` 里单列的除外）而没有任何规格写到它的键；改了设置的默认值、可选项、范围或删了设置，规格里写着旧值的那一行原样还在；规格用引号引用的界面文字代码里已经没有。规格只指向设置总表、没写具体值的不算。改规格，或在 PR 正文单独写一行「文档：不需要，理由」 | — | `tools/check_pr.py --base <基线>` |
| 改行为要带测试 | 改了 `engine/src` 或 `app/src/main` 的代码，却没有新增或改动任何测试的内容；测试的断言净减少 | `tests` | `tools/check.py --base <基线>` |
| 新测试咬得住 | 每个改到 `engine/` 或 `app/src/main` 的 `fix` 提交，拿它自己改的测试跑它修复前的代码，要有这些测试里的用例失败。没有这类提交而 PR 标题是 `fix` 时，拿整个 PR 对基线做同样的事。编译不过、环境故障都不算失败 | — | `tools/prove_red.sh` |
| 引擎测试 | 行为回归 | — | `tests/run_tests.sh` |
| 内存与未定义行为 | 越界、释放后使用、整数溢出 | — | 同一批测试加 ASan、UBSan |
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
- 引用核对只看代码里有没有这个标识符，任何非 Markdown 文件里出现过都算。不看：全小写的单个单词、中文名称、没加反引号的写法、非 shell 代码块、首段写错的目录、前缀写错的设置键。常见平台与库名在内置名单里，不核对。
- 联动只看三样：设置键、规格里写着的设置取值、规格用引号引用的界面文字。行为变了但规格用自己的话描述、没写这三样时，闸门看不见；期望文件的改动由「期望文件改动」那一行交代。
- `docs/settings.md` 的「规格」列按文件名取第一份提到该键的规格，可能不是最主要的那份。
- `docs/archive/` 里带仓外快照标记的文档不核对引用。
- 密钥拆成几段字符串再拼起来，机密扫描看不见。
- 改动行覆盖按总行数算 80%，大改动里可以有五分之一没执行过；没被编译到的头文件不计；JNI 桥与 Kotlin 不在范围内。
- 联网与写编辑框按名字查，经反射拼出类名、或经第三方库间接调用时看不见。
- 构建脚本和 CMake 里可以写任意代码，闸门只核对声明和源码根；在里面关掉 lint、去掉 `-Werror`、改坏 `tests/run_tests.sh` 也看不见。
- 测试的内容有改动、断言数没减少就算带了测试，断言本身是否有用要人看。
- `app/src/main` 的 Kotlin 里写出契约的存储键名或 `opt_` 开头的字面量会被拦下；手写的默认值、拼接出来的键名看不见，契约之外的键（状态与统计数据）不受「已发布的设置」检查。
- `fix` 提交把类型写成别的，就不会要求它证明测试咬得住。
- 同一个 PR 同时删掉 CI 里的基线检查步骤并改坏 PR 版本的检查时，只有代码负责人审查能挡。

## 不在闸门里的

下面几样机器判断不了，靠技能和独立审查：规格理解得对不对、测试断言的是不是真正的行为、界面好不好用、结构还要不要调整。
