# YUMI MUSIC Android 2.10.56

发布日期：2026-12-31

## 更新内容

1. VIP / 付费曲目优先走洛雪音源：
   - 网易云按 `fee`（VIP / 付费专辑 / 高音质 VIP）标记；
   - QQ 音乐按 `fee` / `pay` 付费标记；
   - 酷我按 `PAY` / `IS_POINT` 标记；
   - 酷狗按 `Privilege` / `PayType` / `Price` 标记；
   - 播放 VIP 曲目时直接先调用洛雪音源取链，取链失败再试官方直链。
2. 非 VIP 曲目仍优先官方直链，官方拿不到时再用洛雪音源兜底。
3. `Song.vip` 写入收藏、歌单、播放队列、最近播放、回收站与云端歌单 JSON，旧数据缺省为非 VIP。
4. 保留 2.10.55 洛雪音乐源接入与 2.10.54 云账号 HTTP 413 修复。

## 构建信息

- versionName: 2.10.56
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.56-android.apk
