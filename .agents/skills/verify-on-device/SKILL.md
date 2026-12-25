---
name: verify-on-device
description: 在 Android 模拟器或真机上验证改动。改了界面、按键与候选流程、面板、设置页、权限、服务生命周期之后使用。
---

# 真机与模拟器验证

单元测试看不到系统回调的先后、窗口遮挡和真实编辑框的行为，这些要在设备上看。
先跑端到端用例，再手工看脚本看不到的。

## 端到端用例

环境、参数和加用例的写法见 [tests/e2e/README.md](../../../tests/e2e/README.md)。

```bash
bash gradlew assembleDebug
bash tests/e2e/batch.sh app/build/outputs/apk/debug/app-debug.apk build/results/typing
```

改了回车、网页输入框或行内补全的处理时再加 `--cases tests/e2e/cases_editors.py`。
改动带来的新行为，加一条用例。跑不了模拟器就在 PR 里写明没跑，不用手工清单顶替。

## 手工看

脚本读不到画出来的文字，编辑框是测试页模拟的。装上调试包后看下面几项，改动碰不到的可以跳过，写明跳过了哪几项：

1. 改了界面的，改前改后各截一张同样状态的图；横屏和深色模式各看一次。
2. 在真的浏览器地址栏、聊天应用里打一句话，切到别的应用再回来，没有重复上屏。
3. 真机上：按键音与震动、长按与滑动的手感、打字时的卡顿。
4. `adb logcat -b crash` 没有新的崩溃；`adb logcat` 里没有用户输入的文字。

调试包的包名带 `.dev`，不会覆盖已安装的正式版。启用输入法：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable app.msime.android.dev/app.msime.android.core.MsimeInputService
adb shell ime set app.msime.android.dev/app.msime.android.core.MsimeInputService
```

把系统版本、机型或模拟器镜像、跑过的用例文件与结果、手工看过的项写进 PR。没做的照实写没做。
