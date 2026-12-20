# AIpet Android

> 🌐 **国内免翻墙直链下载官网**：[https://22339999.xyz/aipet/](https://22339999.xyz/aipet/)（免网盘 · 自动同步最新版 APK / ZIP）  
> 💻 **Windows 桌面版传送门**：[AIpet (Windows 桌面端)](https://github.com/mohu-max/AIpet)

一款开源的 Android 悬浮 AI 桌宠应用（Jetpack Compose + Material 3），支持跨应用悬浮陪伴与贴边半藏拖拽、熄屏自动暂停看屏、纯内存隐私看屏吐槽、多模态 VLM 主动对话与无限制记忆、思考跳动小点点与 4 种情绪特效、纯气泡静音模式与双语音引擎（Android 原生离线 TTS / OpenAI 兼容 TTS，完美支持本地 CosyVoice 3 API）、相册导入 PNG/GIF/WebP 自定义立绘，以及实时 Token 消耗统计与彩色运行日志监控。

---

## 核心功能一览

- **悬浮桌宠、贴边半藏与手势交互**
  - 跨应用常驻悬浮小人，支持自由拖拽、**贴边半藏拖拽**（可推至屏幕边缘半隐藏避免遮挡画面）、微震动触觉反馈、位置记忆与旋转屏自适应。
  - **单击小人**：身旁弹出迷你胶囊菜单（对话 / 立刻吐槽 / 暂停或开启看屏 / 切换语音或纯气泡静音 / 打开后台 / 隐藏进通知栏），弹出期间自动挂起看屏倒计时。
  - **双击小人**：跳过画面变化阈值，立刻截取当前屏幕交由多模态大脑吐槽并同步冒泡播报。
  - **悬浮主动对话**：通过透明 Activity 承载输入法弹窗，避开悬浮窗软键盘焦点冲突，支持勾选附带当前截屏或纯文字速聊。
- **思考小点点与 4 种情绪特效（全立绘通用）**
  - 独立透明特效覆盖层叠在桌宠之上、绝不拦截触摸，内置小人与相册导入的 PNG/GIF/WebP 立绘均可统一呈现：
    - **思考态（`think`）**：头顶居中胶囊底衬 + 三个循环波浪跳动小点点（`• • •`），深浅壁纸均高对比清晰可见。
    - **4 种情绪 / 播报特效**：`happy` 金色闪烁上升小星星 ✨ + 欢快微弹跳、`tease` 右上角俏皮双色小音符 ♪ + 轻摆动、`shock` 二次元红/橙色感叹号 ！ + 短促轻抖震颤、`talk` 右侧柔和微声波脉动。
- **智能省电与熄屏自动停看屏**
  - 自动监听系统熄屏与锁屏状态（`ACTION_SCREEN_OFF` / 解锁状态），熄屏或锁屏时**自动暂停看屏循环**，避免后台空转耗电与无效 Token 消耗；亮屏解锁后自动无感恢复。
- **多模态大脑（VLM）、人设库与无限制记忆**
  - 支持多套 OpenAI 兼容渠道方案（保存当前 / 另存为 / 重命名保序 / 删除 / 一键切换）。
  - Cherry Studio 风格 URL 智能补全（纯域名自动补全 `/v1/chat/completions` 与 `/v1/models`，识别已有版本前缀不重复拼接，末尾加 `#` 原样直连）。
  - 支持常规轮数记忆与 **无限制记忆** 开关，跨轮看屏吐槽与主动对话上下文连贯不复读。
  - 内置 3 套原创人设预设，支持自定义增删改与可开关的 JSON 输出格式模板；支持关闭/开启思考模式与 `reasoning_effort` 调节（遇到 400 自动降级重试）。
  - 连续报错 3 次自动熔断暂停看屏，防风控、省额度。
- **双引擎语音合成与纯气泡静音模式**
  - **纯气泡静音模式**：关闭语音开关后进入静音模式，跳过语音合成零延迟直出头顶气泡，并按字数动态计算阅读友好停留时长（4~10 秒），安静场合也能丝滑互动。
  - **Android 原生离线 TTS**：默认内置，无网也能发声。
  - **OpenAI 兼容 TTS API**：支持多渠道管理、自动获取并置顶音频模型、多路径智能探测音色（`/audio/voices` → `/voices` → `/audio/voice/list`，全 404 时静默回退通用音色）、`instructions` 情绪模板 `{emotion}` 替换及 400/422 降级保护、120 秒长超时读取。
  - 独立音量滑块同时控制原生 TTS 与 OpenAI TTS；临时音频写入 `cacheDir`，播完/报错/停止时立刻释放并删除，零缓存垃圾残留。
- **自定义外观与立绘工坊**
  - 内置代码自绘 Q 版靛蓝动态小人（呼吸浮动、自然眨眼、说话口型）与原创 AI 生成内置立绘 `Miss`（`miss.webp`）。
  - 支持从系统相册/文件选择器一键导入 `.png` / `.gif` / `.webp` 立绘并自动托管至 App 私有目录 `filesDir/skins/`，重启手机后不失效。
  - 支持 50% ~ 200% 实时平滑缩放，贴边半藏、头顶气泡与防自拍遮罩同步适配。
- **Token 统计与彩色实时日志**
  - 自动统计每次看屏、主动对话与测试识图的 `usage`（含输入、输出、总计、缓存命中与思考 Token），区分「本次会话（内存）」与「今日累计（按本地日期持久化，跨 0 点自动归零）」。
  - 内存保留最近 1500 条分级日志（`INFO` / `CHAT` / `VLM` / `TTS` / `WARN` / `ERROR`），支持一键筛选警告与错误、复制全部与清空。

---

## 🔒 隐私与数据安全说明

- **截屏全程仅在内存处理，绝不落盘**：`MediaProjection` 截取的画面仅在内存中完成帧间差异检测、遮罩悬浮小人及气泡区域（防自拍误触发）与 JPEG 压缩编码，**绝不写入手机相册、SD 卡或任何本地存储文件**。
- **仅发往用户自配 API，零中转零遥测**：本应用无任何官方后台、中转服务器或数据统计上报；所有截屏图像与文字仅直接发送至用户在「大脑 / 语音」页面自行填写的 API 地址（含你自建的局域网/本地模型服务）。
- **凭证仅保存在本机**：用户填写的 API Key 与配置仅存储于本机应用私有 DataStore 目录中。

---

## 环境与构建说明

- **开发环境**：JDK 17 + Android SDK（`compileSdk = 35`，`minSdk = 26`，`targetSdk = 35`）
- **本地构建 Debug APK**：
  ```bash
  # Windows
  .\gradlew.bat assembleDebug

  # macOS / Linux
  ./gradlew assembleDebug
  ```
  编译产物位于 `app/build/outputs/apk/debug/app-debug.apk`。
- **本地构建 Release APK**：
  - 仓库不包含私有签名密钥，拉取源码后直接执行 `.\gradlew.bat assembleRelease`（或 `./gradlew assembleRelease`）即可在无密钥情况下正常编译未签名 Release 包。
  - 若需自行签名正式包，请在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，请勿提交到仓库）：
    ```properties
    storeFile=your-release.jks
    storePassword=your_store_password
    keyAlias=your_key_alias
    keyPassword=your_key_password
    ```
    Gradle 会自动检测并应用正式签名，产物位于 `app/build/outputs/apk/release/app-release.apk`。

---

## Android 权限与国产手机保活提示

AIpet 首页提供「权限体检卡片」，点击未开启项可直达对应系统设置页：

1. **悬浮窗权限（`SYSTEM_ALERT_WINDOW`）**：用于在其他应用之上显示悬浮小人与气泡。
2. **通知权限（`POST_NOTIFICATIONS`）**：Android 13+ 前台服务常驻保活、快捷隐藏/唤回小人与熔断提醒所需。
3. **忽略电池优化（`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）**：避免系统休眠查杀后台进程。
4. **屏幕共享权限（`MediaProjection`）**：仅在开启自动看屏、手动吐槽或测试识图时按需向系统申请；所有截图均在内存中压缩为 JPEG 并直接上传至你配置的 VLM 接口，绝不落盘。

**国产定制 ROM（小米澎湃 OS / MIUI、华为鸿蒙、OPPO ColorOS、vivo OriginOS 等）额外保活建议：**
- 在系统「应用管理 → AIpet → 省电策略」中选择 **无限制**；
- 在「自启动 / 后台弹出界面」中允许 AIpet 后台运行；
- 在最近任务多任务卡片中下拉 **锁定** AIpet，防止一键清理误杀悬浮服务。

---

## 连接局域网 / Tailscale 本地 CosyVoice 3 OpenAI 兼容 API 指南

如果你在电脑上部署了支持 OpenAI `/v1/audio/speech` 协议的 **CosyVoice 3**（或其他本地 TTS 服务，如 Fish Speech / GPT-SoVITS OpenAI Wrapper），可按以下步骤让手机上的 AIpet 直接调用电脑语音合成：

### 1. 确保电脑端服务监听局域网或虚拟局域网地址
- 启动电脑端 CosyVoice OpenAI API 服务时，请将监听地址设为 `0.0.0.0`（不要只绑定 `127.0.0.1`），例如监听 `0.0.0.0:9880`。
- 在 Windows 防火墙中放行对应端口（例如 TCP `9880`）的入站连接。

### 2. 获取电脑地址（二选一）
- **同一 Wi-Fi 局域网**：在电脑终端运行 `ipconfig`（Windows）或 `ifconfig`（macOS/Linux）查看局域网 IPv4，例如 `192.168.1.100`。
- **跨网络远程访问（推荐 Tailscale）**：电脑与手机均登录同一 Tailscale 账号，直接使用电脑的 Tailscale IP（如 `100.x.y.z`）或 MagicDNS 域名。

### 3. 在 AIpet「语音」页中配置
1. 顶部引擎切换为 **「OpenAI 兼容 API」**。
2. **Base URL**：填写 `http://192.168.1.100:9880`（或你的 Tailscale IP + 端口）；App 会自动补全为 `http://192.168.1.100:9880/v1/audio/speech`，输入框下方可实时确认最终请求地址。若你的服务端路径不含 `/v1`，可在完整 URL 末尾加上 `#` 强制原样直连。
3. **API Key**：本地免密部署直接**留空**即可（留空时不会发送 `Authorization` 请求头）。
4. 点击 **「获取模型」** 与 **「获取音色」** 自动拉取本地模型和角色列表（也可以直接手动输入）。
5. **返回格式**推荐保持默认 `WAV`（延迟最低）；**情绪指令模板 `instructions`** 可填写如 `请用{emotion}的语气自然说出这句话`（若服务端不支持该字段，遇到 HTTP 400/422 会自动降级去掉并重试）。
6. 首次在本地切换 `[微调]` 模型加载可能需要较长时间，AIpet 已将 TTS 读取超时设为 **120 秒**，耐心等待首次加载完成后后续即秒级响应。
7. 点击 **「保存当前」**（或 **「另存为」** 如“家里电脑 CosyVoice”），然后点击底部的 **「测试发声并冒泡」** 即可验收！

---

## 开源协议

本项目基于 **GNU General Public License v3.0 (GPLv3)** 协议开源，详见根目录 [LICENSE](./LICENSE) 文件。
