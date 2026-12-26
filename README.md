# DbType

**豆包输入法液态玻璃质感美化与效率增强模块 · by 征南**

当前版本：`v1.4.0`（适配目标：豆包输入法 `com.bytedance.android.doubaoime` `1.5.10 / 1.5.11`，要求 Android 12 / API 31 及以上）。

---

## 核心特性

### 1. 液态玻璃外观与极简面板
- 独立浅色 / 深色双方案配置，随系统深浅色自动切换，顶部实时键盘预览。
- 自定义键盘背景色与透明度、通用毛玻璃模糊强度、键盘外圆角、G2 曲率连续平滑圆角与玻璃边缘高光投影，适配 ColorOS / HyperOS 原生材质视效。
- 支持「无按键边界（极简无框面板）」，去除字母与常规键底色、阴影与边框。
- 支持三档键盘字体切换（SF Pro / 跟随手机系统字体 / 豆包原版字体）、SF Symbols 矢量功能图标、品牌强调色与候选栏边距独立调节，支持从本地选择 PNG / SVG 作为自定义徽标（自动去除纯白底防方框）。
- 支持拼音条点击原位编辑（常显光标拖动定位，确认后清空原生引擎缓冲并自动回放重新出词）与德语变音快捷输入（A/O/U/S/E 上滑或长按输出 ä/ö/ü/ß/€）。

### 2. 单键上下滑自定义 + 全键盘「文字编辑」
- 独立按单键绑定上滑 / 下滑动作（剪贴板、常用语、全选、复制、粘贴、剪切、撤销、重做、文字编辑、AI 灵感、直达设置等），支持键帽自定义丝印标签。
- 下滑唤起剪贴板或常用语时统一拉起底部「剪贴板 / 常用语」一体化面板，支持置顶与删除，不强行顶出顶部工具栏，兼容三键导航栏底部避让。
- 全键盘 `4x4`「文字编辑」面板，集成方向键（支持长按连发）、选择扩展模式、跳至开头 / 结尾、全选 / 复制 / 剪切 / 粘贴 / 撤销 / 重做。
- 支持快捷文字编辑栏、内嵌自动填充建议（Inline Autofill）、无限剪贴板本地历史增强与自定义常用语。

### 3. 「✨ AI 灵感」面板与语音识别自动 AI 润色
- 直连用户自配的 OpenAI 兼容接口，内置高情商、评价、润色、扩写、缩写、翻译等风格预设，支持自定义提示词与微调输入。
- 「✨ AI 灵感」微调框通过透明拦截系统 `RemoteInputConnection` / `InputConnectionWrapper` 实现原生拼音组字、汉字候选上屏、退格删除与回车生成。
- 支持语音转文字自动 AI 润色，默认开启润色前备份原文到剪贴板。

### 4. 手感调校、词库导入与低功耗优化
- 独立自定义线性马达震动波形、振幅强度、脉冲时长与功能键倍率。
- 内置 4 套低延迟按键音效，支持导入本地 `.wav` / `.ogg` 音频。
- 支持常见文本、`.zip` 压缩包词库导入（自动识别 UTF-8 / GB18030 并拦截二进制乱码文件），通过分片桥接稳定同步至豆包输入法。
- 内置 4 项省电与低占用开关（静态半透明省电背景、精简按键绘制管线、收起时释放缓存并挂起监听、设置页精简玻璃动效）。

### 5. 双形态运行
- **LSPosed 模块版（Root）**：基于 Xposed Modern API 102，推荐作用域仅勾选 `com.bytedance.android.doubaoime`。
- **免 Root 单包集成版**：内置同进程 `FeedbackActivity` 设置页宿主（在豆包设置首页右下角注入「✨ DbType 美化设置」悬浮胶囊），采用独立 `0x7f` 资源表隔离防止无障碍服务/输入框闪退与白屏，并内置 `LspatchMemoryGuard` 清理 LSPatch 残留的 `r--s` 只读 `libart.so` 映射以避免 `libmetasec_ml.so` 崩溃。
- **双版本自适应**：自动适配豆包输入法 `1.5.10` 与 `1.5.11`（含宿主深浅色状态读取与语音自动润色调用链）。

---

## 本地构建

环境要求：
- JDK 21+
- Android SDK（`compileSdk 37`，`minSdk 31`，`targetSdk 37`）

### 签名配置（可选）
项目默认不包含签名密钥与口令。如需自定义签名，请在项目根目录 `local.properties` 中添加（或设置对应环境变量）：

```properties
dbtype.storeFile=dbtype.jks
dbtype.storePassword=YOUR_STORE_PASSWORD
dbtype.keyAlias=YOUR_KEY_ALIAS
dbtype.keyPassword=YOUR_KEY_PASSWORD
```

| `local.properties` 键 | 对应环境变量 |
| --- | --- |
| `dbtype.storeFile` | `DBTYPE_STORE_FILE` |
| `dbtype.storePassword` | `DBTYPE_STORE_PASSWORD` |
| `dbtype.keyAlias` | `DBTYPE_KEY_ALIAS` |
| `dbtype.keyPassword` | `DBTYPE_KEY_PASSWORD` |

未配置自定义签名时，仍可直接执行单元测试与编译。

### 构建与测试命令

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

---

## 开源协议与致谢

本项目基于 **AGPL-3.0** 协议开源（详见 [LICENSE](LICENSE)），并参考或集成了以下开源项目（详见 [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES)）：

- [WeType_UI_Enhanced](https://github.com/NEORUAA/WeType_UI_Enhanced)（AGPL-3.0）
- [AndroidLiquidGlass / Backdrop](https://github.com/Kyant0/AndroidLiquidGlass)（Apache-2.0）
- [MIUI_IME_Unlock](https://github.com/RC1844/MIUI_IME_Unlock)（MIT）
- [Capsule & Shapes](https://github.com/Kyant0)（Apache-2.0）
