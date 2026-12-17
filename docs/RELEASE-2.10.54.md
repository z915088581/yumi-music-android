# YUMI MUSIC Android 2.10.54

发布日期：2026-12-17

## 更新内容

1. 修复注册云账号报 `IOException · HTTP 413`：
   - 原因：公开 JSON 账号桶（json.extendsclass / jsonbin）单文件上限约 100KB，现有账号根已超过上限，注册/写回整桶时被服务端拒绝；
   - 修复：手机端云账号恢复通过 YUMI 云服务 `splayer-music.pages.dev` 的 MIYO 备份帖读写账号根，与车机端、旧版共用同一账号桶；
   - MIYO 账号根读取超时提升到 12 秒，并行读取的等待上限提升到 35 秒。
2. 写入前先合并 MIYO 云端最新账号与手机号/设备码映射，避免本机先读旧 JSON 桶时覆盖另一台设备刚注册的账号。
3. 注册、登录、修改密码、找回密码都会写回 MIYO 备份帖；登录成功后自动清理旧备份帖，保持 feed 精简。
4. 保留 2.10.53 跨网络扫码授权登录车机修复。

## 构建信息

- versionName: 2.10.54
- versionCode: 999999
- minSdk 24 / targetSdk 35
- 签名证书 SHA-256: d77febfa442d7506f7232c959a3350cf6dc9d7cf2d19a17e68f2db3221072596
- APK: YUMI-MUSIC-2.10.54-android.apk
