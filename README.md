# YUMI MUSIC · Android 2.10.27

> 当前版本 **2.10.27** · [下载 APK](https://github.com/z915088581/yumi-music-android/releases/tag/v2.10.27)

<p align="center">
  <img src="docs/preview/home.png" width="235" alt="首页" />
  <img src="docs/preview/player.png" width="235" alt="大播放页" />
  <img src="docs/preview/search.png" width="235" alt="搜索" />
</p>

<p align="center">
  <img src="docs/preview/notifications.png" width="760" alt="通知栏播放器三种样式" />
</p>

> 预览图按当前 Compose 主题与真实排版 1:1 绘制，用于展示界面结构；实际字体、玻璃折射与封面会因设备与歌曲不同。

## 2.10.27 合并 PR #5 / #6（2026-12-14）

- **PR #6 播放稳定性**：修复快速切换歌单串歌；短音频结束后正确重试，不再误判为试听；下载改用 `AudioTransfer` 统一校验，拒绝只返回部分内容的响应（不再把曲长或码率当成文件大小）
- **PR #5 Android 7.0 适配**：`minSdk` 降到 24，Android 7–9 下载写入应用音乐目录，Android 10+ 仍走 MediaStore；窗口主题按 `values-v27` / `values-v28` 分级，旧系统不再引用新属性
- **音频焦点修正**：仅在实际播放时申请焦点，打开应用或恢复暂停不再打断其他音源；车机 `RemoteControlClient` 注册失败不再连带取消媒体会话
- **APK 体积变化**：`minSdk 24` 后 dex 改为压缩存储，安装包从 81.3 MB 降到 43.9 MB，功能不变

## 2.10.26 维护更新（2026-12-14）

- 基于 `main` 最新代码重新拉起并打包，版本号前移，方便覆盖安装与在线更新
- 功能与 2.10.25 一致；本轮主要校验开源仓完整构建链与发布资产

## 2.10.25 更新（2026-12-14）

- **通知大卡样式修正**：取消灰色圆底按钮，上一首 / 播放 / 下一首 / 队列 / 收藏改为无底图标；第五键恢复实心或空心爱心，不再出现方框
- **全列表歌曲定位**：首页「最近听过」、搜索结果、收藏 / 下载 / 最近、歌单详情、播放队列统一加入纯图标定位按钮，点击直接滚到当前播放歌曲，不显示文字
- **悬浮播放器补齐控制**：保留封面 / 标题 / 播放键，新增上一曲与实心爱心收藏；首页、歌单详情、全屏歌词页同步生效
- **导入歌单删除方式调整**：移除长按删除，改为歌曲右侧垃圾桶按钮，避免与长按操作冲突
- **稳定性**：通知大卡继续只使用 RemoteViews 支持的布局类，修复 `HEART_OUTLINE` 图标索引导致的方框问题

完整说明见 [docs/RELEASE-2.10.25.md](docs/RELEASE-2.10.25.md)。

## 2.10 更新

- **歌曲下载**：长按歌曲或大播放页右上角下载键，Android 10+ 保存到系统音乐库 `Music/YUMI`；Android 7–9 保存到应用专属音乐目录；我的页新增「下载」分区，支持进度、全部播放、删除与占用统计
- **大播放页重排**：下载键移到右上角最外侧，播放控制行不再拥挤；下载中显示环形进度，完成后点亮对勾
- **通知栏播放器三套外观**：通透玻璃 / 黑胶夜场 / 极简胶囊，在「设置 → 通知栏播放器」里切换，立即重建通知
- **搜索键盘遮挡修复**：键盘弹出时自动收起标题与音源栏，结果列表同步让出底部 dock 留白
- **下载不需要全盘访问权限**：旧下载保留原有位置，应用不会在启动时自动搬运或删除文件

多平台官方音源播放器。**后端架构原样保留，前端 UI 与交互整体重写**。

- 原生 Android，最低安装版本 **Android 7.0（API 24）**，targetSdk 35
- 前端：**Jetpack Compose + Material 3**，自研 *Afterglow / 余烬* 设计系统，可选 **Liquid Glass / 液态玻璃** 材质
- 后端：`SourceHub` / `Api` / `Http` / `MusicService` / `store` 全部沿用 1.x，未引入任何第三方灰色音源
- 自适应：手机竖屏用底部导航 + 悬浮迷你播放器；车机 / 平板横屏自动切换侧边导航 + 双栏播放页

## 2.0 重写了什么

| 层次 | 1.x | 2.0 |
| --- | --- | --- |
| 界面框架 | 单文件 `MainActivity`（2.6 万行）+ 手写 View | Compose 声明式 UI，按页面拆分 |
| 设计语言 | 酷我车载深色 + 青绿强调 | Afterglow 深色 / 纸感浅色双主题，Instrument Serif + Manrope |
| 导航 | 顶部 Tab + 侧栏 | 手机底部导航 / 车机侧边导航，自适应断点 |
| 播放页 | 全屏 Overlay + 旋转封面 | 黑胶唱片、逐行滚动歌词、队列 BottomSheet |
| 收藏 / 歌单 | 长按弹窗 | 统一 SongActionSheet，长按任意歌曲即可加入歌单 |
| 动效 | View 动画 | Compose 转场、列表增删动画、唱片匀速旋转、氛围光晕 |
| 兼容性 | minSdk 17 / targetSdk 24 | minSdk 24 / targetSdk 35，按系统版本处理媒体服务与存储 |

旧界面文件仍保留在仓库中（作为内部历史入口），但启动器、通知栏入口、开机自启全部指向新的 `app.YumiActivity`。

## 紧凑布局（2.4.1，来自 PR #2）

- 底部导航只保留「聆听 / 唱片架 / 调音台」三个入口，搜索从首页顶部药丸进入，导航栏高度 66→60dp
- 首页标题、Hero 卡、歌曲卡、迷你播放器、区块标题整体收紧 12–18%，竖屏一屏能看到更多内容
- 新增 GitHub Actions 发布流程（`.github/workflows/android-release.yml`）：推送 main 构建 APK 存档，手动触发可发 Release

## 播放页材质重做（2.9）

2.8.2 把背景做好了，但播放页的主角还是一块跟随主题变白的实心圆盘。2.9 重做黑胶与光：

- 唱片本体固定为深色黑胶（#4A423A→#0B0A09 径向渐变），不再在浅色主题下变成白盘
- 盘心透出封面主色，外圈留 0.05 白细纹与上冷下暖的扫光边
- 封面外套一圈 `liquidGlass` 玻璃环 + 24dp 投影，封面像嵌在玻璃里旋转
- 页面背景加两团封面主色/余烬色光晕，磨砂景有明暗层次，玻璃面板折射得到颜色
- 顶部「降噪/官方音源」与底部 Transport 保持玻璃，页面不再是纯磨砂色块

### 背景修正（2.8.1）

2.8 把详情页和播放页整页做成透明，结果上一层的首页直接透了出来，出现双曝光。
2.8.1 改成「每页自己的 backdrop」：

- 播放页、收藏/歌单详情页的根容器恢复不透明底色，不再透出下层页面
- 封面虚化 + 渐变单独包进 `layerBackdrop`，页面里的玻璃面板折射的是**本页自己的背景**
- 其余页面的玻璃仍用手势所在页面的 backdrop，不再串页

2.8.2 再把两页的背景做成真正的「磨砂景」：封面放大 1.15–1.18×、饱和 +40%–45%、46–48dp 真虚化，
遮罩从 55%–98% 降到 18%–88%，底色饱和透上来，页内玻璃面板的 blur/lens 才有东西可折射。

## 全表面玻璃（2.8）

2.7 只把大面板透明了，细节仍是实色小块。2.8 把漏掉的地方全部补上，玻璃不再只出现在卡片上：

- 首页搜索药丸、搜索历史标签、未选中的胶囊按钮改走 `yumiPanel`
- 调音台「外观 / 液态玻璃」内层行、右侧「切换」小胶囊、歌单弹层的新建输入框
- 收藏/歌单详情页：整页背景在玻璃模式下透明（只留 8%–55% 的封面渐变），返回圆钮与「随机一首」玻璃化
- 播放队列 `ModalBottomSheet` 容器透明，队列内容自己是一块 28dp 玻璃面板
- 所有 `ModalBottomSheet` 的 `containerColor` 在玻璃模式下都是 `Color.Transparent`，由内容面板提供材质

## 透明毛玻璃（2.7）

2.6 虽然接了库，面板上还压着 2.4 时代留下的白色填充和镜面高光，看起来仍像一块灰玻璃。
2.7 把「材质」和「玻璃」分开：面板只保留一层几乎不可见的薄雾（深色 1%–4%、浅色 6%–16% 白），
其余全部交给背后的封面虚化与折射。

- 去掉 4.5/6.5dp 透镜带、2.5dp 底沿反射和大面积左上柔光，只留 1px 外沿高光 + 1px 色散细边
- 环境色从 30%–38% 降到 10%–14%，不再把封面颜色涂成一块
- Ambient 的黑/白遮罩同步减淡（深色 16%→44%，浅色 34%→62%），封面真正透到玻璃后面
- 下缘保留 10%–14% 暗侧，保证白字在亮封面上仍能读

## 真·折射玻璃（2.5 → 2.6）

2.5 先自己写了一套 AGSL 折射；2.6 按需求直接接入 [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)
的 **Backdrop** 引擎（`io.github.kyant0:backdrop:1.0.0`，Apache-2.0），不再维护自研着色器。

| 环节 | 实现 |
| --- | --- |
| 背景 | `AmbientBackdrop` 的虚化封面 + 遮罩挂 `Modifier.layerBackdrop()`，录进整屏 GraphicsLayer |
| 面板 | `Modifier.drawPlainBackdrop(backdrop, shape, effects)`，库自己处理坐标平移、圆角裁切、离屏层 |
| 效果链 | `blur(4/7dp)` → `lens(26/20dp, 34/26dp, depthEffect, chromaticAberration)`，先雾化再折射 |
| 色散 | 通透档开 `chromaticAberration`，边缘出现 iOS 的彩色细边；磨砂档只留折射，更安静 |
| 兼容 | RuntimeShader 需 Android 13（API 33），低版本库自动跳过 lens；模糊仍走 API 31+ RenderEffect |
| 依赖升级 | 库要求 Kotlin 2.2 / Compose 1.9.4：Kotlin 2.0.21→2.2.21，Compose BOM 2024.10→2025.11 |

## 液态玻璃主题（2.1 新增）

2.1 在 Afterglow 之上加了一层可开关的 **Liquid Glass** 材质，不是简单把面板调成半透明：

| 做法 | 实现 |
| --- | --- |
| 厚度 | 外 1px 亮边 + 内 1px 暗边 + 下缘内阴影，玻璃有实体感 |
| 折射 | 上缘偏冷、下缘偏暖的色散描边，模拟白光穿过玻璃分离 |
| 镜面 | 左上柔光团 + 顶部窄亮带，全应用共用同一束光 |
| 环境色 | 面板从当前封面色相吸色，切歌时玻璃颜色跟着换 |
| 流动光带 | 7.2 秒周期、低透明度的斜向高光（仅主要面板） |
| 磨砂颗粒 | 面板内手工颗粒，玻璃表面是雾面而不是塑料光面 |
| 双档质感 | **磨砂**：重填充 + 密颗粒 + 26dp 虚化；**通透**：弱填充 + 强镜面/色散 + 10dp 轻虚化 + 流动光带 |
| 背景 | Android 12+ 把**当前封面**放大 1.25×、饱和 +60%、25dp 真虚化后铺满整屏，玻璃后面是真正的「景」；再压深/浅渐变遮罩保证文字对比。10/11 或无封面时退化为四团浓环境色 |
| 强度（2.4） | 填充、环境色、镜面、色散全面加倍；新增 4.5/6.5dp 透镜带与 2.5dp 底沿反射，边缘不再是一根细线而是有厚度的玻璃断面 |

### 触感（2.2 新增）

全局点击反馈改成 iOS 式弹簧：按下控件内缩（0.96 左右）、玻璃表面泛白，松开阻尼 0.62 回弹，没有 Material 水波纹。
覆盖：底部导航、侧栏、所有卡片、歌曲行（含长按）、播放/暂停/上下曲、收藏、模式、队列、返回、搜索清空、
歌单删除、调音台开关、药丸按钮、图标按钮。系统开启「动画时长 0」时自动退化为静态，不耗性能。

2.4 把「太保守」的灰卡片彻底换掉：深色磨砂面板底色只有 7% 白，主要靠背后的虚化封面透上来；通透档低到 1.4%，接近 iOS 的 clear glass。

质感档位在 **调音台 → 液态玻璃 → 磨砂 / 通透**，写入 `glass_style`，重启保留；
通透档才会跑流动光带，磨砂档更省电。

开关在 **调音台 → 液态玻璃**，状态写入 `SkinStore.glass_bg`，重启保留；关闭后完全回到原来的实色面板。
代码集中在 `design/Glass.kt`，面板统一走 `Modifier.yumiPanel(...)`，页面不需要感知当前是不是玻璃。

## 界面结构

```
app/src/main/java/yumi/music/
  app/
    YumiActivity.kt          唯一启动入口：边到边、通知权限、主题壳、启动过场
    YumiApp.kt               自适应外壳：侧边栏 / 底部导航 / 迷你播放器 / 全局歌单弹层
    YumiViewModel.kt         页面状态 + 播放意图，唯一的状态聚合点
    data/
      MusicRepository.kt     前端 ↔ 后端唯一入口（线程调度 / 收藏 / 歌单 / 音源 / 音质）
      Models.kt
    playback/
      PlayerController.kt    绑定 MusicService，把 getter 收敛为 StateFlow
    design/
      Theme.kt               色板、字体、形状、深/浅主题
      Ambient.kt             光晕、颗粒、唱片质感（玻璃模式下做虚化环境色）
      Glass.kt               液态玻璃材质：厚度 / 色散 / 镜面 / 环境色 / 磨砂颗粒 / 流动光带
      Motion.kt              弹簧触感：按压缩放、玻璃泛光、长按、降低动效适配
    ui/
      components/            CoverArt / SongRow / MiniPlayer / 通用控件
      screens/               Home / Search / Library / CollectionDetail / Player / Studio
  SourceHub.java             五源搜索 / 取流 / 歌词 / 跨源回退（未改）
  Api.java                   业务门面（未改）
  Http.java                  无依赖 HTTP/TLS（未改）
  MusicService.java          播放内核 / 通知 / 媒体键（仅入口与可见性适配）
  store/                     收藏、歌单、最近播放、播放状态（未改）
```

## 五个官方音源

| 音源 | 搜索 | 播放 | 歌词 | 说明 |
| --- | --- | --- | --- | --- |
| 网易云音乐 | ✅ | ✅ | ✅ | 官方 `cloudsearch` / `player/url` / `lyric` |
| 酷狗音乐 | ✅ | ✅ | ✅ | `song_search_v2` + 移动端 `getSongInfo` + `krcs` 歌词 |
| 酷我音乐 | ✅ | ✅ | ⚠️ | 老版公开搜索 + `anti.s`；歌词接口不稳定时显示“纯音乐，请欣赏” |
| QQ 音乐 | ✅ | ✅ | ✅ | `search_for_qq_cp` + `musicu.fcg` vkey + `fcg_query_lyric` |
| 汽水音乐 | ⚠️ | ⚠️ | ✅ | 粘贴分享链接 / `track_id` 解析；播放为官方试听流 |

> VIP / 付费曲目在原平台不可播放时，会按歌名 + 歌手匹配其他官方平台的免费版本；全部不可用则明确提示，不切灰色源。

## 构建

要求：

- JDK 17
- Android SDK Platform 35、Build-Tools 35.0.0
- Gradle 8.9+（仓库 wrapper 指向 8.9）

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

仓库默认使用 debug 签名，方便直接安装；正式发布请替换 `app/build.gradle` 里的 signingConfig。

## 自填接口

主界面「调音台」可切换音源；自填网关协议仍见 [docs/API.md](docs/API.md)，任何实现 `/api/search`、`/api/play`、`/api/lyric` 的服务都能接入。2.0 为方便局域网 http 网关，`usesCleartextTraffic` 保持开启。

## 兼容性说明（Android 7.0+）

- `MusicService` 声明 `foregroundServiceType="mediaPlayback"`，并申请 `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- Android 13+ 首次启动请求 `POST_NOTIFICATIONS`；拒绝只影响媒体通知，不影响播放
- 媒体权限改为 `READ_MEDIA_AUDIO`（Android 13+），旧系统回落到 `READ_EXTERNAL_STORAGE`
- 低版本系统以不依赖实时模糊的半透明背景显示界面
- Android 7–9 的新下载只供本应用管理，可在「我的 → 下载」访问；Android 10+ 的新下载可从系统音乐目录访问
- 真机验收应分别测试 Android 7.0、Android 9 车机和 Android 12+：首次启动、在线播放、后台/通知栏控件、下载后离线播放、应用重启后旧下载仍可使用

## 免责声明

本项目仅用于个人学习与技术研究，音乐版权归各平台与版权方所有。请勿用于商业分发；请支持正版音乐。平台接口可能随策略调整，项目不保证长期可用。

## License

[MIT](LICENSE)
