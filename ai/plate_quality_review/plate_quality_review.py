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

# 문자를 숫자·한글·기타로 나눠 판독 차이를 분석합니다.
def _charset_type(c):
    return 'digit' if c.isdigit() else ('hangul' if '가' <= c <= '힣' else 'other')

# OCR 후보의 번호판 형식·신뢰도·불일치를 분석합니다.
def analyze_candidates(candidates, quality=None, target_threshold=0.95, review_threshold=0.8):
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

# 단일 이미지에서 일반 OCR을 한 번 실행합니다.
def recognize_with_review(crop, recognize_once, quality, gate=True, target_threshold=0.95, review_threshold=0.8):
    if gate and quality['decision']=='request_better_frame':
        result=analyze_candidates([],quality,target_threshold,review_threshold)
        result['reasons']=['quality_gate']+quality['issues']
        result['ocr_skipped']=True
        return result
    first=dict(recognize_once(crop)); first['method']='original'
    result=analyze_candidates([first],quality,target_threshold,review_threshold)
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
    def __init__(self, max_age=1.0, min_iou=.2, ocr_interval=.5, max_history=10, reconnect_min_gap=.20,
                 appearance_match=False):
        self.max_age=max_age;self.min_iou=min_iou;self.ocr_interval=ocr_interval;self.max_history=max_history
        self.reconnect_min_gap=reconnect_min_gap
        self.appearance_match=appearance_match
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
    def update(self, boxes, timestamp, appearances=None):
        # 설정된 유예 시간 동안 박스가 나타나지 않은 추적을 종료합니다. 연결이 항상 정확한 것은 아닙니다.
        expired=[i for i,t in self.tracks.items() if timestamp-t['seen'] >= self.max_age]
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
            if i in used_tracks or not self.reconnect_min_gap <= timestamp-t['seen'] < self.max_age:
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
        # 위치가 크게 달라져도 번호판 이미지의 글자·윤곽 패턴이 충분히 유사한 경우
        # 기존 추적에 연결한다. 다중 차량에서 애매한 후보는 연결하지 않는다.
        if self.appearance_match and appearances is not None:
            similar=[]
            for i,track in self.tracks.items():
                if i in used_tracks:continue
                references=track.get('appearances', [])
                for j,feature in enumerate(appearances):
                    if j in used_boxes or feature is None or not references:continue
                    score=max(float(np.dot(feature, ref)) for ref in references)
                    if score >= .91:similar.append((i,j))
            for i,j in similar:
                if sum(a==i for a,b in similar)==1 and sum(b==j for a,b in similar)==1:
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
            if self.appearance_match and appearances is not None and appearances[j] is not None:
                references=track.setdefault('appearances', [])
                references.append(appearances[j]);del references[:-3]
            found.append((tid,track))
        return found

    @staticmethod
    def appearance(crop):
        """작은 정규화 영상의 문자 윤곽을 비교하며 OCR 문자열을 사용하지 않는다."""
        if crop is None or crop.size == 0 or crop.shape[0] < 12 or crop.shape[1] < 40:
            return None
        gray=cv2.cvtColor(crop,cv2.COLOR_BGR2GRAY)
        gray=cv2.resize(gray,(96,32),interpolation=cv2.INTER_AREA).astype(np.float32)
        detail=gray-cv2.GaussianBlur(gray,(0,0),2.0)
        norm=float(np.linalg.norm(detail))
        if norm < 3.0*math.sqrt(detail.size):return None
        return (detail/norm).reshape(-1)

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
        # 동일 프레임의 후보를 다수결에서 여러 표로 세지 않는다.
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
        # 단일 프레임 내 후보 충돌도 숨기지 않는다.
        reasons=set(summary['reasons'])
        for entry in history: reasons.update(entry['result'].get('reasons',[]))
        summary['reasons']=sorted(reasons);summary['review_required']=bool(reasons)
        summary['frame_count']=len(history)
        return summary

# 일반 OCR 판독에 사용할 신뢰도 기준.
@dataclass(frozen=True)
class OcrConfig:
    target: float = 0.95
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
    result=analyze_candidates([first],target_threshold=config.target,review_threshold=config.review_threshold)
    result['ocr_skipped']=False
    return result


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
