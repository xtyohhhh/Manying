"""Fuse local analysis into an editable Manying subtitle file. Raw media/embeddings stay local."""
from __future__ import annotations
import argparse
from collections import Counter,defaultdict
import json
from pathlib import Path

import numpy as np
from scipy.cluster.hierarchy import fcluster, linkage
from scipy.spatial.distance import pdist

from vision import FACE_DIGEST, video_id
from voices import file_id, parse_ass, VOICE_DIGEST


def group_voices(cache, lines, threshold=.70):
    """Average-link groups are suggestions. Don't invent a character name or force outliers to join."""
    emb, ids = cache['emb'], cache['indices']
    if len(ids)<3:
        return {}, {}
    labs = fcluster(linkage(pdist(emb, metric="cosine"), method="average"), threshold, 'distance')
    keep = [label for label, count in Counter(labs).most_common(16) if count>=4]
    centroids = []
    for label in keep:
        vec = emb[labs==label].mean(0)
        centroids.append(vec / max(np.linalg.norm(vec),1e-6))
    if not keep:
        return {}, {}
    sims = emb@np.vstack(centroids).T
    names, quality = {},{}
    for i,line_id in enumerate(ids):
        cue=lines[line_id]
        if cue.get('actor') or cue["kind"]:
            continue
        ranking=np.argsort(-sims[i])
        a=ranking[0]
        hi=float(sims[i,a])
        diff=hi-(float(sims[i,ranking[1]]) if len(keep)>1 else 0)
        # A tiny sample of speech and mixed voices are unreliable.
        if cue['end']-cue['start']>=480 and hi>.43 and diff>.105 and (labs[i]==keep[a] or hi>.58):
            names[int(line_id)] = int(a)
            quality[int(line_id)] = round(hi,3)
    return names, quality


def tracks_by_shot(boxes, changes, times):
    """Match a face only across adjacent frames of the same shot, by overlap, size and appearance."""
    shot_tracks=defaultdict(list)
    recent={}
    counter=0
    last_shot = -1
    for box in boxes:
        frame=int(box[0])
        shot=int(changes[frame,0])
        if shot!=last_shot:
            last_shot=shot
            recent={}
        if box[5]<.40 or box[4]<.064:
            continue
        best=1.1
        winner=None
        for slot, previous in list(recent.items()):
            diff=times[frame]-times[int(previous[0])]
            if diff>178:
                del recent[slot]
                continue
            if diff<=0:
                continue
            relative=(box[1:3]-previous[1:3])/np.maximum(box[3:5],previous[3:5])
            zoom=float(np.abs(np.log(box[3:5]/previous[3:5])).max())
            appearance=1.-float(box[9:] @ previous[9:])
            drift=float(np.linalg.norm(relative))
            distance=drift+.42*zoom+.85*appearance+diff*.0004
            if drift<.57 and zoom<.58 and appearance<.49 and distance<best:
                best=distance
                winner=slot
        if winner is None:
            counter+=1
            winner=counter
            shot_tracks[shot].append((winner,[]))
        recent[winner]=box
        # There are usually only one or two tracks per talking shot.
        for idx, track in reversed(shot_tracks[shot]):
            if idx==winner:
                track.append(box[:9])
                break
    result={}
    for k,tracks in shot_tracks.items():
        result[k]=[(index,np.stack(track)) for index,track in tracks if len(track)>=3]
    return result


def mouth_score(track):
    # Lower-face changes must be local, rather than whole-head motion, camera pans or cuts.
    stable=(track[:,8]>.78)&(track[:,7]<8.)
    pulses=np.where(stable,track[:,6],0.)
    count=int((pulses>1.15).sum())
    energy=float(np.minimum(pulses,11.).sum())
    peak=float(np.max(pulses))
    score=min(1, float(np.median(track[:,5]))/.75) * (energy+count*1.65)
    return score,count,peak


def unit(v):
    return round(float(np.clip(v,0,1)),4)


def segments_for_line(cue, times, changes, tracks, frame_period):
    a,b=cue["start"],cue["end"]
    i,j=np.searchsorted(times,[a,b])
    if i>=j:
        return []
    ids=changes[i:j,0]
    breaks=np.flatnonzero(np.diff(ids))+1+i
    result=[]
    for lo,hi in zip([i,*breaks],[*breaks,j]):
        shot=int(changes[lo,0])
        start=int(a if lo==i else times[lo])
        end=int(min(b,times[hi] if hi<j else times[j-1]+frame_period))
        segment=[]
        for track_id, track in tracks.get(shot,[]):
            part=track[(track[:,0]>=lo)&(track[:,0]<hi)]
            if len(part)<3 or np.median(part[:,5])<.51:
                continue
            score,pulses,peak=mouth_score(part)
            segment.append((score,pulses,peak,track_id,part))
        segment.sort(key=lambda it:-it[0])
        result.append((start,end,segment))
    return result


def protect(avoid, part, start, end, times, base, frame_period):
    """Exclude occupied rectangles from nearby bubble bodies, including a silent listener."""
    ts = times[part[:,0].astype(int)]
    lo=max(start, int(ts[0])-frame_period//2)
    hi=min(end, int(ts[-1])+frame_period)
    if hi<=lo:
        return
    # Split a large move into time-varying guard boxes.
    splits=[0]
    for i in range(1,len(ts)):
        if np.max(abs(part[i,1:3]-part[splits[-1],1:3]))>.085:
            splits.append(i)
    for i,j in zip(splits,splits[1:]+[len(ts)]):
        f=part[i:j]
        left,top=(f[:,1:3]-f[:,3:5]*[.53,.59]).min(axis=0)
        right,bottom=(f[:,1:3]+f[:,3:5]*[.53,.50]).max(axis=0)
        x0=int(ts[i]) if i else lo
        x1=int(ts[j]) if j<len(ts) else hi
        if x0<x1:
            avoid.append([x0-base,x1-base,unit(left),unit(top),unit(right),unit(bottom)])


def make_keys(selected, start, end, times, base, frame_period, keys):
    # A tracking association may survive a short occlusion. A drawn pointer must
    # not. Split on missed frames and drop tiny fragments to avoid flicker.
    gaps=np.flatnonzero(np.diff(selected[:,0])>1)+1
    for run in np.split(selected,gaps):
        if len(run)<5:
            continue
        run_keys(run,start,end,times,base,frame_period,keys)


def run_keys(selected, start, end, times, base, frame_period, keys):
    tf=times[selected[:,0].astype(int)]
    front=max(start,int(tf[0]))
    next_frame=int(selected[-1,0])+1
    back=min(end,int(times[next_frame]) if next_frame<len(times) else int(tf[-1])+frame_period)
    if front>=back:
        return
    first=True
    last_p=None
    for n in range(len(selected)):
        # Median suppresses detector wobble on held drawings. Never merge tracks across a cut.
        x,y,_,height=np.median(selected[max(0,n-2):n+3,1:5],axis=0)
        new_p=(unit(x),unit(y+height*.175),round(float(np.clip(height*.37,.056,.28)),3))
        t=front if first else int(tf[n])
        if last_p is None or max(abs(a-b) for a,b in zip(last_p,new_p))>.018:
            if not first and t-keys[-1][0]-base<115:
                continue
            keys.append([int(t-base),*new_p,first])
            last_p=new_p
            first=False
    keys.append([int(back-base)])


def appearance_scores(features, seed_tracks, lines):
    """Build a within-film gallery. A track never supplies evidence for itself.

    A face proposed for two different speakers cannot become a reference.
    Cosine similarities are heuristics for this model, not probabilities.
    """
    refs=defaultdict(set)
    for i, matches in seed_tracks.items():
        role=lines[i].get('role')
        if role:
            for track_id,_ in matches:
                refs[track_id].add(role)
    ids=features['ids']
    vectors=features['features']
    if vectors.shape!=(len(ids),768) or not np.isfinite(vectors).all():
        raise ValueError("Invalid appearance cache")
    index={int(track):i for i,track in enumerate(ids)}
    gallery=defaultdict(list)
    for tid,who in refs.items():
        if len(who)==1 and tid in index:
            gallery[next(iter(who))].append(index[tid])
    scores={}
    for tid,i in index.items():
        row=vectors@vectors[i]
        best={}
        for name,group in gallery.items():
            sims=sorted((float(row[j]) for j in group if j!=i), reverse=True)
            if len(sims)>=2:
                best[name]=(sims[0]+sims[1])/2
        scores[tid]=best
    return scores


def agreement(roles, track_id, name):
    if not name or not roles:
        return 0
    scores=roles.get(track_id,{})
    if name not in scores or len(scores)<2:
        return 0
    own=scores[name]
    other=max(s for label,s in scores.items() if label!=name)
    if own>=.85 and own-other>=.10:
        return 1
    if other>=.74 and other-own>=.02:
        return -1
    return 0


def place(lines, vis, voice_groups, appearances=None):
    times, changes, boxes = vis["times"],vis["changes"],vis["boxes"]
    step=int(round(1000/float(vis["fps"])))
    tracks=tracks_by_shot(boxes,changes,times)
    metrics=Counter()
    selected_lines={}
    for idx,cue in enumerate(lines):
        if cue["kind"]:
            continue
        base=cue["start"]
        splits=segments_for_line(cue,times,changes,tracks,step)
        avoid=[]
        keys=[]
        metrics['dialogue']+=1
        if len(splits)>1:
            metrics['with_cuts']+=1
        for start,end,parts in splits:
            if not parts:
                continue
            for score,pulses,peak,track_id,part in parts[:6]:
                protect(avoid,part,start,end,times,base,step)
            # Prefer a unique, independently matched face. On a conflict, never
            # promote the face with the second-highest mouth motion by default.
            name=cue.get('role')
            matching=[v for v in parts if agreement(appearances,v[3],name)==1 and len(v[4])>=7
                      and np.median(v[4][:,5])>=.64]
            visual=len(matching)==1
            winner=matching[0] if visual else parts[0]
            score,pulses,peak,track_id,part=winner
            next_score=parts[1][0] if len(parts)>1 else 0.
            duration=end-start
            reliability=float(np.median(part[:,5]))
            if len(parts)>1:
                metrics['multi_face_sections']+=1
            if duration<190 or len(part)<5 or reliability<.605:
                continue
            if visual and len(part)>=7 and np.median(part[:,4])<=.97:
                # A strong but unconfirmed visual match can also cover a held drawing.
                make_keys(part,start,end,times,base,step,keys)
                selected_lines.setdefault(idx,[]).append((track_id,score))
                metrics['visually_supported_sections']+=1
                continue
            # Without a strong match require localized movement and a lead over competing faces.
            if pulses<2 or peak<2.4 or score<10.5 or score<2.0*next_score+3:
                continue
            if np.median(part[:,4])>.955:
                continue
            if agreement(appearances,track_id,name)<0:
                metrics['withheld_conflicts']+=1
                continue
            # Restrict motion-only estimates to the active part of the shot.
            pulses_at=times[part[(part[:,6]>1.15)&(part[:,8]>.78)&(part[:,7]<8),0].astype(int)]
            if not len(pulses_at):
                continue
            active=times[part[:,0].astype(int)]
            lower=max(start,int(pulses_at.min())-450)
            upper=min(end,int(pulses_at.max())+550)
            window=part[(active>=lower)&(active<upper)]
            if len(window)>=5:
                make_keys(window,lower,upper,times,base,step,keys)
                selected_lines.setdefault(idx,[]).append((track_id,score))
        if avoid and len(avoid)<=512:
            cue['avoid']=avoid
            metrics['with_guards']+=1
        # Last instruction wins if an offscreen cue and a new shot share a timestamp.
        compressed={k[0]:k for k in keys if 0<=k[0]<cue['end']-base}
        loc=[compressed[t] for t in sorted(compressed)]
        if loc and any(len(point)>1 for point in loc) and len(loc)<=512:
            cue['keys']=loc
            cue['autoPoint']=True
            metrics['with_pointers']+=1
        if idx in voice_groups:
            metrics['voice_lines']+=1
    metrics['unpointed']=metrics['dialogue']-metrics['with_pointers']
    metrics['frames']=len(times)
    metrics['shot_sections']=1+int(np.max(changes[:,0]))
    metrics['detections']=len(boxes)
    return dict(metrics),selected_lines


def cast_hints(lines, ass, filename):
    """Local, explicitly supplied character hints. Never apply guesses to another subtitle edition."""
    doc=json.loads(filename.read_text(encoding="utf-8-sig"))
    if doc['sha256']!=file_id(ass):
        raise ValueError("Role hints are for a different ASS edition")
    people={p["id"]:p for p in doc["people"]}
    if len(people)!=len(doc["people"]):
        raise ValueError("Duplicate role ID")
    for person in people.values():
        if not person["name"].strip() or len(person["name"])>48 or not 0<=person["color"]<8 or not 0<=person["shape"]<4:
            raise ValueError("Invalid person in role hints")
    for idx,cue in enumerate(lines):
        if cue["kind"]:
            continue
        who=doc["hints"].get(str(idx))
        if who is not None and who not in people:
            raise ValueError("Invalid role ID in hints")
        cue.pop("role",None)
        cue.pop("estimated",None)
        if who:
            cue["role"]=who
            cue["estimated"]=True
    return people


def prepare(video, ass, visual, voice, out, hints=None, appearance=None):
    if out.exists():
        raise FileExistsError(f"Choose a new export filename: {out}")
    digest=video_id(video)
    lines=parse_ass(ass)
    people={}
    guesses={}
    if voice is not None:
        with np.load(voice,allow_pickle=False) as cache:
            if (str(cache['video'])!=digest or str(cache['subs'])!=file_id(ass)
                    or str(cache['model'])!=VOICE_DIGEST or str(cache.get('windowing',''))!='exclusive-v2'):
                raise ValueError("Voice cache does not correspond to these inputs")
            guesses,_=group_voices(cache,lines)
    names={}
    for i,cue in enumerate(lines):
        named=cue.pop('actor',None)
        if named:
            who=names.setdefault(named,'cast'+str(len(names)))
            people.setdefault(who,dict(id=who,name=named,color=(len(names)-1)%8,shape=0))
            cue['role']=who
        elif i in guesses:
            g=guesses[i]
            who=f'voice{g}'
            people.setdefault(who,dict(id=who,name='声线 '+chr(65+g),color=g%8,shape=0))
            cue['role']=who
            cue['estimated']=True
    if hints is not None:
        people=cast_hints(lines, ass, hints)
    with np.load(visual,allow_pickle=False) as cache:
        if str(cache['video'])!=digest or str(cache['model'])!=FACE_DIGEST:
            raise ValueError("Visual cache does not correspond to the video")
        scores=None
        if appearance is not None:
            from appearance import CCIP_DIGEST
            with np.load(appearance, allow_pickle=False) as evidence:
                if (str(evidence['video'])!=digest or str(evidence['vision'])!=FACE_DIGEST
                        or str(evidence['model'])!=CCIP_DIGEST):
                    raise ValueError("Appearance cache does not match")
                _,seeds=place([dict(c) for c in lines],cache,guesses)
                scores=appearance_scores(evidence,seeds,lines)
        metrics,chosen=place(lines,cache,guesses,scores)
        # A single face must not carry different speakers in a continuous shot.
        # When no unique match exists withhold all pointers on conflicting lines.
        votes=defaultdict(set)
        for idx,tracks in chosen.items():
            for track_id,_ in tracks:
                if lines[idx].get('role'):
                    votes[track_id].add(lines[idx]['role'])
        for idx,tracks in chosen.items():
            if any(len(votes[k])>1 for k,_ in tracks):
                lines[idx].pop('keys',None)
                lines[idx].pop('autoPoint',None)
                metrics['ambiguous_track_lines']=metrics.get('ambiguous_track_lines',0)+1
        metrics['with_pointers']=sum(bool(l.get('keys')) for l in lines)
        metrics['unpointed']=metrics['dialogue']-metrics['with_pointers']
        duration=int(cache['times'][-1]+round(1000/float(cache['fps'])))
    metrics['role_lines']=sum('role' in l for l in lines)
    body=json.dumps(dict(manying=1,duration=duration,people=list(people.values()),lines=lines),ensure_ascii=False,separators=(',',':'))
    if not 0<len(lines)<=30000 or len(people)>256 or len(body.encode())>8*1024*1024:
        raise ValueError('Split this subtitle file into smaller parts.')
    with out.open('x',encoding='utf-8') as stream:
        stream.write(body)
    print(json.dumps({**metrics,'events':len(lines),'roles':len(people)},indent=2))


if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("video",type=Path)
    ap.add_argument("ass",type=Path)
    ap.add_argument("visual_cache",type=Path)
    ap.add_argument("output",type=Path)
    ap.add_argument("--voices",type=Path)
    ap.add_argument("--hints",type=Path)
    ap.add_argument("--appearance",type=Path)
    args=ap.parse_args()
    prepare(args.video,args.ass,args.visual_cache,args.voices,args.output,args.hints,args.appearance)
