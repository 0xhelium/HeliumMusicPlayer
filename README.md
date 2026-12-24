# Helium Music Player

基于 **Kotlin + Jetpack Compose + Salt UI + AndroidX Media3 + Room** 构建的现代 Android 音乐播放器，原生统一支持**本地音乐库**与 **Navidrome（OpenSubsonic）/ Jellyfin / WebDAV** 远程音乐。

## 核心特性（v0.2.0）

- **Salt UI 多主题与视觉体验**
  - 支持 **4 种明暗模式**（跟随系统 / 浅色 / 深色 / 纯黑 OLED）与 **6 套主题配色**（氦蓝 / 椒盐青 / 樱绯粉 / 琥珀金 / 暮紫 / 森绿）实时切换。
  - 播放页支持 **Palette 动态封面取色流光背景**、点击切换**双语同步歌词**、歌词时间轴微调（±0.5s）、迷你播控栏左右滑切歌 / 上滑展开、全屏页下滑收起、歌手 A–Z 快速索引。
- **统一多源架构（`MusicSource`）**
  - **Navidrome / OpenSubsonic**：支持多服务器、MD5 Token+Salt 认证、**公网 + 局域网双地址自动切换**、**Wi-Fi / 移动网络分策略音质转码**、在线歌单完整读写（新建/添加/移除/重命名/删除）、收藏同步、ReplayGain 音量均衡、OpenSubsonic 双语同步歌词与 Scrobble。
  - **Jellyfin**：支持账号鉴权、曲库/专辑/歌手/歌单浏览、收藏、歌词与直连/转码流媒体。
  - **WebDAV**：支持 `PROPFIND` 目录扫描、HTTP Basic 鉴权、自动识别封面图与同目录 `.lrc`。
  - **本地音乐**：Android `MediaStore` 扫描、Room 持久化本地收藏、支持同目录 `.lrc` 及 **FLAC Vorbis Comment / MP3 ID3v2 USLT 内嵌歌词**。
- **缓存、离线与大数据量优化**
  - **Room 本地元数据缓存 + 大曲库分页加载**：冷启动秒开曲库，弱网/断网也可浏览已缓存内容。
  - **Media3 `SimpleCache` 边听边缓存**（512MB–4GB 可调）+ **单曲/专辑/歌单离线下载管理**。
- **Media3 播放与系统集成**
  - `MediaLibraryService` 原生支持 **Android Auto 车载浏览**、后台媒体通知栏控制、队列持久化与排序编辑、**多段均衡器（Equalizer）**、**睡眠定时器**、**蓝牙/车载歌词推送**、**桌面小组件（AppWidget）** 与音频规格详情弹窗。

## 构建与测试

环境要求：JDK 17+，Android SDK 36。

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
```

产物路径：`app/build/outputs/apk/debug/app-debug.apk`。
