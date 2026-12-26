"""Check the numeric placement track, without displaying or exporting any film frames.
A matching face box is a geometric check only. It is not a speaker accuracy measure.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import numpy as np


def audit(visual_cache, project):
    with np.load(visual_cache,allow_pickle=False) as stored:
        times=stored["times"]
        cuts=stored["changes"][:,0]
        detections=stored["boxes"]
    data=json.loads(Path(project).read_text(encoding="utf-8-sig"))
    expected=int(data.get('duration',0))
    if expected and abs(expected-int(times[-1]))>1500:
        raise ValueError("Video duration and track do not match")
    by_frame={}
    for row in detections:
        if row[5]>=.4:
            by_frame.setdefault(int(row[0]),[]).append(row[1:5])
    samples=inside=carry=0
    cues=visible=0
    for item in data['lines']:
        if item.get("kind",0)!=0:
            continue
        cues+=1
        keys=item.get('keys',[])
        if not keys:
            continue
        visible+=1
        begin,end=np.searchsorted(times,[item["start"],item["end"]])
        index=-1
        old_shot=None
        for frame in range(begin,end):
            t=int(times[frame])-item['start']
            while index+1<len(keys) and keys[index+1][0]<=t:
                index+=1
                key=keys[index]
                if len(key)==1 or (len(key)>4 and key[4]):
                    old_shot=None
            if index<0 or len(keys[index])==1:
                continue
            k=keys[index]
            x,y=k[1:3]
            if index+1<len(keys):
                following=keys[index+1]
                if len(following)>1 and not (len(following)>4 and following[4]):
                    alpha=(t-k[0])/(following[0]-k[0])
                    x+=(following[1]-x)*alpha
                    y+=(following[2]-y)*alpha
            samples+=1
            if old_shot is not None and cuts[frame]!=old_shot:
                carry+=1
            old_shot=cuts[frame]
            if any(abs(x-cx)<=w*.5 and abs(y-cy)<=h*.5 for cx,cy,w,h in by_frame.get(frame,[])):
                inside+=1
    return dict(dialogue=cues,with_pointer=visible,without_pointer=cues-visible,
                pointer_frame_pairs=samples,inside_detector_boxes=inside,outside_detector_boxes=samples-inside,
                carried_across_detected_cuts=carry)


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("visual_cache",type=Path)
    parser.add_argument("project",type=Path)
    args=parser.parse_args()
    result=audit(args.visual_cache,args.project)
    print(json.dumps(result,indent=2))
    if result['outside_detector_boxes'] or result['carried_across_detected_cuts']:
        raise SystemExit(1)
