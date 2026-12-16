"""번호판 품질 측정과 여러 OCR 후보 재검토. 임계값은 현장 검증 전 실험값이다."""
from __future__ import annotations
import json, math, re, sqlite3, unicodedata
from collections import Counter
from dataclasses import dataclass, asdict
from datetime import datetime, timezone
from pathlib import Path
import cv2
import numpy as np

PLATE_PATTERN = re.compile(r"^((?:[가-힣]{2})?[0-9]{1,3})([가-힣])([0-9]{4})$")

# 번호판 문자열을 정규화하고 숫자와 한글만 남깁니다.
def normalize(text):
    return re.sub(r"[^0-9가-힣]", "", unicodedata.normalize("NFC", str(text or "")))

# 크기·노출·흐림·기울기에 사용하는 검증 전 시험 기준입니다.
@dataclass(frozen=True)
class QualityConfig:
    # 예비 휴리스틱이며 카메라·해상도에 맞춰 정답 데이터로 조정해야 한다.
    min_width: int = 48
    min_height: int = 14
    min_mean: float = 18.0
    max_mean: float = 245.0
    min_laplacian: float = 20.0
    max_clip_fraction: float = 0.70
    max_tilt_degrees: float = 15.0

# 번호판 다각형의 긴 변을 이용해 화면 기울기를 추정합니다.
def _tilt_from_polygon(polygon):
    if polygon is None:
        return None
    try:
        pts = np.asarray(polygon, dtype=np.float32).reshape(-1, 2)
        if len(pts) < 3 or not np.isfinite(pts).all():
            return None
        corners = cv2.boxPoints(cv2.minAreaRect(pts))
        edges = np.roll(corners, -1, axis=0) - corners
        v = edges[np.argmax(np.linalg.norm(edges, axis=1))]
        angle = math.degrees(math.atan2(float(v[1]), float(v[0])))
        return round(abs((angle + 90.0) % 180.0 - 90.0), 2)
    except (ValueError, cv2.error):
        return None

# 크롭의 크기·노출·흐림·기울기·화면 잘림을 측정하고 안내 문구를 만듭니다.
def assess_quality(crop, bbox=None, frame_shape=None, polygon=None, config=None):
    config = config or QualityConfig()
    if not isinstance(crop, np.ndarray) or crop.size == 0 or crop.ndim not in (2, 3):
        raise ValueError("번호판 이미지가 비어 있거나 올바르지 않습니다.")
    h, w = crop.shape[:2]
    gray = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY) if crop.ndim == 3 else crop
    # 밝기와 라플라시안 분산은 노출·흐림의 간단한 지표이며 실제 판독 가능성을 보장하지 않습니다.
    mean = float(gray.mean())
    sharpness = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    dark_fraction = float(np.mean(gray <= 10))
    bright_fraction = float(np.mean(gray >= 245))
    # 꼭짓점 정보가 없으면 기울기를 추정하지 않으며 실제 가림도 판별하지 않습니다.
    tilt = _tilt_from_polygon(polygon)
    clipped = None
    if bbox is not None and frame_shape is not None:
        x1,y1,x2,y2 = bbox
        fh,fw = frame_shape[:2]
        clipped = bool(x1 <= 0 or y1 <= 0 or x2 >= fw or y2 >= fh)
    issues=[]
    if w < config.min_width or h < config.min_height: issues.append("plate_too_small")
    if mean < config.min_mean or dark_fraction >= config.max_clip_fraction: issues.append("underexposed")
    if mean > config.max_mean or bright_fraction >= config.max_clip_fraction: issues.append("overexposed")
    if sharpness < config.min_laplacian: issues.append("blur_suspected")
    if tilt is not None and tilt > config.max_tilt_degrees: issues.append("tilt_suspected")
    if clipped: issues.append("frame_boundary_clipped")
    # 기울기/경계 잘림만으로 실제 가림이나 촬영 가능성을 단정하지 않는다.
    blocking={"plate_too_small", "underexposed", "overexposed", "blur_suspected", "frame_boundary_clipped"}
    blocked=bool(blocking.intersection(issues))
    tips={"plate_too_small":"번호판이 더 크게 보이는 프레임을 확보하세요.",
          "underexposed":"조명을 개선하거나 더 밝은 프레임을 확보하세요.",
          "overexposed":"빛 반사를 줄이거나 밝기가 적절한 프레임을 확보하세요.",
          "blur_suspected":"초점을 맞추고 흔들림이 적은 프레임을 확보하세요.",
          "tilt_suspected":"번호판이 정면에 가깝게 보이는 프레임을 확인하세요.",
          "frame_boundary_clipped":"번호판 전체가 화면 안에 들어오게 다시 촬영하세요."}
    return {"decision": "request_better_frame" if blocked else "try_ocr",
            "guidance": [tips[issue] for issue in issues],
            "issues":issues, "thresholds_validated":False,
            "metrics":{"width":w,"height":h,"mean_brightness":round(mean,2),
                       "laplacian_variance":round(sharpness,2),
                       "dark_fraction":round(dark_fraction,4),"bright_fraction":round(bright_fraction,4),
                       "tilt_degrees":tilt,"frame_boundary_clipped":clipped,
                       "occlusion":"unknown"}, "config":asdict(config)}

# 재판독용 이미지를 확대하고 노이즈와 명암을 보정합니다.
def enhance_plate(image):
    h,w=image.shape[:2]
    if w < 500:
        ratio=500/w
        image=cv2.resize(image,(500,max(1,round(h*ratio))),interpolation=cv2.INTER_CUBIC)
    image=cv2.bilateralFilter(image,9,75,75)
    lab=cv2.cvtColor(image,cv2.COLOR_BGR2LAB)
    l,a,b=cv2.split(lab)
    l=cv2.createCLAHE(clipLimit=2.0,tileGridSize=(8,8)).apply(l)
    return cv2.cvtColor(cv2.merge((l,a,b)),cv2.COLOR_LAB2BGR)

# 문자를 숫자·한글·기타로 나눠 판독 차이를 분석합니다.
def _charset_type(c):
    return 'digit' if c.isdigit() else ('hangul' if '가' <= c <= '힣' else 'other')

# OCR 후보의 번호판 형식·신뢰도·불일치를 분석합니다.
def analyze_candidates(candidates, quality=None, retry_threshold=0.95, review_threshold=0.8):
    if not candidates:
        return {"plate_number":"", "raw_text":"", "valid":False, "ocr_confidence":None,
                "confidence_calibrated":False, "review_required":True,
                "reasons":["ocr_not_run"],"candidates":[]}
    copies=[]
    for c in candidates:
        raw=str(c.get('raw_text',''))
        text=normalize(raw)
        conf=float(c.get('ocr_confidence',0.0))
        if not math.isfinite(conf) or not 0 <= conf <= 1:
            raise ValueError('OCR 신뢰도는 0~1 사이의 유한한 값이어야 합니다.')
        copies.append({**c,'raw_text':raw,'plate_number':text,'valid':bool(PLATE_PATTERN.fullmatch(text)),
                       'ocr_confidence':conf})
    frequencies=Counter(c['plate_number'] for c in copies if c['plate_number'])
    best=max(copies,key=lambda c:(c['valid'],frequencies[c['plate_number']],c['ocr_confidence']))
    reasons=[]
    if not best['valid']: reasons.append('plate_format_invalid')
    if best['ocr_confidence'] < review_threshold: reasons.append('low_raw_confidence')
    texts={c['plate_number'] for c in copies if c['plate_number']}
    if len(texts)>1: reasons.append('candidate_disagreement')
    # 정답 없이 혼동을 확정할 수 없다. 후보 간 문자 종류 차이만 의심으로 기록한다.
    arr=list(texts)
    equal_length_pairs=[(a,b) for i,a in enumerate(arr) for b in arr[i+1:] if len(a)==len(b)]
    if any(len(a)!=len(b) for i,a in enumerate(arr) for b in arr[i+1:]):
        reasons.append('candidate_length_disagreement')
    if any(x!=y and _charset_type(x)==_charset_type(y)=='digit'
           for a,b in equal_length_pairs for x,y in zip(a,b)):
        reasons.append('digit_disagreement_suspected')
    if any(x!=y and _charset_type(x)==_charset_type(y)=='hangul'
           for a,b in equal_length_pairs for x,y in zip(a,b)):
        reasons.append('hangul_disagreement_suspected')
    if any(len(a)==len(b) and any(_charset_type(x)!=_charset_type(y) for x,y in zip(a,b))
           for i,a in enumerate(arr) for b in arr[i+1:]):
        reasons.append('digit_hangul_type_disagreement_suspected')
    if quality:
        reasons += [x for x in quality['issues'] if x not in reasons]
    return {**best, 'review_required':bool(reasons), 'reasons':reasons,
            'confidence_calibrated':False,'estimated_correct_probability':None,
            'agreement_counts':dict(frequencies),'candidates':copies}

# 단일 이미지의 일반 OCR과 필요할 때의 보정 재판독을 수행합니다.
def recognize_with_review(crop, recognize_once, quality, gate=True, retry_threshold=0.95, review_threshold=0.8, retry_recognize=None):
    if gate and quality['decision']=='request_better_frame':
        result=analyze_candidates([],quality,retry_threshold,review_threshold)
        result['reasons']=['quality_gate']+quality['issues']
        result['ocr_skipped']=True
        return result
    first=dict(recognize_once(crop)); first['method']='original'
    parsed=analyze_candidates([first],quality,retry_threshold,review_threshold)
    candidates=[first]
    if not parsed['valid'] or parsed['ocr_confidence'] < retry_threshold:
        second=dict((retry_recognize or recognize_once)(enhance_plate(crop)));second['method']='enhanced'
        candidates.append(second)
    result=analyze_candidates(candidates,quality,retry_threshold,review_threshold)
    result['ocr_skipped']=False
    return result

# 두 탐지 박스가 겹치는 정도를 계산합니다.
def iou(a,b):
    x1,y1=max(a[0],b[0]),max(a[1],b[1]); x2,y2=min(a[2],b[2]),min(a[3],b[3])
    inter=max(0,x2-x1)*max(0,y2-y1)
    union=max(0,a[2]-a[0])*max(0,a[3]-a[1])+max(0,b[2]-b[0])*max(0,b[3]-b[1])-inter
    return inter/union if union else 0.0

# 영상 속 탐지 박스를 시간과 움직임에 따라 추적합니다.
class FrameTracker:
    """최근 움직임을 이용한 영상별 추적. 차량 연결이 틀릴 가능성은 남는다."""
    # 추적 유지 시간, 박스 일치 기준과 OCR 간격을 설정합니다.
    def __init__(self, max_age=1.0, min_iou=.2, ocr_interval=.5, max_history=10):
        self.max_age=max_age;self.min_iou=min_iou;self.ocr_interval=ocr_interval;self.max_history=max_history
        self.tracks={};self.next_id=1;self.expired=[]

    # 이전 박스의 움직임으로 다음 위치를 제한적으로 예측합니다.
    def predicted_box(self, track, timestamp):
        previous=track.get('previous_box')
        previous_seen=track.get('previous_seen')
        elapsed=timestamp-track['seen']
        if previous is None or previous_seen is None or not 0 < elapsed <= self.max_age:
            return track['box']
        interval=track['seen']-previous_seen
        if interval <= 0:
            return track['box']
        ratio=min(elapsed/interval, 10.0)
        current=track['box']
        predicted=[current[k]+ratio*(current[k]-previous[k]) for k in range(4)]
        for a,b in ((0,2),(1,3)):
            old=current[b]-current[a]; new=predicted[b]-predicted[a]
            if old <= 0 or not .5*old <= new <= 2*old:
                return current
        return predicted

    # 현재 박스를 기존 추적에 연결하고 오래 사라진 추적을 만료합니다.
    def update(self, boxes, timestamp):
        # 설정된 유예 시간 동안 박스가 나타나지 않은 추적을 종료합니다. 연결이 항상 정확한 것은 아닙니다.
        expired=[i for i,t in self.tracks.items() if timestamp-t['seen'] > self.max_age]
        for i in expired: self.expired.append((i,self.tracks.pop(i)))
        pairs=sorted(((max(iou(t['box'],box),iou(self.predicted_box(t,timestamp),box)),i,j) for i,t in self.tracks.items() for j,box in enumerate(boxes)),reverse=True)
        used_tracks=set();used_boxes=set();matches={}
        for overlap,i,j in pairs:
            if overlap < self.min_iou: break
            if i not in used_tracks and j not in used_boxes:
                used_tracks.add(i);used_boxes.add(j);matches[j]=i
        # 완전히 겹치지 않는 재등장도 제한된 거리와 크기에서 연결한다.
        # 후보가 양쪽에서 유일할 때만 연결해 여러 차량을 임의로 합치지 않는다.
        reconnect=[]
        for i,t in self.tracks.items():
            if i in used_tracks or not .20 <= timestamp-t['seen'] <= self.max_age:
                continue
            current=t['box'];previous=t.get('previous_box');prev_time=t.get('previous_seen')
            width=current[2]-current[0];height=current[3]-current[1]
            if width<=0 or height<=0:continue
            cx=(current[0]+current[2])/2;cy=(current[1]+current[3])/2
            if previous is not None and prev_time is not None and t['seen']>prev_time:
                factor=min((timestamp-t['seen'])/(t['seen']-prev_time),10.0)
                cx+=factor*(cx-(previous[0]+previous[2])/2)
                cy+=factor*(cy-(previous[1]+previous[3])/2)
            for j,box in enumerate(boxes):
                if j in used_boxes:continue
                w=box[2]-box[0];h=box[3]-box[1]
                if not .65*width<=w<=1.55*width or not .65*height<=h<=1.55*height:continue
                dx=((box[0]+box[2])/2-cx)/width
                dy=((box[1]+box[3])/2-cy)/height
                if dx*dx+dy*dy<=1.25**2:
                    reconnect.append((i,j))
        track_count={i:sum(a==i for a,b in reconnect) for i,j in reconnect}
        box_count={j:sum(b==j for a,b in reconnect) for i,j in reconnect}
        for i,j in reconnect:
            if track_count[i]==1 and box_count[j]==1:
                matches[j]=i;used_tracks.add(i);used_boxes.add(j)
        found=[]
        for j,box in enumerate(boxes):
            tid=matches.get(j)
            if tid is None:
                tid=self.next_id;self.next_id+=1
                self.tracks[tid]={'box':box,'first_seen':timestamp,'seen':timestamp,'last_ocr':None,'history':[]}
            track=self.tracks[tid]
            if j in matches:
                track['previous_box']=track['box'];track['previous_seen']=track['seen']
            track['box']=box;track['seen']=timestamp
            found.append((tid,track))
        return found

    # 유예 시간이 끝난 추적을 꺼내 반환합니다.
    def pop_expired(self):
        expired,self.expired=self.expired,[]
        return expired

    # 영상 종료 시 남은 추적을 반환하고 추적 상태를 비웁니다.
    def finish(self):
        remaining=self.pop_expired()+list(self.tracks.items())
        self.tracks.clear()
        return remaining

    # 해당 추적이 일반 OCR 간격에 도달했는지 확인합니다.
    def due(self,track,timestamp):
        return track['last_ocr'] is None or timestamp-track['last_ocr'] >= self.ocr_interval-1e-9

    # 일반 판독 시각과 결과를 제한된 추적 기록에 추가합니다.
    def add(self,track,timestamp,result):
        track['last_ocr']=timestamp
        # 동일 프레임의 재판독 여러 후보를 다수결에서 여러 표로 세지 않는다.
        track['history'].append({'frame_time':timestamp,'result':result})
        track['history']=track['history'][-self.max_history:]

    # 일반 판독 이력을 모아 후보와 확인 필요 사유를 정리합니다.
    def summarize(self,track,quality=None):
        history=[x for x in track['history'] if x['result'].get('plate_number')]
        if not history:
            return analyze_candidates([],quality)
        frame_candidates=[]
        for entry in history:
            r=entry['result']
            frame_candidates.append({'raw_text':r['raw_text'],'ocr_confidence':r['ocr_confidence'],
                                     'method':r.get('method','original'),'frame_time':entry['frame_time']})
        summary=analyze_candidates(frame_candidates,quality)
        # 단일 프레임 내 재판독 충돌도 숨기지 않는다.
        reasons=set(summary['reasons'])
        for entry in history: reasons.update(entry['result'].get('reasons',[]))
        summary['reasons']=sorted(reasons);summary['review_required']=bool(reasons)
        summary['frame_count']=len(history)
        return summary

# 영상 전용 설정. 시간은 입력 영상의 타임스탬프 기준이다.
# 재판독 목표·최저 신뢰도·후보와 대기열 제한을 정의합니다.
@dataclass(frozen=True)
class RetryConfig:
    target: float = 0.95
    min_width: int = 1
    min_height: int = 1
    max_images: int = 3
    min_sample_gap: float = 0.25
    max_retries: int = 1
    min_retry_confidence: float = 0.8
    max_pending: int = 16
    max_wait: float = 5.0
    review_threshold: float = 0.8


# 일반 OCR을 한 번 실행하고 품질 차단 사용 여부를 반영합니다.
def recognize_original(crop, recognize_once, quality, config, gate=True):
    # 영상에서는 흐림·노출 경고만으로 OCR을 차단하지 않는다.
    # 기존 48x14 등 일반 판독 최소 크기만 적용한다.
    if gate and 'plate_too_small' in quality['issues']:
        result=analyze_candidates([])
        result.update(ocr_skipped=True,reasons=['quality_gate','plate_too_small'])
        return result
    first=dict(recognize_once(crop),method='original')
    result=analyze_candidates([first],retry_threshold=config.target,review_threshold=config.review_threshold)
    result['ocr_skipped']=False
    return result


# 추적별 이미지 후보와 비동기 재판독 대기열을 관리합니다.
class DeferredReview:
    """추적 대상별 crop 버퍼 및 동일 모델을 순차 호출하는 재판독 큐."""
    # 재판독 설정과 빈 작업 대기열을 만듭니다.
    def __init__(self, config=None):
        self.config=config or RetryConfig()
        self.pending=[]

    # 해당 추적의 후보 이미지·판독 결과·호출 횟수를 초기화하거나 반환합니다.
    def state(self,track):
        if 'deferred' not in track:
            track['deferred']={'images':[], 'evidence':[], 'high_texts':[],
                               'attempts':0, 'ordinary_calls':0, 'errors':[],
                               'best_quality':None, 'last_sample':None,
                               'retry_started':False, 'retry_reason':None, 'max_ordinary_confidence':None}
        return track['deferred']

    # 일반 또는 재판독 결과와 신뢰도를 추적별 근거에 기록합니다.
    def observe(self,track,result,frame_id,timestamp,quality,detection,method='original'):
        state=self.state(track)
        if result.get('ocr_skipped') or result.get('ocr_confidence') is None:
            return
        candidate={'raw_text':result['raw_text'],'plate_number':result['plate_number'],
                   'valid':result['valid'],'ocr_confidence':result['ocr_confidence'],
                   'method':method,'frame':frame_id,'frame_time':timestamp,
                   'bbox':list(detection['bbox']),'quality':quality}
        if method=='original':
            current=state['max_ordinary_confidence']
            state['max_ordinary_confidence']=candidate['ocr_confidence'] if current is None else max(current,candidate['ocr_confidence'])
        state['evidence'].append(candidate)
        # 최고 신뢰도 기록이 긴 추적에서 사라지지 않게 유지. 같은 프레임의
        # 보정/원본은 독립된 일치 증거로 세지 않는다.
        state['evidence'].sort(key=lambda c:(c['valid'],c['ocr_confidence']),reverse=True)
        state['evidence']=state['evidence'][:20]
        if candidate['valid'] and candidate['ocr_confidence']>=self.config.target:
            texts=state['high_texts']
            if candidate['plate_number'] not in texts and len(texts)<2:
                texts.append(candidate['plate_number'])

    # 최고 판독, 목표 도달, 재판독 일치 및 최종 확정 여부를 판단합니다.
    def summary(self,track):
        state=self.state(track); evidence=state['evidence']; cfg=self.config
        # 일반 판독과 재판독의 신뢰도 및 문자 일치 여부를 따로 고려합니다.
        best=evidence[0] if evidence else None
        if best is None:
            result=analyze_candidates([])
            result.update(target_met=False,confirmed=False,matching_frames=0,matching_original_enhanced=False)
            return result
        text=best['plate_number']
        matching={c['frame'] for c in evidence if c['valid'] and c['plate_number']==text
                  and c['ocr_confidence']>=min(cfg.review_threshold,cfg.target)}
        matching_methods={}
        for c in evidence:
            if c['valid'] and c['plate_number']==text and c['ocr_confidence']>=min(cfg.review_threshold,cfg.target):
                matching_methods.setdefault(c['frame'],set()).add(c.get('method'))
        same_image_agreement=any({'original','enhanced'} <= methods for methods in matching_methods.values())
        high=bool(best['valid'] and best['ocr_confidence']>=cfg.target)
        conflict=len(state['high_texts'])>1
        originals=[c for c in evidence if c['method']=='original' and c['valid']]
        strongest_original=max(originals,key=lambda c:c['ocr_confidence']) if originals else None
        best_is_retry=best.get('method')=='enhanced'
        retry_agreement=bool(best_is_retry and strongest_original and strongest_original['plate_number']==text)
        confirmed=high and not conflict and (not best_is_retry or retry_agreement)
        reasons=[]
        if not best['valid']: reasons.append('plate_format_invalid')
        if not high: reasons.append('target_not_met')
        if high and best_is_retry and not retry_agreement: reasons.append('retry_disagreement')
        if conflict: reasons.append('high_confidence_disagreement')
        result={**best,'target_met':high,'confirmed':confirmed,'matching_frames':len(matching),
                'matching_original_enhanced':same_image_agreement,'retry_agreement':retry_agreement,
                'review_required':not confirmed,'reasons':reasons,'confidence_calibrated':False,
                'estimated_correct_probability':None,
                'candidates':[{k:v for k,v in c.items() if k!='quality'} for c in evidence]}
        return result

    # 품질 점수와 시간 간격을 고려해 재판독용 이미지를 최대 개수만 보관합니다.
    def keep_image(self,track,crop,quality,detection,frame_id,timestamp,result=None):
        state=self.state(track); cfg=self.config; m=quality['metrics']
        if self.summary(track)['target_met']:
            state['images'].clear()
            return
        if state['retry_started'] and not any(item['track'] is track for item in self.pending):
            state['images'].clear()
            return
        if m['width']<cfg.min_width or m['height']<cfg.min_height:
            return
        # 크기·선명도·노출·경계 잘림을 점수화한다. 흐리거나 어둡다는 이유만으로
        # 배제하지 않으며, OCR이 실행되지 않은 프레임도 보관할 수 있다.
        size=min(1.0, math.sqrt(m['width']*m['height']/(200*60)))
        sharp=min(1.0,math.log1p(max(0,m['laplacian_variance']))/math.log1p(500))
        exposure=max(0.0,1.0-abs(m['mean_brightness']-128)/128)
        exposure*=1.0-max(m['dark_fraction'],m['bright_fraction'])
        conf=(result or {}).get('ocr_confidence')
        score=.45*size+.35*sharp+.20*exposure
        if conf is not None: score=.90*score+.10*conf
        if m['frame_boundary_clipped']: score*=.5
        images=state['images']
        entry={'score':score,'frame':frame_id,'frame_time':timestamp,'quality':quality,
               'detection':dict(detection)}
        near=[i for i,c in enumerate(images) if abs(c['frame_time']-timestamp)<cfg.min_sample_gap]
        if near:
            i=near[0]
            if images[i]['score']>=score:return
            # 교체 후 다른 후보와도 최소 간격을 유지한다.
            if any(images[j]['score']>=score for j in near):return
            for j in reversed(near):images.pop(j)
        elif len(images)>=cfg.max_images:
            if min(c['score'] for c in images)>=score:return
            images.pop(min(range(len(images)),key=lambda i:images[i]['score']))
        entry['crop']=crop.copy()
        images.append(entry);images.sort(key=lambda c:c['score'],reverse=True)

    # 종료 추적을 목표치와 80% 하한으로 분류하고 필요한 재판독을 대기열에 넣습니다.
    def enqueue(self,track_id,track,source,timestamp,end_reason):
        state=self.state(track)
        # 시간 경과 중 이미 대기 중이던 추적이 사라진 경우, 동일 작업을 재등록하지 않는다.
        for item in self.pending:
            if item['track'] is track:
                item['ended'] = end_reason != 'active_wait'
                if item['ended']:
                    item['end_reason'] = end_reason
                return None
        item={'track_id':track_id,'track':track,'source':str(source),'queued_at':timestamp,
              'end_reason':end_reason, 'ended':end_reason != 'active_wait'}
        # 목표 도달(단일 고신뢰도 포함) 시 추가 추론하지 않고 최종 판정만 한다.
        if self.summary(track)['target_met']:
            return self.finalize(item) if item['ended'] else None
        if state['retry_started']:
            return self.finalize(item, state['retry_reason']) if item['ended'] else None
        highest=state['max_ordinary_confidence']
        if highest is None or highest < self.config.min_retry_confidence:
            return self.finalize(item,'retry_below_min_confidence') if item['ended'] else None
        if not state['images']:
            return self.finalize(item,'no_retry_candidate') if item['ended'] else None
        if len(self.pending)>=self.config.max_pending:
            state['retry_started'] = True
            state['retry_reason'] = 'retry_queue_full'
            return self.finalize(item,'retry_queue_full') if item['ended'] else None
        state['retry_started'] = True
        self.pending.append(item)
        return None

    # 한 추적의 확정·수동 검토·저신뢰 제외 결과를 만들고 후보 이미지를 해제합니다.
    def finalize(self,item,reason=None):
        track=item['track'];state=self.state(track);summary=self.summary(track)
        reasons=list(summary['reasons'])
        if reason:reasons.append(reason)
        if state['errors']:reasons.append('retry_error')
        summary['reasons']=list(dict.fromkeys(reasons))
        skipped=reason=='retry_below_min_confidence'
        summary['review_required']=not summary['confirmed'] and not skipped
        event={'event_type':'track_final','source':item['source'],'track_id':item['track_id'],
               'video_time_seconds':round(track['seen'],3),'end_reason':item['end_reason'],
               'last_frame':track.get('last_frame'),'last_bbox':track.get('box'),
               'ordinary_ocr_calls':state['ordinary_calls'],'max_ordinary_confidence':state['max_ordinary_confidence'],
               'retry_min_confidence':self.config.min_retry_confidence,'retry_attempts':state['attempts'],
               'retry_errors':state['errors'],'analysis':summary,
               'status':('confirmed' if summary['confirmed'] else
                         'retry_skipped_low_confidence' if skipped else 'manual_review')}
        state['images'].clear()
        return event

    # 영상 시간 기준으로 너무 오래 대기한 재판독 작업을 종료합니다.
    def expire_pending(self,timestamp):
        ready=[];remaining=[]
        for item in self.pending:
            if timestamp-item['queued_at']>self.config.max_wait:
                self.state(item['track'])['retry_reason'] = 'retry_queue_timeout'
                self.state(item['track'])['images'].clear()
                if item['ended']:
                    ready.append(self.finalize(item,'retry_queue_timeout'))
            else:remaining.append(item)
        self.pending=remaining
        return ready

    # 대기 중인 후보 하나를 별도 OCR로 최대 한 번 재판독합니다.
    def step(self,recognize_once):
        """한 번에 최대 OCR 1회. 정상 영상 처리와 같은 모델을 순차 사용."""
        if not self.pending:return None
        item=self.pending[0];track=item['track'];state=self.state(track)
        # 대기 중 일반 OCR이 목표에 도달했으면 보정 추론을 하지 않는다.
        if self.summary(track)['target_met'] or not state['images']:
            self.pending.pop(0)
            state['images'].clear()
            return self.finalize(item) if item['ended'] else None
        candidate=state['images'].pop(0)
        state['attempts']+=1
        try:
            raw=dict(recognize_once(enhance_plate(candidate['crop'])),method='enhanced')
            result=analyze_candidates([raw],retry_threshold=self.config.target,
                                      review_threshold=self.config.review_threshold)
            self.observe(track,result,candidate['frame'],candidate['frame_time'],
                         candidate['quality'],candidate['detection'],method='enhanced')
        except Exception as exc:
            state['errors'].append(str(exc))
        if self.summary(track)['target_met'] or not state['images'] or state['attempts']>=1:
            self.pending.pop(0)
            state['images'].clear()
            return self.finalize(item) if item['ended'] else None
        return None


# 별도 실험에서 수동 검토 항목을 SQLite에 보관합니다.
class ReviewStore:
    """별도 SQLite 검토 목록. 추론 신뢰도를 실제 정확도로 취급하지 않는다."""
    # 검토 데이터베이스와 테이블을 준비합니다.
    def __init__(self,path):
        self.db=sqlite3.connect(str(path))
        self.db.execute('''CREATE TABLE IF NOT EXISTS review_items (
            id INTEGER PRIMARY KEY, run_id TEXT NOT NULL, track_id INTEGER NOT NULL,
            status TEXT NOT NULL DEFAULT 'open', payload TEXT NOT NULL,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
            UNIQUE(run_id,track_id))''')
        self.db.commit()
    # 수동 검토 항목을 저장하거나 같은 추적의 내용을 갱신합니다.
    def put(self,run_id,track_id,payload):
        now=datetime.now(timezone.utc).isoformat()
        self.db.execute('''INSERT INTO review_items(run_id,track_id,payload,created_at,updated_at)
          VALUES(?,?,?,?,?) ON CONFLICT(run_id,track_id) DO UPDATE SET payload=excluded.payload,
          updated_at=excluded.updated_at''',(run_id,track_id,json.dumps(payload,ensure_ascii=False),now,now))
        self.db.commit()
    # 요청한 상태의 검토 항목을 조회합니다.
    def list(self,status='open'):
        rows=self.db.execute('SELECT id,run_id,track_id,status,payload,created_at,updated_at FROM review_items WHERE status=? ORDER BY id',(status,)).fetchall()
        keys=['id','run_id','track_id','status','payload','created_at','updated_at']
        return [dict(zip(keys,(*r[:4],json.loads(r[4]),*r[5:]))) for r in rows]
    # 지정한 검토 항목을 완료 처리합니다.
    def resolve(self,item_id):
        now=datetime.now(timezone.utc).isoformat()
        cursor=self.db.execute("UPDATE review_items SET status='resolved', updated_at=? WHERE id=? AND status='open'",(now,item_id))
        self.db.commit()
        return bool(cursor.rowcount)
    # 데이터베이스 연결을 닫습니다.
    def close(self): self.db.close()
