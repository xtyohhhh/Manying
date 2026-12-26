"""Optional consistency check for drawn characters. This model is not for live-action footage."""
from __future__ import annotations

import argparse
from collections import defaultdict
from pathlib import Path
import cv2 as cv
import numpy as np
from arrange import tracks_by_shot
from vision import session, video_id, FACE_DIGEST

CCIP_DIGEST='a0003a68df9ba75ee41847a90ff228c260b364cf7dedca9e44326a431282599f'
# CCIP input specification: https://dghs-imgutils.deepghs.org/main/_modules/imgutils/metrics/ccip.html
MEAN=np.array([.48145466,.45782750,.40821073],np.float32)
STD=np.array([.26862954,.26130258,.27577711],np.float32)


class NoStableFaces(ValueError):
    """The clip may feature objects, drawings without a human face, or a distant speaker."""


def characterize(video, visual_cache, model_file, output):
    if output.exists():
        raise FileExistsError("Refusing to replace an existing appearance cache")
    digest=video_id(video)
    with np.load(visual_cache,allow_pickle=False) as store:
        if str(store['video'])!=digest or str(store['model'])!=FACE_DIGEST:
            raise ValueError('Mismatched face cache')
        n=len(store['times'])
        shots=tracks_by_shot(store['boxes'],store['changes'],store['times'])
    queue=defaultdict(list)
    for faces in shots.values():
        for key, track in faces:
            # Align every detected crop and pool adjacent observations into a portrait.
            for k, chunk in enumerate(np.array_split(track, max(1, round(len(track)/28)))):
                for j, row in enumerate(chunk):
                    queue[int(row[0])].append((key,k,row[1:5],j==len(chunk)-1))
    if not queue:
        raise NoStableFaces("No continuous face track")
    cv.setNumThreads(1)
    net=session(model_file,CCIP_DIGEST,3)
    src=cv.VideoCapture(str(video))
    partial, features = {}, defaultdict(list)
    count=0
    try:
        while True:
            ok,frame=src.read()
            if not ok:
                break
            h,w=frame.shape[:2]
            for key,k,(x,y,bw,bh),finish in queue.get(count,[]):
                # Include hair and the neck. Clip to the original frame before resizing.
                x0,x1=max(0,int((x-bw*.95)*w)),min(w,int((x+bw*.95)*w)+1)
                y0,y1=max(0,int((y-bh*1.25)*h)),min(h,int((y+bh*.94)*h)+1)
                rgb=cv.resize(frame[y0:y1,x0:x1],(384,384),interpolation=cv.INTER_LINEAR)[:,:,::-1]
                if (key,k) not in partial:
                    partial[key,k]=[np.zeros((384,384,3),dtype=np.float32),0]
                summary=partial[key,k]
                summary[0]+=rgb
                summary[1]+=1
                if finish:
                    image=summary[0]/(255*summary[1])
                    data=((image-MEAN)/STD).transpose(2,0,1)[None].copy()
                    vector=net.run(None,{net.get_inputs()[0].name:data})[0].reshape(-1)
                    if np.isfinite(vector).all():
                        features[key].append(vector/max(np.linalg.norm(vector),1e-6))
                    del partial[key,k]
            count+=1
            if count%3000==0:
                print(f'{count}/{n} frames · {len(features)} completed tracks',flush=True)
    finally:
        src.release()
    if count!=n or partial:
        raise ValueError("Video and track timing disagree, rerun analysis")
    ids=sorted(features.keys())
    if not ids:
        raise NoStableFaces("No stable animated faces")
    vectors=np.stack([np.mean(features[k],axis=0) for k in ids])
    vectors/=np.maximum(np.linalg.norm(vectors,axis=1,keepdims=True),1e-6)
    with output.open('xb') as out:
        np.savez_compressed(out,video=digest,ids=np.array(ids),features=vectors,
                            model=CCIP_DIGEST,vision=FACE_DIGEST)
    print(f'Finished {count} frames and {len(ids)} face tracks. No images written.')


if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    for name in ('video','visual_cache','model_file','output'):
        ap.add_argument(name,type=Path)
    args=ap.parse_args()
    characterize(args.video,args.visual_cache,args.model_file,args.output)
