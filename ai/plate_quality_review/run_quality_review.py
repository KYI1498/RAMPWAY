"""YOLO + TrOCR 번호판 품질 평가 (이미지/영상 실험용 CLI)."""
from __future__ import annotations
import argparse,json,math,sys,tempfile,uuid
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
import cv2
import numpy as np
from plate_quality_review import (QualityConfig,ReviewStore,FrameTracker,assess_quality,
                                  recognize_with_review,analyze_candidates,recognize_original)
from rampway_review import RampwayReview

IMAGE_EXT={'.jpg','.jpeg','.png','.bmp','.webp','.tif','.tiff'}
VIDEO_EXT={'.mp4','.avi','.mov','.mkv','.wmv','.m4v','.webm'}

# 저장된 TrOCR 모델과 전처리·토크나이저를 복원해 OCR을 실행합니다.
class TrOCRReader:
    """기존 TrOCR과 번호판 전용 경량 Transformer 체크포인트를 읽는다."""
    # 모델 폴더 또는 지원하는 단일 PT에서 추론 환경을 불러옵니다.
    def __init__(self,path,device):
        import torch
        self.torch=torch;self.device=torch.device(device);path=Path(path)
        self.light_reader=None
        self.crop_margin=.03
        bundle=None
        if path.is_file() and path.suffix.lower() in ('.pt','.pth'):
            bundle=torch.load(path,map_location='cpu',weights_only=True)
            # 경량 OCR은 Hugging Face TrOCR 라이브러리를 사용하지 않는다.
            if isinstance(bundle,dict) and {'state_dict','chars','dim','layers'} <= bundle.keys() and 'format' not in bundle:
                from plate_transformer_engine import PlateTransformerOCR
                self.light_reader=PlateTransformerOCR(path,self.device,checkpoint=bundle)
                self.model=self.light_reader.model
                self.crop_margin=self.light_reader.margin
                return
            if not isinstance(bundle,dict) or bundle.get('format')!='ko-trocr-v1':
                raise ValueError('지원하지 않는 OCR PT 형식입니다. TrOCR 또는 경량 Transformer 모델을 지정하세요.')
        elif not path.is_dir():
            raise FileNotFoundError(f'TrOCR 모델을 찾을 수 없습니다: {path}')
        from transformers import (AutoTokenizer,TrOCRProcessor,ViTImageProcessor,
                                  VisionEncoderDecoderConfig,VisionEncoderDecoderModel,GenerationConfig)
        # 모델 폴더의 이미지 전처리기와 토크나이저를 오프라인으로 복원합니다.
        def processors(folder):
            cfg=folder/'processor_config.json'
            raw=json.loads(cfg.read_text(encoding='utf8')) if cfg.is_file() else {}
            nested=raw.get('image_processor')
            processor=(ViTImageProcessor(**nested) if isinstance(nested,dict) and nested.get('image_processor_type')=='ViTImageProcessor'
                       else TrOCRProcessor.from_pretrained(folder,local_files_only=True))
            return processor,AutoTokenizer.from_pretrained(folder,local_files_only=True)
        if path.is_dir():
            if not (path/'config.json').exists() and (path/'best'/'config.json').is_file(): path=path/'best'
            self.processor,self.tokenizer=processors(path)
            self.model=VisionEncoderDecoderModel.from_pretrained(path,local_files_only=True).float().to(self.device).eval()
        else:
            files=bundle.get('files');required={'config.json','generation_config.json','tokenizer_config.json','tokenizer.json'}
            allowed=required|{'processor_config.json','preprocessor_config.json','special_tokens_map.json','added_tokens.json',
                              'vocab.txt','vocab.json','merges.txt','tokenizer.model','sentencepiece.bpe.model','spiece.model','chat_template.jinja'}
            if not isinstance(files,dict) or not required<=files.keys() or files.keys()-allowed or not all(isinstance(x,bytes) and len(x)<=20_000_000 for x in files.values()):
                raise ValueError('TrOCR PT의 설정 파일이 올바르지 않습니다.')
            with tempfile.TemporaryDirectory(prefix='plate-ocr-') as temp:
                folder=Path(temp)
                for name,data in files.items():(folder/name).write_bytes(data)
                self.processor,self.tokenizer=processors(folder)
                config=VisionEncoderDecoderConfig.from_pretrained(folder,local_files_only=True)
                generation=GenerationConfig.from_pretrained(folder,local_files_only=True)
            dtype=torch.float16 if bundle.get('optimization')=='fp16' and self.device.type=='cuda' else torch.float32
            self.model,info=VisionEncoderDecoderModel.from_pretrained(None,config=config,state_dict=bundle['state_dict'],
                torch_dtype=dtype,local_files_only=True,output_loading_info=True)
            for key in ('missing_keys','unexpected_keys','mismatched_keys','error_msgs'):
                if info.get(key):raise ValueError(f'모델 가중치 복원 실패: {key}: {info[key]}')
            self.model.generation_config=generation
            self.model=self.model.to(self.device).eval()

    # 번호판 크롭을 인식하고 생성 문자와 평균 토큰 신뢰도를 반환합니다.
    def recognize(self,crop):
        if self.light_reader is not None:
            text,confidence=self.light_reader.recognize(crop)
            return {'raw_text':text,'ocr_confidence':confidence}
        from PIL import Image
        torch=self.torch
        rgb=cv2.cvtColor(crop,cv2.COLOR_BGR2RGB)
        with torch.inference_mode():
            pixels=self.processor(images=Image.fromarray(rgb),return_tensors='pt').pixel_values.to(device=self.device,dtype=self.model.dtype)
            output=self.model.generate(pixel_values=pixels,max_new_tokens=32,num_beams=1,do_sample=False,
                                       return_dict_in_generate=True,output_scores=True)
            text=self.tokenizer.batch_decode(output.sequences,skip_special_tokens=True)[0].strip()
            probabilities=[]
            if output.scores:
                scores=self.model.compute_transition_scores(output.sequences,output.scores,normalize_logits=True)[0]
                ids=output.sequences[0,-len(output.scores):]
                probabilities=[float(x.exp().item()) for token,x in zip(ids.tolist(),scores)
                               if token not in set(self.tokenizer.all_special_ids)]
        return {'raw_text':text,'ocr_confidence':float(np.mean(probabilities)) if probabilities else 0.0}

# 한글 경로를 포함한 이미지 파일을 OpenCV 배열로 읽습니다.
def read_image(path):
    image=cv2.imdecode(np.fromfile(str(path),dtype=np.uint8),cv2.IMREAD_COLOR)
    if image is None:raise ValueError(f'이미지를 읽을 수 없습니다: {path}')
    return image

# YOLO 결과에서 유효한 박스·신뢰도·선택적 외곽선을 추출합니다.
def detections_for(detector,frame,imgsz,conf,device):
    result=detector.predict(source=frame,imgsz=imgsz,conf=conf,iou=.45,device=device,verbose=False)[0]
    h,w=frame.shape[:2];items=[]
    if result.boxes is None:return items
    polygons=result.masks.xy if result.masks is not None else []
    for i,box in enumerate(result.boxes):
        x1,y1,x2,y2=map(int,box.xyxy[0].tolist())
        x1,y1=max(0,x1),max(0,y1);x2,y2=min(w,x2),min(h,y2)
        if x2<=x1 or y2<=y1:continue
        polygon=polygons[i].tolist() if i<len(polygons) and len(polygons[i])>=3 else None
        items.append({'bbox':[x1,y1,x2,y2],'detection_confidence':float(box.conf[0]),'polygon':polygon})
    return items

# 한 프레임의 탐지·추적·품질 측정·일반 OCR과 후보 이미지 보관을 수행합니다.
def handle_frame(frame,source,frame_id,timestamp,detector,reader,tracker,store,args,run_id,deferred=None):
    detections=detections_for(detector,frame,args.imgsz,args.conf,args.yolo_device)
    appearances=None
    if tracker.appearance_match:
        appearances=[tracker.appearance(frame[y1:y2,x1:x2]) for x1,y1,x2,y2 in (d['bbox'] for d in detections)]
    tracks=tracker.update([d['bbox'] for d in detections],timestamp,appearances)
    events=[]
    for detection,(track_id,track) in zip(detections,tracks):
        x1,y1,x2,y2=detection['bbox']; crop=frame[y1:y2,x1:x2]
        quality=assess_quality(crop,detection['bbox'],frame.shape,detection['polygon'],args.quality_config)
        # 체크포인트의 학습용 crop 여백을 적용한다.
        margin=getattr(reader,'crop_margin',.03)
        px,py=round((x2-x1)*margin),round((y2-y1)*margin)
        height,width=frame.shape[:2]
        ocr_crop=frame[max(0,y1-py):min(height,y2+py),max(0,x1-px):min(width,x2+px)]
        finalized = deferred is not None and getattr(deferred,'is_finalized',lambda _track: False)(track)
        due=not finalized and tracker.due(track,timestamp) and (deferred is None or not deferred.summary(track)['confirmed'])
        result=None
        if due:
            if deferred is None:
                result=recognize_with_review(ocr_crop,reader.recognize,quality,gate=not args.no_quality_gate,
                                             target_threshold=args.target_threshold,review_threshold=args.review_threshold)
            else:
                # 영상에서는 고정 픽셀 크기로 일반 OCR을 생략하지 않는다.
                result=recognize_original(ocr_crop,reader.recognize,quality,deferred.config,gate=False)
                if not result['ocr_skipped']:
                    deferred.state(track)['ordinary_calls']+=1
                    deferred.observe(track,result,frame_id,timestamp,quality,detection)
            tracker.add(track,timestamp,result)
        if deferred is not None:
            track['last_frame']=frame_id
            deferred.keep_image(track,ocr_crop,quality,detection,frame_id,timestamp,result)
            summary=deferred.summary(track)
        else:
            summary=tracker.summarize(track,quality)
        if args.calibration is not None and summary.get('ocr_confidence') is not None:
            from calibrate_ocr_confidence import predict
            summary['estimated_correct_probability']=predict(args.calibration['blocks'],summary['ocr_confidence'])
            summary['confidence_calibrated']=True
            summary['calibration_model_id']=args.calibration['model_id']
        # 품질 게이트 시 과거 판독은 참고로만 남기고 현재 프레임의 부족 사유를 표시한다.
        current_skipped=bool(result and result['ocr_skipped'])
        reasons=set(summary['reasons'])
        if deferred is None:
            if current_skipped:reasons.update(result['reasons'])
            if not due and quality['decision']=='request_better_frame':reasons.update(quality['issues'])
        event={'source':str(source),'frame':frame_id,'video_time_seconds':round(timestamp,3),
               'track_id':track_id,**detection,'quality':quality,'ocr_attempted':bool(due and not current_skipped),
               'ocr_skipped_for_quality':current_skipped,'latest_attempt':result,
               'analysis':{**summary,'reasons':sorted(reasons),'review_required':bool(reasons)},
               'caution':('품질 판정과 오류 유형은 검증 전 휴리스틱입니다. 보정 추정치는 사용한 데이터에 한정됩니다.'
                          if args.calibration is not None else
                          '품질 판정과 오류 유형은 검증 전 휴리스틱이며, 신뢰도는 보정되지 않았습니다.')}
        if deferred is not None:
            event['candidate_buffer_size']=len(deferred.state(track)['images'])
            event['analysis']['review_required']=False  # 영상의 수동 검토 확정은 종료 시점에만
            event['analysis']['provisional']=True
        elif event['analysis']['review_required']:
            store.put(run_id,track_id,event)
        events.append(event)
    return {'source':str(source),'frame':frame_id,'video_time_seconds':round(timestamp,3),
            'status':'detected' if events else 'no_detection','plates':events}

# 종료 추적을 JSONL에 기록하고 필요한 경우 수동 검토 목록에 넣습니다.
def write_final(event,out,store,run_id,args):
    if event is None:return
    summary=event['analysis']
    if args.calibration is not None and summary.get('ocr_confidence') is not None:
        from calibrate_ocr_confidence import predict
        summary['estimated_correct_probability']=predict(args.calibration['blocks'],summary['ocr_confidence'])
        summary['confidence_calibrated']=True
        summary['calibration_model_id']=args.calibration['model_id']
    event['ordinary_ocr_model']=str(args.ocr)
    event = {key: value for key, value in event.items() if key != 'selected_crop'}
    if hasattr(event.get('recognized_at'), 'isoformat'):
        event['recognized_at'] = event['recognized_at'].isoformat()
    out.write(json.dumps(event,ensure_ascii=False,default=str)+'\n')
    if summary['review_required']:store.put(run_id,event['track_id'],event)


# 명령행 옵션을 확인하고 이미지 또는 동영상 품질 시험을 실행합니다.
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest='command',required=True)
    run=sub.add_parser('run',help='이미지·영상 분석')
    run.add_argument('--source',type=Path,required=True,help='이미지, 이미지 폴더 또는 영상 파일')
    run.add_argument('--yolo',type=Path,default=Path(__file__).resolve().parents[1] / 'models' / 'Rwdetect.pt')
    run.add_argument('--ocr',type=Path,default=Path(__file__).resolve().parents[1] / 'models' / 'RwOCR.pt',help='일반 OCR 모델')
    run.add_argument('--output',type=Path,required=True,help='새 결과 폴더 (기존 폴더는 덮어쓰지 않음)')
    run.add_argument('--device',default='auto',help='auto, cpu, cuda:0')
    run.add_argument('--imgsz',type=int,default=640);run.add_argument('--conf',type=float,default=.25)
    run.add_argument('--stride',type=int,default=5,help='영상 프레임 처리 간격')
    run.add_argument('--max-frames',type=int,default=0,help='처리할 최대 프레임 수, 0은 전체')
    run.add_argument('--ocr-interval',type=float,default=.5,help='동일 추적 대상 판독 간격(영상 시간, 초)')
    run.add_argument('--track-iou',type=float,default=.2,help='추적 상자 최소 IoU (작을수록 오연결 위험 증가)')
    run.add_argument('--track-max-age',type=float,default=1.0,help='추적 유지 시간(영상 시간, 초)')
    run.add_argument('--target-threshold',type=float,default=.985);run.add_argument('--review-threshold',type=float,default=.8)
    run.add_argument('--no-quality-gate',action='store_true',help='이미지 입력에서 품질 경고를 유지하며 OCR 실행')
    run.add_argument('--quality-config',type=Path,help='품질 임계값 JSON (미지정 시 실험용 기본값)')
    run.add_argument('--calibration',type=Path,help='별도 학습 및 검증한 신뢰도 보정 JSON')
    run.add_argument('--model-id',help='보정 JSON을 사용할 때 일치해야 하는 모델·처리 정책 식별자')
    queue=sub.add_parser('queue',help='재검토 목록 조회·완료')
    queue.add_argument('--database',type=Path,required=True)
    queue.add_argument('--status',choices=['open','resolved'],default='open')
    queue.add_argument('--resolve',type=int,help='검토 완료할 항목 ID')
    args=parser.parse_args()
    if args.command=='queue':
        if not args.database.is_file():raise FileNotFoundError(args.database)
        store=ReviewStore(args.database)
        try:
            if args.resolve is not None:
                if not store.resolve(args.resolve):raise ValueError('열린 검토 항목을 찾을 수 없습니다.')
            print(json.dumps(store.list(args.status),ensure_ascii=False,indent=2))
        finally:store.close()
        return
    if args.stride<1 or args.imgsz<1 or args.max_frames<0 or args.ocr_interval<=0 or args.track_max_age<=0 or not 0<=args.track_iou<=1 or not 0<=args.conf<=1 or not 0<=args.target_threshold<=1 or not 0<=args.review_threshold<=1:
        parser.error('stride/imgsz는 양수, max-frames는 0 이상, OCR 간격은 양수, 신뢰도 값은 0~1이어야 합니다.')
    if args.output.exists():raise FileExistsError(f'기존 결과 폴더를 덮어쓰지 않습니다: {args.output}')
    if not args.source.exists():raise FileNotFoundError(args.source)
    import torch
    from ultralytics import YOLO,RTDETR
    from ultralytics.utils.torch_utils import select_device
    device=select_device('0' if args.device=='auto' and torch.cuda.is_available() else ('cpu' if args.device=='auto' else args.device),verbose=False)
    args.yolo_device=str(device)
    args.quality_config=QualityConfig(**json.loads(args.quality_config.read_text(encoding='utf8'))) if args.quality_config else QualityConfig()
    if args.calibration:
        calibration=json.loads(args.calibration.read_text(encoding='utf8'))
        if not args.model_id or calibration.get('model_id')!=args.model_id or calibration.get('method')!='isotonic_step' or not calibration.get('blocks'):
            raise ValueError('보정 파일과 일치하는 --model-id 및 올바른 보정 데이터가 필요합니다.')
        args.calibration=calibration
    detector=RTDETR(str(args.yolo)) if args.yolo.stem.startswith('rtdetr') else YOLO(str(args.yolo))
    reader=TrOCRReader(args.ocr,str(device))
    print(f'OCR: {args.ocr}')
    args.output.mkdir(parents=True,exist_ok=False)
    store=ReviewStore(args.output/'review_queue.sqlite3');run_id=uuid.uuid4().hex
    processed=0
    try:
        with (args.output/'events.jsonl').open('x',encoding='utf8') as out:
            if args.source.is_dir() or args.source.suffix.lower() in IMAGE_EXT:
                images=sorted(p for p in args.source.iterdir() if p.is_file() and p.suffix.lower() in IMAGE_EXT) if args.source.is_dir() else [args.source]
                if not images:raise ValueError('처리할 이미지가 없습니다.')
                for image_path in images[:args.max_frames or None]:
                    tracker=FrameTracker(ocr_interval=args.ocr_interval,min_iou=args.track_iou,max_age=args.track_max_age)
                    # 이미지마다 독립된 추적 식별자: 검토 DB 충돌을 방지한다.
                    event=handle_frame(read_image(image_path),image_path,0,0.,detector,reader,tracker,store,args,uuid.uuid4().hex)
                    out.write(json.dumps(event,ensure_ascii=False)+'\n');processed+=1
            elif args.source.suffix.lower() in VIDEO_EXT:
                cap=cv2.VideoCapture(str(args.source))
                if not cap.isOpened():raise ValueError('영상을 열 수 없습니다.')
                fps=cap.get(cv2.CAP_PROP_FPS)
                if not math.isfinite(fps) or fps<=0:raise ValueError('영상 FPS를 읽을 수 없습니다.')
                tracker=FrameTracker(ocr_interval=args.ocr_interval,min_iou=args.track_iou,max_age=args.track_max_age)
                deferred=RampwayReview()
                try:
                    with (args.output/'track_results.jsonl').open('x',encoding='utf8') as final_out:
                        index=-1;timestamp=0.;end_reason='video_end'
                        while True:
                            ok,frame=cap.read()
                            if not ok:break
                            index+=1
                            if index%args.stride:continue
                            timestamp=index/fps
                            event=handle_frame(frame,args.source,index,timestamp,detector,reader,tracker,store,args,run_id,deferred)
                            out.write(json.dumps(event,ensure_ascii=False)+'\n');processed+=1
                            for tid,track in tracker.pop_expired():
                                write_final(deferred.enqueue(tid,track,args.source,timestamp,'track_lost'),final_out,store,run_id,args)
                            if args.max_frames and processed>=args.max_frames:
                                end_reason='frame_limit';break
                        for tid,track in tracker.finish():
                            write_final(deferred.enqueue(tid,track,args.source,timestamp,end_reason),final_out,store,run_id,args)
                finally:cap.release()
            else:raise ValueError(f'지원하지 않는 입력입니다: {args.source}')
        if (args.output/'track_results.jsonl').exists():
            try:
                from report_quality import report
                report_path=args.output/'판독결과_보고서.txt'
                report(args.output/'track_results.jsonl', report_path)
                print(f'읽기 쉬운 보고서: {report_path}')
            except (ImportError, OSError, ValueError, TypeError, KeyError) as exc:
                print(f'보고서 생성 실패 (원본 결과는 저장됨): {exc}', file=sys.stderr)
        print(f'완료: {processed}프레임/이미지, 장치 {device}')
        print(f'결과: {args.output / "events.jsonl"}')
        if (args.output/'track_results.jsonl').exists():print(f'추적별 최종 결과: {args.output / "track_results.jsonl"}')
        print(f'재검토 항목: {len(store.list())}개 ({args.output / "review_queue.sqlite3"})')
        print('품질 임계값과 OCR 신뢰도 보정의 현장 데이터 검증이 필요합니다.' if args.calibration else
              '품질 임계값과 비보정 OCR 신뢰도는 현장 데이터 검증이 필요합니다.')
    finally:store.close()

if __name__=='__main__':main()
