# YUMI MUSIC Android 2.10.55

发布日期：2026-12-31

## 更新内容

1. 接入洛雪音乐源（`https://lx-ms.pages.dev/`）推荐的「仓库音源整合」v1.0.0：
   - 搜索仍沿用 App 内置五源；官方直链不可用时，按歌曲所属平台自动向洛雪音源内的可用上游并发取链，谁先返回可播放的 HTTPS 地址就用谁；
   - 网易云：qjqq 接口兜底；
   - 酷我：酷我手机签名接口（320k/128k）+ 星海聚合接口并发；
   - 酷狗：星海聚合接口（自动缓存服务端令牌）；
   - QQ 音乐：cyapi / 玉凤 / vkeys 多上游并发；
   - 全部失败时静默回到原有跨源回退逻辑，不影响正常播放。
2. 新逻辑集中在 `LxMusicSource.java`，仅修改 `SourceHub.play()` 的回退顺序，未改动搜索、账号、扫码与播放器内核。
3. 保留 2.10.54 云账号注册 HTTP 413 修复与 2.10.53 跨网络扫码授权修复。

## 构建信息

- versionName: 2.10.55
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.55-android.apk
