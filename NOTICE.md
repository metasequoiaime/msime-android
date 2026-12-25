# 开源协议与致谢 / Licenses & Acknowledgements

<!-- 不在本仓：data/theme/Theme.kt ThemePreset.kt ThemePrefs.kt data/InputFeedbacks.kt input/popup/PopupComponent.kt PopupEntryUi.kt PopupKeyboardUi.kt PopupMenuUi.kt -->
<!-- 不在本仓：PopupPreset.kt input/keyboard/KeyView.kt CustomGestureView.kt KeyDef.kt KeyDefPreset.kt SwipeSymbolDirection.kt input/candidates/horizontal/HorizontalCandidateComponent.kt CandidateItemUi.kt -->
<!-- 不在本仓：input/candidates/expanded/ExpandedCandidateLayout.kt GridPagingCandidateViewAdapter.kt window/GridExpandedCandidateWindow.kt input/picker/PickerLayout.kt PickerTabsUi.kt PickerPaginationUi.kt PickerPageUi.kt PickerWindow.kt -->
<!-- 不在本仓：input/clipboard/ClipboardUi.kt ClipboardEntryUi.kt ClipboardStateMachine.kt ui/main/settings/behavior/*.kt theme/ThemeSettingsFragment.kt ui/setup/SetupActivity.kt SetupFragment.kt ui/main/MainFragment.kt -->
<!-- 不在本仓：crates/client-core/src/clipboard.rs -->

水杉输入法（msime-android）整体以 **GNU Lesser General Public License v2.1 or later
（LGPL-2.1-or-later）** 发布，见仓库根目录的 `LICENSE`。

## 上游致谢

### fcitx5-android

- 项目：https://github.com/fcitx5-android/fcitx5-android
- 协议：LGPL-2.1-or-later（`SPDX-License-Identifier: LGPL-2.1-or-later`）
- 版权：Copyright 2021-2026 Fcitx5 for Android Contributors
- 使用方式：**仅移植/改写其 Android 输入法壳层（UI 与交互）**，不包含其 C++/JNI 引擎、
  fcitx5 框架与词库算法。核心输入算法（音节切分、词库、整句、九宫格、双拼、五笔、注音、
  辅助码、模糊音、学习、标点策略等）均为本仓库自有 C++ 引擎实现（移植自 `../msime` 与
  `../MSIME-Windows`）。

参考/改写的壳层模块（对应文件均带有 SPDX 版权头）：

| 本仓库文件 | fcitx5-android 参考源码 |
|---|---|
| `app/.../theme/ThemeManager.kt` | `data/theme/Theme.kt`、`ThemePreset.kt`、`ThemePrefs.kt` |
| `app/.../input/InputFeedbacks.kt` | `data/InputFeedbacks.kt` |
| `app/.../keyboard/KeyPopup.kt` | `input/popup/PopupComponent.kt`、`PopupEntryUi.kt`、`PopupKeyboardUi.kt`、`PopupMenuUi.kt`、`PopupPreset.kt` |
| `app/.../keyboard/KeyboardView.kt` | `input/keyboard/KeyView.kt`、`CustomGestureView.kt`、`KeyDef.kt`、`KeyDefPreset.kt`、`SwipeSymbolDirection.kt` |
| `app/.../keyboard/CandidateView.kt` | `input/candidates/horizontal/HorizontalCandidateComponent.kt`、`CandidateItemUi.kt` |
| `app/.../keyboard/ExpandedCandidateView.kt` | `input/candidates/expanded/ExpandedCandidateLayout.kt`、`GridPagingCandidateViewAdapter.kt`、`window/GridExpandedCandidateWindow.kt` |
| `app/.../core/PanelView.kt`（选择器） | `input/picker/PickerLayout.kt`、`PickerTabsUi.kt`、`PickerPaginationUi.kt`、`PickerPageUi.kt`、`PickerWindow.kt` |
| `app/.../clipboard/ClipboardPanel.kt` | `input/clipboard/ClipboardUi.kt`、`ClipboardEntryUi.kt`、`ClipboardStateMachine.kt` |
| `app/.../settings/SettingsActivity.kt` | `ui/main/settings/behavior/*.kt`、`theme/ThemeSettingsFragment.kt` |
| `app/.../home/HomeActivity.kt` | `ui/setup/SetupActivity.kt`、`SetupFragment.kt`、`ui/main/MainFragment.kt` |

LGPL-2.1 许可证全文见 `LICENSE-fcitx5-android-LGPL-2.1.txt`（与 `LICENSE` 内容一致）。

### msime（自有上游项目）

- 路径：`../msime`（Rust 跨平台版，本项目作者自有）
- 使用方式：核心算法移植（C++ 重写），以及剪贴板历史规范化 / 固定 / 容量上限策略
  （`crates/client-core/src/clipboard.rs`）移植到 `ClipboardHistory.kt`。

### OpenCC 简繁数据

- 项目：https://github.com/BYVoid/OpenCC
- 协议：Apache-2.0，全文随包在 `app/src/main/assets/opencc/LICENSE`
- 使用方式：只带 `data/dictionary/` 的词表，不链接 OpenCC 库；固定的提交号见 `tools/gen_opencc_tables.py`。

### 字体与图标

- **Noto Sans SC**：SIL Open Font License 1.1（Google / Adobe）。
- **Material Icons**：Apache License 2.0（Google）。
- **Material Color Utilities**：Apache License 2.0（Google，通过 Material Components 引入）。

### OkHttp 与 Okio

- 项目：https://github.com/square/okhttp 、https://github.com/square/okio
- 协议：Apache-2.0
- 版权：Copyright Square, Inc.
- 使用方式：`com.squareup.okhttp3:okhttp:4.12.1` 作为依赖打进安装包，Okio 随它引入；联网只经 `net` 包使用。

## 测试依赖（不进安装包）

- **JUnit 4.13.2**：Eclipse Public License 1.0。
- **Robolectric 4.13**：MIT License。

## 源码获取

本项目为开源软件；若你通过二进制（APK）获得本软件，可向分发者索取对应源码，
或访问项目仓库获取完整源码以遵守 LGPL-2.1 第 6 条的要求。
