# YUMI MUSIC Android 2.10.59

发布日期：2026-12-31

## 更新内容

1. 音效破音根因修复：
   - `LookaheadLimiter` 之前采用瞬时下压，增益在 5 ms 前瞻边界上阶跃，输出波形出现硬棱，每个重拍都产生破音/爆音；改为 1 ms 指数平滑下压，5 ms 窗口内衰减到目标增益的 0.7%，再由 60 ms 释放恢复；
   - 软削减改为 `tanh` 渐近 ceiling，去掉 `/ tanh(1)` 导致 ceiling 以上仍被放大的问题，任何输入峰值都不会超过 -1 dBFS。
2. 跨源重复歌曲去重增强：
   - `SongKey` 改为歌名版本归一 + 歌手集合排序比较；兼容歌手分隔符、顺序、`feat/ft` 写法及一边只列主唱的情况；保留 Live、伴奏、Remix 版本区别；
   - 搜索结果、收藏、歌单、播放队列继续走统一去重；
   - 新增最近播放、播放状态恢复队列、下载列表去重；同曲不同音源复用下载文件；`playSong` 点击重复项按跨源身份准确定位。

## 构建信息

- versionName: 2.10.59
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.59-android.apk
