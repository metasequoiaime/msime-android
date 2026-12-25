# 测试

装环境见根目录 [README](../README.md)。下面的命令都在仓库根目录执行。

## 分层

| 层 | 抓哪类问题 | 命令 | 大约多久 | 什么改动要跑 |
|---|---|---|---|---|
| 快检 | 结构、依赖方向、生成文件、文档链接、格式 | `tools/gate.sh --quick` | 几秒 | 任何改动 |
| 引擎用例 | 引擎里某个模块的行为 | `bash tests/run_tests.sh` | 首次连编译几分钟，之后更快 | `engine/`、`tests/` |
| golden | 引擎的候选、顺序、上屏结果发生了任何变化 | 随引擎用例一起跑 | 约半分钟 | `engine/`，重构尤其要看 |
| 单元测试 | Kotlin 逻辑、设置默认值与键名、键盘布局 | `bash gradlew testDebugUnitTest` | 首次要下载依赖 | `app/` |
| 模拟器冒烟 | 装得上、三种输入打得出字、不崩溃；给了基线时再查升级后数据还在 | `bash tests/e2e/smoke.sh --base origin/main` | 一次构建，再加启动模拟器和三个用例 | 界面、按键流程、随包资源 |
| 端到端 | 在设备上从软键盘打字，编辑框里出现什么；系统回调的先后 | `bash tests/e2e/batch.sh <APK> <结果目录>` | 随用例数增长，默认文件有 80 条 | `app/` 的界面、按键流程、服务生命周期 |
| 手工 | 外观、手感、真实应用里的行为 | 技能 [verify-on-device](../.agents/skills/verify-on-device/SKILL.md) | | 改了界面或权限 |
| 完整闸门 | 检查、格式、引擎测试、内存检查、覆盖率、单元测试、APK、lint | `tools/gate.sh` | 半小时上下 | 推送前 |

改代码途中只跑碰得到的那一层和那几个用例，推送前跑完整闸门。各道闸门查什么见 [quality-gates.md](quality-gates.md)。

原生 Windows 上引擎测试要在 WSL2 里跑。没有 `python3` 命令时（python.org 装的 Windows 版），下面的 `python3` 换成 `python`。

## 引擎用例

一个模块一个目录 `tests/<模块>/`。文件名带 `_test` 后缀的 `.cpp` 会自动编成用例，用例名是 `<模块>.<文件名>`。

只跑一个（先完整跑过一次 `bash tests/run_tests.sh`）：

```bash
cmake --build tests/build/host --target composition.candidate_entry_test
ctest --test-dir tests/build/host -R composition.candidate_entry_test --output-on-failure
```

### 加一条

公用的夹具和断言在 `tests/support.h`：`Fixture` 建一个加载了词库的会话，`type_letters` 打字，`CHECK` 断言。
现成的例子是 `tests/schemes/wubi_test.cpp`。最短的一个新用例：

```cpp
#include "support.h"

int main(int argc, char **argv) {
    Fixture fixture(argc, argv, "my_case");
    type_letters(fixture.s, "nihao");
    CHECK(join_candidates(fixture.s, 1) == "你好");
    return report();
}
```

排序类用例断言完整的前几位，不只断言「包含」。

## golden

`tests/golden/replay.cpp` 按组回放一批固定输入，把每一步的候选和上屏结果写成文本，和 `tests/golden/expected/` 逐字比较。
它回答的问题是「行为变了没有」，不回答「行为对不对」。

重构前先确认它是绿的，重构后输出应当逐字一致。

### 加一条

在 `replay.cpp` 里找对应的组（`group_quanpin`、`group_wubi` 等），把输入加进它的列表，再更新期望文件：

```bash
bash tests/run_tests.sh   # 这时 golden 是红的
bash tests/golden/check.sh tests/build/host/golden_replay app/src/main/assets/dict tests/build/host/golden-out --update
git diff tests/golden/expected
```

逐行读 diff：出现的每一处变化都应当是你有意造成的。期望文件有改动时，PR 正文的「验证」一节要写一行原因。

## 单元测试

`app/src/test/kotlin/` 下的 JUnit 用例在 JVM 上跑，和被测代码放在同名的包里。安卓的依赖用
`app/src/test/kotlin/app/msime/android/testing/` 里的假实现代替。

只跑一个类：

```bash
bash gradlew testDebugUnitTest --tests 'app.msime.android.ime.EditorEntryTest'
```

### 加一条

`ime/EditorEntryTest.kt` 里的一条用例：

```kotlin
@Test
fun aPasswordFieldNeverReceivesTheUnfinishedComposition() {
    entry.enter(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, false)
    assertEquals("", composition)
}
```

## 端到端与冒烟

在脚本自己启动的模拟器上装调试包，经 `adb` 点软键盘，再读测试页的编辑框（真机上的手工检查见技能
[verify-on-device](../.agents/skills/verify-on-device/SKILL.md)）。需要的环境、参数和步骤写法见
[tests/e2e/README.md](../tests/e2e/README.md)。
冒烟在改了输入法、引擎、测试页或端到端脚本的 PR 上自动跑（纯文档改动不跑），全部端到端用例每周跑一次，两者都还不是合并的必需项。

驱动和脚本自己的测试不需要设备：

```bash
python3 -m unittest discover -s tests/e2e
```

### 设备上的单元用例

要靠真系统才成立的行为（例如系统密钥库）写成 `androidTest` 源码集里的 JUnit 用例。跑法和冒烟是同一条命令：

```bash
ANDROID_HOME=<SDK 目录> bash tests/e2e/smoke.sh
```

仓里还没有这个源码集时这一段打印“跳过”。

### 加一条

在 `tests/e2e/cases.py` 的 `CASES` 末尾追加，写法照里面现成的这一条：

```python
case("smoke-quanpin-tap-first", ("type", "nihao"), expect("", "ni hao"), ("cand", 0), expect("你好", "")),
```

## 写测试的要求

见根目录 [AGENTS.md 的测试一节](../AGENTS.md#测试)。
