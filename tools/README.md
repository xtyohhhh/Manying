# 漫映的电脑端助手

这部分只在制作新片的动画人物定位建议时使用。安卓端可独立播放、读字幕、编辑和保存。制作助手仅处理本地文件，默认不联网，不把识别模型编入 APK。

## 适用范围

- 面向二维动画。动漫脸检测器用于构造画面上的候选区域。不要将其当作真人识别器。实拍、强透视、背身、动物角色、小脸、字幕错轴和画外音都可能没有指向。
- 输入本地视频和 ASS，或者带独立文本轨的 MKV。支持对内封文字轨做桌面提取。压在画面像素里的硬字幕、PGS 等图片字幕需要另外提供文字稿。
- 输出包含台词的 `*.manying.json`。导入手机时把这份工程与同版本视频一起选中。生成的是候选位置，需在播放器中复核。声线分组会因情绪、背景音或对白重叠而合并或拆分人物。

## 环境

在 Python 3.11 的独立环境中按 [requirements.txt](requirements.txt) 配置。安装时选择平台对应、相互兼容的 PyTorch 和 torchaudio。只做视觉分析时可省略这两项。`choose.py` 使用标准库 Tk 提供文件对话框。Python、模型和桌面依赖均非安卓构建依赖。

通过下表中的仓库页面核对条款后，按所列固定版本获取文件并放到自己管理的模型目录。入口会检查 SHA-256。模型和个人缓存不进入 Git。

| 本地文件名 | 来源与所用文件 | 适用范围和许可标记 |
|---|---|---|
| `anime-face.onnx` | [DeepGHS，face_detect_v1.3_n/model.onnx](https://huggingface.co/deepghs/anime_face_detection/blob/784dc4c0bb692351ddcdbe6131a050b17d3025d5/face_detect_v1.3_n/model.onnx) | 动漫人脸框，模型页标注 MIT |
| `speaker.onnx` | [WeSpeaker，voxceleb_resnet34_LM.onnx](https://huggingface.co/Wespeaker/wespeaker-voxceleb-resnet34-LM/blob/f0c48c298fd835726c27956a5d617bad7115627e/voxceleb_resnet34_LM.onnx) | 声线向量，模型页标注 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)，未改权重。加 `--visual-only` 可省略 |
| `anime-similar.onnx` | [DeepGHS，CCIP CAFormer-6 feature](https://huggingface.co/deepghs/ccip_onnx/blob/eb2acdd29af1703388d3d0c04221add322bc9110/ccip-caformer-6-randaug-pruned_fp32/model_feat.onnx) | 可选的动画角色外观一致性检查，模型页标注 OpenRAIL，需遵守其使用限制 |

## 如何运行

在项目根目录里执行。示例中的 `work-media` 是独立的本地素材目录。输出文件必须尚不存在，以保护之前的手工编辑。

```powershell
python.exe -B tools/prepare.py work-media/movie.mkv work-media/movie.manying.json --ass work-media/movie.ass --models work-media/models --cache work-media/cache-01 --check-appearance
python.exe -B tools/audit.py work-media/cache-01/faces512.npz work-media/movie.manying.json
```

- 省略 `--ass` 时，FFmpeg 尝试把第一条独立字幕轨转成 ASS。可用 `--track 1` 指定第二条字幕轨，音视频流不计入字幕序号。
- 省略 `--check-appearance` 只做一次画面分析。`--threads 3` 设置检测线程数。处理长视频需等待，时间取决于片长、画面和 CPU。完成的步骤保存在缓存里，下次会校对视频及字幕指纹再复用。不同片源或字幕版本应使用不同目录。
- 有图形界面时可运行 `python.exe -B tools/choose.py work-media/models work-media/cache`。优先询问是否使用同名 ASS，随后选择一个新文件保存。
- 无稳定人脸、缺失音轨或人物不在画面中时允许无尾气泡。没有语音信息时字幕中的角色名仍有效。中途终止产生的不完整缓存需另选目录重建。
- 本地缓存含人物位置与声线数值。工程包含台词。使用有权处理的素材，勿把私人输入、导出或缓存提交到仓库。

## 可选的校对表

当原 ASS 没有角色名时，可用 `--hints` 指向一份私有 JSON，以逐句指定的角色假设替换声线标签。`sha256` 是原字幕字节的 64 位十六进制 SHA-256 小写摘要。`people` 遵循[工程格式](../docs/格式与算法.md)。`hints` 是从**解析后按开始时间稳定排序的事件编号**到角色 ID 的映射，编号从 0 开始，包含不显示的片头片尾事件。未列出的句子不猜名字。已有映射需完整提供，校对表仍以候选状态导入手机。修改字幕后旧表会被拒绝。

## 原理与核验

1. `vision.py` 按原顺序解码所有画面，在每帧推理候选框。使用亮度变化和直方图差异划分镜头，匹配相邻帧中位置、大小和颜色接近的人脸。口部附近的局部变化只是一种线索。
2. `voices.py` 排除与其他对白重叠的时段，取最长独占片段生成 80 维滤波器组特征。完整短句至少 480 ms，从重叠对白分割得到的独占片段至少 800 ms，否则不猜声线。这些是工程启发式阈值。WeSpeaker 输出声线向量，使用余弦距离与平均连接聚类。声线 A、B 等只代表相似声音，没有自动推定真实姓名。新声线缓存名为 `voices-v2.npz`，不复用旧窗口策略的数值。
3. `appearance.py` 可按连续轨迹聚合各帧的角色外观，在本片中进行一致性比较。角色参考不采用同一条轨迹自身，也不采用被分给两位说话人的轨迹。输入规格参见 [CCIP 文档](https://dghs-imgutils.deepghs.org/main/_modules/imgutils/metrics/ccip.html)。
4. `arrange.py` 写出避让框、定位点与切镜标志。相似度与运动阈值是启发式规则。置信不足时无尾，短暂漏检期间中断位置，避免将上一镜的人物带进下一镜。
5. `audit.py` 用与手机相同的时间语义逐帧检查定位坐标是否落在检测器给出的框中，有无跨检测镜头延续旧指向。使用同源检测框检查几何自洽性，无法证明身份或语义正确。位于视野边缘、尾巴被遮挡或与其他气泡冲突时，手机还可能主动不绘制尾巴。

`python.exe -B -m unittest discover -s tools -v` 运行纯逻辑检查。模型不需要随测试提交。
