# YUMI MUSIC 2.10.25

发布日期：2026-12-14

## 更新内容

### 通知栏大卡

- 五个控制键改为无灰底图标，和歌曲封面、进度条保持同一层级。
- 第五键恢复为实心 / 空心爱心，修复 `HEART_OUTLINE` 被错误分派到 `PATHS[24]` 后显示方框的问题。
- 自定义通知布局继续只使用 `FrameLayout`、`LinearLayout`、`ImageView`、`TextView`、`ProgressBar` 等 RemoteViews 支持的类，不引入普通 `View`，避免 `BadForegroundServiceNotificationException`。

### 歌曲列表定位

以下列表均加入 32–44dp 的纯图标定位按钮，只保留 `contentDescription`，不显示文字：

- 首页「最近听过」
- 搜索结果
- 我的：收藏 / 下载 / 最近
- 歌单详情
- 播放队列

点击后通过 `LazyListState.animateScrollToItem` 滚到当前播放歌曲。

### 悬浮播放器

- `MiniPlayer` 新增上一曲、实心爱心收藏。
- 首页、歌单详情、全屏歌词页全部接入。
- 收藏状态来自当前歌曲的收藏列表，点击立即切换。

### 导入歌单删除

- 已导入的本地歌单取消长按移除。
- `SongRow` 新增右侧垃圾桶按钮，点击显式移除单曲。
- 远端歌单保留原有长按操作面板。

## 构建

```bash
./gradlew assembleRelease
```

最低 Android 10（API 29），targetSdk 35。
