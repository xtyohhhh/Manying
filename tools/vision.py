"""Local, sequential animation analysis. The cache contains numbers only, no picture or sound."""
from __future__ import annotations
import argparse
import hashlib
from pathlib import Path
import time

import cv2 as cv
import numpy as np
import onnxruntime as ort

FACE_DIGEST = "c24df8456e499008e55de8c1f117a39cf586159f458d34ed4e501ff8ac65ce06"


def session(path, expected, threads=3):
    if hashlib.sha256(Path(path).read_bytes()).hexdigest() != expected:
        raise ValueError(f"Unexpected model checksum: {Path(path).name}")
    runtime = ort.SessionOptions()
    runtime.intra_op_num_threads = threads
    runtime.inter_op_num_threads = 1
    # Leave CPU available to the player and the build while the local analysis runs.
    runtime.add_session_config_entry('session.intra_op.allow_spinning', '0')
    return ort.InferenceSession(str(path), sess_options=runtime, providers=['CPUExecutionProvider'])


def video_id(path):
    """Bind the optional analysis cache to the actual video before reuse."""
    digest = hashlib.sha256()
    with open(path, 'rb') as stream:
        for block in iter(lambda: stream.read(2**20), b''):
            digest.update(block)
    return digest.hexdigest()


def faces(model, image):
    h, w = image.shape[:2]
    # The published model accepts a dynamic BCHW image with dimensions divisible by 32.
    x = cv.dnn.blobFromImage(image, 1 / 255.0, swapRB=True)
    pred = model.run(None, {'images': x})[0][0].T
    pred = pred[pred[:, 4] >= 0.32]
    if not len(pred):
        return []
    boxes = pred[:, :4].copy()
    boxes[:, :2] -= boxes[:, 2:] / 2
    indices = cv.dnn.NMSBoxes(boxes.tolist(), pred[:, 4].tolist(), 0.31, 0.43)
    result = []
    for j in np.asarray(indices).reshape(-1)[:10]:
        x, y, bw, bh = boxes[j]
        l, t, r, b = max(int(x), 0), max(int(y), 0), min(int(x+bw+.5), w), min(int(y+bh+.5), h)
        if r-l >= 12 and b-t >= 12:
            result.append((l, t, r, b, float(pred[j, 4])))
    return result


def align_motion(prev, curr, rect):
    """Measure localized changes below the eyes while rejecting pans and whole-face changes."""
    x0, y0, x1, y1 = rect
    h, w = curr.shape
    outer = max(3, min(12, (x1-x0)//10))
    left, top = max(0, x0-outer), max(0, y0-outer)
    window = prev[top:min(h, y1+outer), left:min(w, x1+outer)]
    template = curr[y0:y1, x0:x1]
    _, similarity, _, offset = cv.minMaxLoc(cv.matchTemplate(window, template, cv.TM_CCOEFF_NORMED))
    if similarity < 0.63:
        return 0., 0., similarity
    a, b = offset
    old = window[b:b+y1-y0, a:a+x1-x0]
    diff = cv.absdiff(template, old)
    norm = cv.resize(diff, (24, 24), interpolation=cv.INTER_AREA).astype(np.float32)
    diff = np.maximum(norm-6., 0)
    # A speaking mouth can be left/right of centre on a profile. Remove the median
    # background response; blinking is not evidence for a speaking face.
    lower = diff[14:22, 3:21]
    peak = float(cv.boxFilter(lower, -1, (6, 4), borderType=cv.BORDER_CONSTANT).max())
    global_change = float(np.mean(diff))
    excess = (peak-2.1*global_change) * max(0., 1-global_change/19)
    return max(0., excess), global_change, similarity


def detect(video, model_path, output, width, threads):
    if output.exists():
        raise FileExistsError(f"Use a new cache name or reuse the existing file: {output}")
    cv.setNumThreads(1)
    model = session(model_path, FACE_DIGEST, threads)
    stream = cv.VideoCapture(str(video))
    if not stream.isOpened():
        raise OSError("Video could not be opened")
    width = max(320, min(1024, round(width / 32)*32))
    fps = float(stream.get(cv.CAP_PROP_FPS))
    if not 0 < fps <= 240:
        raise ValueError("Unknown frame rate")
    expected = int(stream.get(cv.CAP_PROP_FRAME_COUNT))
    print(f'Analyzing {expected} frames at {fps:.4f} fps. No media export.', flush=True)
    prev = previous_hist = None
    found, times, changes = [], [], []
    begin = time.monotonic()
    shot = -1
    try:
        while True:
            ok, frame = stream.read()
            if not ok:
                break
            frame_id = len(times)
            t = stream.get(cv.CAP_PROP_POS_MSEC)
            if not np.isfinite(t) or (times and t <= times[-1]):
                t = frame_id*1000/fps
            times.append(round(t))
            if frame_id == 0:
                h, w = frame.shape[:2]
                scale = width/max(w, h)
                shape = (max(32, round(w*scale/32)*32), max(32, round(h*scale/32)*32))
            im = cv.resize(frame, shape, interpolation=cv.INTER_LINEAR)
            gray = cv.cvtColor(im, cv.COLOR_BGR2GRAY)
            hist = cv.calcHist([gray], [0], None, [32], [0, 256])
            hist /= gray.size
            jump = delta = 0.
            if prev is not None:
                change = cv.absdiff(gray, prev)
                delta = float(cv.mean(change)[0])
                jump = cv.compareHist(hist, previous_hist, cv.HISTCMP_BHATTACHARYYA)
            cut = prev is None or delta > 38 or (delta > 13 and jump > .24) or (delta > 7 and jump > .42)
            if cut:
                shot += 1
            changes.append((shot, delta, jump))
            for left, top, right, bottom, conf in faces(model, im):
                if cut:
                    motion = (0., 0., 0.)
                else:
                    motion = align_motion(prev, gray, (left, top, right, bottom))
                bw, bh = right-left, bottom-top
                # Compact colour histograms help associate detections within one shot.
                roi = im[max(top-bh//2,0):bottom, max(left-bw//4,0):right+bw//4]
                histo = cv.calcHist([roi],[0,1,2],None,[4,4,4],[0,256]*3).ravel() / (roi.size/3)
                found.append((frame_id,(left+right)/2/shape[0],(top+bottom)/2/shape[1],
                              bw/shape[0],bh/shape[1],conf,*motion,*np.sqrt(histo)))
            prev, previous_hist = gray, hist
            if len(times) % 1200 == 0:
                print(f'{len(times)}/{expected} · {len(found)} detections · {shot+1} shots · '
                      f'{len(times)/(time.monotonic()-begin):.1f} frames/s', flush=True)
    finally:
        stream.release()
    if not times or (expected > 0 and len(times) < expected*.99):
        raise OSError(f'Incomplete decode, obtained {len(times)} of {expected} expected frames')
    data = np.asarray(found, dtype=np.float32).reshape((-1,73))
    with output.open("xb") as out:
        np.savez_compressed(out, video=video_id(video), fps=fps, times=np.array(times, dtype=np.int64),
                            changes=np.asarray(changes, dtype=np.float32), boxes=data,
                            width=w, height=h, model=FACE_DIGEST)
    print(f'Done: {len(times)} frames, {shot+1} shots, {len(found)} detections, '
          f'{len(set(data[:,0]))} frames with a face.', flush=True)


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("video", type=Path)
    ap.add_argument("model", type=Path)
    ap.add_argument("cache", type=Path)
    ap.add_argument("--width", type=int, default=512)
    ap.add_argument("--threads", type=int, default=3)
    args = ap.parse_args()
    detect(args.video, args.model, args.cache, args.width, args.threads)
