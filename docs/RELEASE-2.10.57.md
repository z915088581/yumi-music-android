# YUMI MUSIC Android 2.10.57

发布日期：2026-12-31

## 更新内容

1. 检测更新优先读取 YUMI 更新清单（json.extendsclass / 备用域名并发），约 1 秒拿到最新版本、更新说明与高速安装包地址；两个清单都失败时才回退 GitHub API 与 GitHub 镜像页面。
2. 下载更新包时：
   - 清单给的是高速 CDN 直链时直接开始 4 路 Range 分段下载，不再执行 GitHub 镜像 96KB 测速，减少等待；
   - CDN 下载失败自动回退到 GitHub Release 与现有镜像列表（仍按实测速度排序）；
   - 保留断点续传、完整性检查、包名与签名校验。
3. 在线更新卡片文案同步改为「优先从 YUMI 更新源检测，高速 CDN 下载」。
4. 保留 2.10.56 VIP 优先洛雪 / 非 VIP 优先官方与 2.10.55 洛雪音乐源接入。

## 构建信息

- versionName: 2.10.57
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.57-android.apk
