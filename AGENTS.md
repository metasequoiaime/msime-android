# AGENTS.md — 水杉输入法 Android 端

本文件只放每次改动都要知道的规矩，所有编码代理和人类贡献者都适用。跨仓约定见[组织 AGENTS.md](https://github.com/metasequoiaime/.github/blob/main/AGENTS.md)。

## 动手前按任务读

| 要做什么 | 先读 |
|---|---|
| 写新功能、修缺陷、重构（任何会改代码的任务） | 技能 [develop-change](.agents/skills/develop-change/SKILL.md) |
| 审查别人或另一个代理的改动 | 技能 [review-change](.agents/skills/review-change/SKILL.md) |
| 新增或修改一个设置项 | 技能 [add-setting](.agents/skills/add-setting/SKILL.md) |
| 跑测试、加测试 | [docs/testing.md](docs/testing.md) |
| 在模拟器或真机上验证 | 技能 [verify-on-device](.agents/skills/verify-on-device/SKILL.md) |
| 开 PR | 技能 [open-pr](.agents/skills/open-pr/SKILL.md) |
| 不确定代码该放哪，或改动跨模块 | [docs/architecture.md](docs/architecture.md) |
| 改 `engine/` | [engine/AGENTS.md](engine/AGENTS.md) |
| 改 `app/` | [app/AGENTS.md](app/AGENTS.md) |
| 改词库、模型、字体等资源 | [docs/assets.md](docs/assets.md) |
| 写文档或决策记录 | [docs/AGENTS.md](docs/AGENTS.md) |

改组件时打开它的 `AGENTS.md`，有的工具不会自动读子目录里的这份文件。

## 硬规则

- 引擎用 C++17，Android 端用 Kotlin。不新增 Java 文件，不引入 Rust。〔检查：language〕
- 不复制其他仓库的源码。移植照 `docs/features/` 的行为规格重新实现，理由见[决策记录](.agents/notes/implemented/build-release/移植按行为规格重写.md)。〔靠评审〕
- 每份信息只有一个模块能改，归属表在 [docs/architecture.md](docs/architecture.md)。要改别的模块的状态，调用它的接口。〔检查：dependency、api、growth〕
- 设置项只在 `contracts/settings/` 定义，两边的键名、默认值、范围由它生成。不手改生成文件。〔检查：settings〕
- 会联网的功能默认关闭，失败时本地输入不受影响。密钥只经凭据模块存取。〔靠评审〕
- 日志、测试数据、提交里不含用户的按键、候选、上屏文本。〔靠评审〕
- 任何密钥不进仓。〔检查：secret〕
- 不引入 issue 没有批准的第三方依赖、模型或资源包；批准后登记来源与许可。〔检查：dependency-registry、asset〕
- 代码不写解释性注释：先改名字和结构；平台限制这类理由写进决策记录，再用测试守住。版权头和第三方许可声明保留。〔靠评审〕

## 质量闸门

一条命令跑完本地能跑的全部闸门，CI 跑的是同一批：

```bash
tools/gate.sh          # 完整：检查、格式、引擎测试、单元测试、APK
tools/gate.sh --quick  # 几秒内：结构、契约、文档、格式
```

第一次克隆后运行 `tools/setup-hooks.sh`，提交前自动跑 `--quick`，推送前自动跑完整闸门。
闸门报错里写了怎么改。不跳过、不放宽闸门来让改动通过；认为某条闸门有错，单独开只改闸门的 PR，检查不接受它和产品代码混在一起。

## 做到什么程度

改动可靠，指现有证据支持四条：最严重的事有东西挡着；日常主路径走得通；坏了看得出来；坏了修得回来。测试和审查先盖住后果严重的和主路径，罕见又轻微的写进已知限制，以后发现了再修。

影响决定的结论附上依据，没查的直说没查；该下的判断照下。

## 测试

- 改变行为的代码带测试。测试先写，并确认它在实现之前是红的。〔检查：tests、tools/prove_red.sh〕
- 测试调用真实代码，不截取源码文本来断言。〔靠评审〕
- 重构和修缺陷分开做。重构途中发现的问题照旧保留并记下来，另外安排修。〔靠评审〕
- 重构不改变行为：先用 `tests/golden/` 固定现状，改完前后输出逐字一致。〔检查：tests/run_tests.sh〕

## 提交与 PR

- 从 `develop` 切分支并合回；仓库还没有 `develop` 时用 `main`。〔靠评审〕
- 提交、暂存与 PR 说明的通用写法见[组织 AGENTS.md](https://github.com/metasequoiaime/.github/blob/main/AGENTS.md)的〈工作与验证〉；本仓的闸门核对提交信息与 PR 标题的格式和 AI 生成标记。〔检查：tools/check_pr.py〕
- 一个 PR 一个主题，包内一项改动一个提交。〔靠评审〕
- 开 PR 之前，改动要由没参与实现的一方审过。流程在 [develop-change](.agents/skills/develop-change/SKILL.md)。〔检查：tools/check_pr.py〕
