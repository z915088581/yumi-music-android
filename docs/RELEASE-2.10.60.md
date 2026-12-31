# YUMI MUSIC Android 2.10.60

发布日期：2026-12-31

## 更新内容

1. 修复音效处理器输出缓冲串音（重复片段/破音）：
   - media3 `BaseAudioProcessor.replaceOutputBuffer(size)` 在复用容量足够的旧缓冲时只 `clear()`，不会把 limit 收窄到 `size`；
   - `asShortBuffer()` 是独立视图，`put(pcm)` 不会移动原 ByteBuffer 的 position；
   - 旧实现因此会在本次解码块比历史最大块短时，多输出一段残留旧 PCM，表现为片段重复、杂音、破音；
   - 现在写入后显式 `out.position(0); out.limit(bytes);`，输出长度严格等于本次输入帧数。
2. 播放器队列入口兜底去重：
   - `PlayerController.play()` 与 `setQueue()` 统一走 `SongKey.dedupe`，并按点击歌曲定位去重后的下标；
   - 覆盖 MIYO「在听」、通知栏/桌面快捷播放入口。
3. 保留 2.10.59 的前瞻限幅平滑下压、软削波渐近 ceiling 与全列表跨源去重增强。

## 构建信息

- versionName: 2.10.60
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.60-android.apk
