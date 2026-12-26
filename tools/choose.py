"""File-picker front end for the local animation helper. Does not install or download anything."""
import hashlib
from pathlib import Path
import sys
from tkinter import Tk, filedialog, messagebox


def paths(video, subtitle, home):
    # Separate projects when the input files or their versions change.
    fingerprint = hashlib.sha256()
    for item in (video, subtitle):
        if item:
            st=item.stat()
            fingerprint.update(str((str(item.resolve()),st.st_size,st.st_mtime_ns)).encode("utf-8"))
    return home/'jobs'/fingerprint.hexdigest()[:18]


def dialog(model_dir, cache_dir, first=None):
    import prepare
    root=Tk()
    root.withdraw()
    try:
        chosen=first or filedialog.askopenfilename(title="选择本地动画视频",
                filetypes=[("视频","*.mkv *.mp4 *.mov *.webm"),("所有文件","*.*")])
        if not chosen:
            return 0
        video=Path(chosen)
        if not video.is_file():
            raise ValueError("找不到视频")
        sibling=video.with_suffix('.ass')
        if sibling.is_file():
            choice=messagebox.askyesnocancel("字幕来源","发现同名 ASS。用它制作气泡字幕吗？\n选“否”可另外指定字幕。")
            if choice is None:
                return 0
        else:
            choice=False
        if choice:
            subs=sibling
        else:
            external=messagebox.askyesnocancel("字幕来源","是否选择外部 ASS？\n选“否”尝试视频的第一条内封文字轨。")
            if external is None:
                return 0
            sub_path=filedialog.askopenfilename(title="选择 ASS 或 SSA",initialdir=video.parent,
                    filetypes=[("字幕","*.ass *.ssa")]) if external else None
            if external and not sub_path:
                return 0
            subs=Path(sub_path) if sub_path else None
        output=filedialog.asksaveasfilename(title="把气泡工程保存到新文件",
                initialfile=video.stem+".manying.json",initialdir=video.parent,
                filetypes=[("漫映工程","*.json")],defaultextension=".json")
        if not output:
            return 0
        if Path(output).exists():
            raise ValueError("已保留原有文件。请重新选择其他输出文件名。")
        thorough=messagebox.askyesnocancel("外观复核",
                "增加一次跨镜头角色外观检查吗？\n选“是”更慢，适合动画人物反复出场的片段。选“否”只做逐帧定位和声音分组。\n\n请保持命令行打开。本地模型会产生候选，需要在手机上核对。")
        if thorough is None:
            return 0
        from argparse import Namespace
        args=Namespace(video=video,output=Path(output),ass=subs,track=0,models=model_dir,
                       cache=paths(video,subs,cache_dir),threads=3,visual_only=False,
                       check_appearance=thorough,hints=None)
        prepare.run(args)
        messagebox.showinfo("漫映","完成。把生成的 JSON 和视频一起传到手机。打开漫映后长按文件，同时选择这两份。")
        return 0
    except Exception as error:
        print(type(error).__name__,str(error),file=sys.stderr)
        messagebox.showerror("本次未完成",str(error)[:380])
        return 1
    finally:
        root.destroy()


if __name__=="__main__":
    if len(sys.argv) not in (3,4):
        sys.exit("python choose.py <model-directory> <cache-directory> [video-file]")
    raise SystemExit(dialog(Path(sys.argv[1]),Path(sys.argv[2]),sys.argv[3] if len(sys.argv)>3 else None))
