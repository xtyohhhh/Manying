# 漫映 · Manying

**为本地视频制作和播放漫画式对白字幕。** 每个角色可以有自己的颜色和气泡造型。角色移动时指针跟随，画外音收起指针。定位与台词分开保存，可以只改一句的位置。

![原创示例《末班车》的车站场景](app/src/main/assets/studio/cover.webp)

## 30 秒看懂

1. 安装后点首页《末班车》。这是一段专为演示创作的无声短片，内含 10 句双语字幕。按“普通”和“气泡”比较同一画面。
2. 约 9 秒时两句对白同时出现。约 11.5 秒时两位角色交换左右位置。约 18 秒的车站广播没有指向。约 22.6 秒，一句台词跨镜头重定位。
3. 暂停，点台本右侧的铅笔，在画面上标记角色。拖动句内时间条再点一次，播放时会在两点之间过渡。换镜时勾选“切镜”。选择“此后画外”可撤掉余下时间的指向。
4. 更改角色和气泡样式后保存。右上角“影片选项”可导出漫映 JSON 或恢复内置示例。导出的工程包含台词与位置，视频仍由用户自行保管。

## 使用自己的影片

| 手头的文件 | 打开方式 |
|---|---|
| 视频和外部字幕 | 在系统文件选择器里长按多选，选一部视频和一份 ASS、SSA、SRT、WebVTT 或漫映 JSON。也可以先播放，再点台本右上方的文件按钮 |
| 自带文字轨的 MKV | 直接选中 MKV。常规未压缩的 ASS、SSA、UTF-8 文字轨会尝试导入可编辑台本，优先中文和默认轨。复杂封装可能仅由播放器呈现 |
| 需要预先定位的动画 | 先用[可选的电脑端助手](tools/README.md)生成位置建议，再将 JSON 和同版本视频一起导入手机 |

手机端独立完成播放、提取文字、排版、人工定位和保存。ASS 中的角色栏可直接建立人物。普通字幕若没有角色位置，会显示无指向气泡。识别模型只在可选的电脑端使用，首次处理需要模型和时间。候选信息以空心圆提示，可关闭或修正。已经压到画面里的硬字幕不能直接关闭。

## 构建与验证

Java 17 源码，Android 8.0（API 26）起。开发环境使用 Android SDK Platform 37、Build Tools 36.0.0、Android Gradle Plugin 9.3.0、Gradle 9.5.0。本地验证使用 Android Studio 自带的 JBR 25。首次同步需要访问官方 Maven 与 Gradle 仓库。配置 Android SDK 路径后，在项目根目录执行下列命令。

```powershell
.\gradlew.bat :app:clean :app:testDebugUnitTest :app:assembleRelease :app:lintRelease
```

生成文件为 `app/build/outputs/apk/release/app-release.apk`。课程版开启 R8 与资源压缩，使用本地 Android 调试签名以便安装测试。仓库不保存密钥。其他电脑构建的签名可能不同，替换安装前先导出需要保留的字幕工程。

在独立测试设备上可执行 `.\gradlew.bat :app:connectedDebugAndroidTest`。测试覆盖示例启动、跳转、三种字幕模式、取消编辑和本地重开。普通单元测试不依赖私有影片，未提供 `MANYING_TEST_SUBTITLES` 时跳过对应的文件集成用例。详情见 [验证和复现](docs/验证.md)。

## 代码导览

| 入口 | 负责的行为 |
|---|---|
| [MainActivity](app/src/main/java/cn/manying/player/MainActivity.java) 与 [Library](app/src/main/java/cn/manying/player/Library.java) | 文件授权、最近播放、私有存储、导入与导出 |
| [Subtitles](app/src/main/java/cn/manying/player/Subtitles.java) 与 [MatroskaText](app/src/main/java/cn/manying/player/MatroskaText.java) | 外部文字字幕、双语拆分和 MKV 内封轨 |
| [Script](app/src/main/java/cn/manying/player/Script.java) 与 [ScriptIO](app/src/main/java/cn/manying/player/ScriptIO.java) | 时间索引、插值、镜头断点、JSON 校验 |
| [PlayerScreen](app/src/main/java/cn/manying/player/PlayerScreen.java) 与 [DecoderPolicy](app/src/main/java/cn/manying/player/DecoderPolicy.java) | 本地播放、解码兼容、切换布局和台本联动 |
| [Placement](app/src/main/java/cn/manying/player/Placement.java) 与 [BubbleView](app/src/main/java/cn/manying/player/BubbleView.java) | 候选区域、遮挡代价、尾巴和样式绘制 |
| [EditorPane](app/src/main/java/cn/manying/player/EditorPane.java) | 单句校正、角色配色、撤销与确认 |

进一步阅读 [格式与算法](docs/格式与算法.md) 和 [引用及开发说明](docs/引用说明.md)。仓库只包含原创演示素材，个人影片、分析缓存与成片台词均留在本地。
