"""Optional desktop companion for local video + ASS. No network communication or in-place edits."""
from __future__ import annotations
from pathlib import Path
import argparse
import hashlib
import subprocess
import sys
import imageio_ffmpeg
import numpy as np

from arrange import prepare
from vision import detect, video_id, FACE_DIGEST
from voices import features, file_id, VOICE_DIGEST, parse_ass


def extract(video: Path, target: Path, index: int):
    """Convert a selected text subtitle stream to a private ASS sidecar."""
    if index<0:
        raise ValueError("The subtitle stream index cannot be negative")
    result = subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(),"-nostdin","-hide_banner","-loglevel","error",
                             "-i",str(video),"-map",f"0:s:{index}","-c:s","ass","-f","ass","pipe:1"],
                            stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if result.returncode!=0 or not result.stdout or len(result.stdout)>8*1024*1024:
        raise ValueError("未找到可读取的文字字幕轨，请指定配套 ASS 文件。图片字幕和压制进画面的硬字幕需要另行制作文字稿。")
    if target.exists():
        if target.read_bytes()!=result.stdout:
            raise ValueError("临时字幕版本不同，请使用新的缓存目录。")
    else:
        with target.open("xb") as f:
            f.write(result.stdout)


def require_model(model: Path, digest: str):
    if not model.is_file() or hashlib.sha256(model.read_bytes()).hexdigest()!=digest:
        raise ValueError(f"模型缺失或校验不符：{model.name}。请参照 tools/README.md 核对模型版本。")


def verified(cache, expected):
    if not cache.exists():
        return False
    with np.load(cache, allow_pickle=False) as c:
        if any(str(c[name])!=value for name,value in expected.items()):
            raise ValueError(f"{cache.name} 与输入或模型不一致，请另选缓存目录。")
    print("复用已验证缓存",cache.name,flush=True)
    return True


def run(a):
    if not a.video.is_file():
        raise ValueError("找不到视频文件。")
    if a.output.exists():
        raise ValueError("输出文件已经存在，请换一个文件名以保留原有编辑。")
    if not a.output.name.lower().endswith(".json"):
        raise ValueError("输出文件名必须以 .json 结尾。")
    if a.ass is not None and not a.ass.is_file():
        raise ValueError("找不到 ASS 字幕文件。")
    a.output.parent.mkdir(parents=True,exist_ok=True)
    a.cache.mkdir(parents=True,exist_ok=True)
    print("核对输入文件…",flush=True)
    identity=video_id(a.video)
    if a.ass is None:
        a.ass=a.cache/f"embedded-{a.track}.ass"
        extract(a.video,a.ass,a.track)
    lines=parse_ass(a.ass)
    print(f"已读入 {len(lines)} 条事件，其中 {sum(not l['kind'] for l in lines)} 条对白。",flush=True)
    face=a.cache/'faces512.npz'
    voice=None if a.visual_only else a.cache/'voices-v2.npz'
    if not verified(face,{'video':identity,'model':FACE_DIGEST}):
        model=a.models/'anime-face.onnx'
        require_model(model, FACE_DIGEST)
        print("逐帧检测动画人物和镜头变化…",flush=True)
        detect(a.video,model,face,512,a.threads)
    if voice is not None and not verified(voice,{'video':identity,'model':VOICE_DIGEST,'subs':file_id(a.ass),'windowing':'exclusive-v2'}):
        model=a.models/'speaker.onnx'
        require_model(model,VOICE_DIGEST)
        print("按声线相似度分组…",flush=True)
        try:
            features(a.video,a.ass,model,voice)
        except subprocess.CalledProcessError:
            print("音频无法解码或没有音轨。跳过声音建议，保留字幕信息和视觉分析。",flush=True)
            voice=None
    appearance=None
    if a.check_appearance:
        from appearance import CCIP_DIGEST, characterize, NoStableFaces
        appearance=a.cache/'appearance.npz'
        if not verified(appearance,{'video':identity,'vision':FACE_DIGEST,'model':CCIP_DIGEST}):
            model=a.models/'anime-similar.onnx'
            require_model(model,CCIP_DIGEST)
            print("核对跨镜头的动画角色特征…",flush=True)
            with np.load(face,allow_pickle=False) as f:
                if not len(f['boxes']):
                    print("未检出动画人物。保留无尾气泡。",flush=True)
                    appearance=None
            if appearance is not None:
                try:
                    characterize(a.video,face,model,appearance)
                except NoStableFaces:
                    print("没有稳定脸部轨迹。跳过外观复核，保留原有的角色与台词。",flush=True)
                    appearance=None
    prepare(a.video,a.ass,face,voice,a.output,a.hints,appearance)
    print("完成。把视频与生成的 JSON 一起复制到手机，在漫映中同时选中。",flush=True)


def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("video",type=Path)
    ap.add_argument("output",type=Path)
    ap.add_argument("--ass",type=Path,help="ASS 文件；省略时尝试从视频读取内封文字字幕")
    ap.add_argument("--track",type=int,default=0,help="内封字幕序号，从 0 开始")
    ap.add_argument("--models",type=Path,required=True)
    ap.add_argument("--cache",type=Path,required=True,help="每部片单独使用一个本地缓存目录")
    ap.add_argument("--hints",type=Path,help="校对过的角色候选表，按 ASS 版本校验")
    ap.add_argument("--visual-only",action="store_true",help="不使用声音分组")
    ap.add_argument("--check-appearance",action="store_true",help="用 CCIP 核对动画人物外观，需另外准备模型")
    ap.add_argument("--threads",type=int,choices=range(1,9),default=3)
    args=ap.parse_args()
    try:
        run(args)
    except (OSError,ValueError,KeyError,RuntimeError,subprocess.CalledProcessError) as e:
        print("未完成：",e,file=sys.stderr)
        return 1
    return 0


if __name__=='__main__':
    raise SystemExit(main())
