"""Optional, local grouping of ASS dialogue by voice similarity. No identity lookup or cloud API."""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import re
import subprocess

import imageio_ffmpeg
import numpy as np
from vision import session, video_id

VOICE_DIGEST = '7bb2f06e9df17cdf1ef14ee8a15ab08ed28e8d0ef5054ee135741560df2ec068'


def clock(stamp):
    h, m, rest = stamp.strip().replace(',', '.').split(':')
    return round(((int(h)*60 + int(m))*60 + float(rest))*1000)


def parse_ass(path):
    raw = path.read_bytes()
    if len(raw) > 8*1024*1024:
        raise ValueError("Subtitle file is larger than 8 MB")
    if raw.startswith((b'\xff\xfe', b'\xfe\xff')):
        text = raw.decode('utf-16')
    else:
        try:
            text = raw.decode('utf-8-sig')
        except UnicodeError:
            text = raw.decode('gb18030')
    events = False
    rows = []
    fmt = "layer start end style name marginl marginr marginv effect text".split()
    for row in text.splitlines():
        row = row.strip()
        if row.startswith('['):
            events = row.lower() == '[events]'
        if not events:
            continue
        if row.lower().startswith("format:"):
            fmt = [s.strip().lower() for s in row[7:].split(",")]
            if fmt[-1] != "text" or not {"start", "end"} <= set(fmt):
                raise ValueError("Unsupported ASS Format")
        if not row.lower().startswith("dialogue:"):
            continue
        event = dict(zip(fmt, row[9:].split(',',len(fmt)-1)))
        start, end = clock(event["start"]), clock(event["end"])
        style = event.get('style','').strip().lower()
        actor = event.get('name',event.get('actor','')).strip()[:48]
        raw_line = event['text']
        if re.search(r'\\p[1-9]', raw_line):
            continue
        say = re.sub(r'\{[^{}]*\}', '', raw_line).replace(r'\h',' ').replace(r'\n','\n').replace(r'\N','\n').strip()
        if not say or start<0 or end<=start:
            continue
        primary, _, second = say.partition('\n')
        alt = ''
        if second and (r'\N{\fn' in raw_line or (not re.search('[ぁ-ヿ]',primary) and re.search('[ぁ-ヿ]', second))):
            say,alt = primary.strip(),second.strip()
        kind = 0
        if re.fullmatch(r'(op|ed|in)([. _-].*|\d*)', style) or '歌词' in style or 'karaoke' in style:
            kind = 1
        if re.fullmatch(r'(mianze|title|logo|staff|signs?|credits?|注释|标题)([. _-].*)?', style):
            kind = 2
        item = dict(start=start,end=end,text=say,kind=kind)
        if alt:
            item['alt'] = alt
        if actor and not kind:
            item['actor'] = actor
        if style.endswith('up') or '上方' in style or '\\an8' in raw_line:
            item['top'] = True
        rows.append(item)
    if not rows:
        raise ValueError("No ASS Dialogue events")
    return sorted(rows, key=lambda item: item['start'])


def file_id(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def exclusive_intervals(lines):
    """Select the longest part of each line unshared with another dialogue cue."""
    # Each active-set change closes one interval. Avoid rescanning all lines for every line.
    boundaries=[]
    for i,item in enumerate(lines):
        if not item['kind']:
            boundaries.append((item['start'],1,i))
            boundaries.append((item['end'],0,i))
    active=set()
    answer={}
    last=0
    for t,opens,i in sorted(boundaries):
        if t>last and len(active)==1:
            who=next(iter(active))
            a,b=answer.get(who,(0,0))
            if t-last>b-a:
                answer[who]=(last,t)
        if opens:
            active.add(i)
        else:
            active.discard(i)
        last=t
    return {i:(a,b) for i,(a,b) in answer.items()
            if b-a >= (480 if (a,b)==(lines[i]["start"],lines[i]["end"]) else 800)}


def features(video, subs, model_path, output):
    if output.exists():
        raise FileExistsError(f"Already cached: {output}")
    import torch
    from torchaudio.compliance.kaldi import fbank
    torch.set_num_threads(1)
    model = session(model_path, VOICE_DIGEST, 3)
    lines = parse_ass(subs)
    ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    # Read the first audio stream in playback order. Voice vectors are extracted only for dialogue.
    audio = subprocess.check_output([ffmpeg, '-nostdin', '-v', 'error', '-xerror', '-i', str(video),
                                     '-map', '0:a:0', '-vn', '-ac', '1', '-ar', '16000', '-f', 's16le', '-'],
                                    stderr=subprocess.PIPE)
    pcm = np.frombuffer(audio, dtype='<i2')
    indices = []
    embeddings = []
    windows = exclusive_intervals(lines)
    for idx,(start,end) in sorted(windows.items()):
        samples = pcm[start*16:min(start+12000,end)*16].astype('float32')
        if len(samples)<4800 or np.max(np.abs(samples))<40:
            continue
        f = fbank(torch.from_numpy(samples[None,:]), num_mel_bins=80, sample_frequency=16000,
                  frame_length=25, frame_shift=10, dither=0, window_type="hamming").numpy()
        f -= f.mean(axis=0,keepdims=True)
        emb = model.run(None, {'feats':f[None, :, :]})[0][0]
        if not np.isfinite(emb).all() or np.linalg.norm(emb)<1e-7:
            continue
        indices.append(idx)
        embeddings.append(emb/np.linalg.norm(emb))
        if len(indices)%50==0:
            print(f'{len(indices)} dialogue embeddings',flush=True)
    matrix = np.asarray(embeddings,dtype=np.float32).reshape((-1,256))
    with output.open('xb') as out:
        np.savez_compressed(out, windowing='exclusive-v2', video=video_id(video), subs=file_id(subs), indices=np.array(indices,dtype=np.int32),
                            emb=matrix, model=VOICE_DIGEST)
    print(f'{len(matrix)} embeddings, {len(lines)} events',flush=True)


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('video',type=Path)
    p.add_argument('ass',type=Path)
    p.add_argument('model',type=Path)
    p.add_argument('cache',type=Path)
    args = p.parse_args()
    features(args.video,args.ass,args.model,args.cache)
