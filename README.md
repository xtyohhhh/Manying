# 漫映 · Manying

为本地视频制作和播放漫画式对白字幕的 Android 应用。

项目正从播放器、字幕时间轴和气泡布局三个部分开始开发。角色身份和镜头内的位置分别记录。位置不明确时使用没有指向的字幕，避免将画外音指给听众。

## 工程

- Android 8.0 及以上，Java，Android SDK 37。
- `app/` 是独立应用。媒体和用户字幕保存在设备端，仓库不收录用户影片、对白或分析结果。
- 使用 AndroidX Media3 ExoPlayer 1.9.3 播放本地媒体，使用 JUnit 4.13.2 运行单元测试。

## 设计参考

[SpeechBubbleSubtitles](https://github.com/JosselinSomervilleRoberts/SpeechBubbleSubtitles) 和 [Speaker-following Video Subtitles](https://arxiv.org/abs/1407.5145) 提供研究背景。这里独立实现 Android 交互、字幕解析和排版，未复制这些项目的源码。
