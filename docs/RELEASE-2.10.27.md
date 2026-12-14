# YUMI MUSIC 2.10.27

发布日期：2026-12-14

本版合并两个社区 PR，功能基线仍是 2.10.25。

## PR #6 · 播放稳定性

- 快速切换歌单／连续点播时，旧请求的线程会读到新歌的 token、链接或缓存路径，导致串歌。现在调度前捕获来源，切歌时中断旧线程并作废旧请求。
- 短音频播完不再被当成"试听片段"回退重试；`TrackEnd` 统一判定重播、重试与失败，二次仍提前结束的曲目标记失败，避免单曲循环绕回。
- 下载与播放共用 `AudioTransfer`：校验 HTTP 状态、`Content-Type`、`Content-Range`，只接受完整长度；部分内容直接判失败，不再把曲长或码率误当文件大小。
- 新增 `AudioTransferTest`、`LatestRequestTest` 两组单元测试。

## PR #5 · Android 7.0（API 24）适配

- `minSdk` 29 → 24，编译与 targetSdk 仍为 35，新系统 API 全部分版本使用。
- Android 7–9 没有分区存储，下载写入应用外部音乐目录；Android 10+ 保持 MediaStore。
- 窗口主题拆到 `values-v27` / `values-v28`，旧系统不解析 `windowLightNavigationBar` 等新属性。
- 音频焦点改为播放时才申请；`AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` 由播放器自行压低音量（Android 7 无系统自动 duck）。
- 车机 `RemoteControlClient` 注册包在 `RuntimeException` 保护里，失败不影响媒体会话与焦点。

## 冲突处理

`MusicService.onSongEnd` 与 `SongDownloadManager` 五处冲突按"保留 2.10.25 的通知／根目录写入逻辑 + 引入 PR 的新判定与旧系统分支"合并；`SongDownloadManager` 补回 `openRead`、`uniqueRootFile` 与 `Intent` / `Settings` / `SharedPreferences` 导入。

## 构建

```bash
./gradlew assembleRelease
```

minSdk 24，targetSdk 35。dex 改为压缩存储，APK 约 43.9 MB。
