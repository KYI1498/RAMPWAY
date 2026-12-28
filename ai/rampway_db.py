"""번호판 이벤트 저장. 예약 매칭은 예비 판단이며 최종 처리 권한은 백엔드에 있다."""
import json
import queue
import re
import threading
from datetime import datetime, timezone
from urllib.parse import urlsplit, urlunsplit
from urllib.request import Request, urlopen

CAMERA_TYPES = {'0': 'ENTRY', '1': 'LOADING', '2': 'UNLOADING'}
VOYAGE_KEYS = ('port_id', 'voyage_id', 'voyage_stop_id')


def _is_positive_int(value):
    return not isinstance(value, bool) and isinstance(value, int) and value > 0


def _validate_voyage_values(port_id, voyage_id, voyage_stop_id):
    values = (port_id, voyage_id, voyage_stop_id)
    if any(not _is_positive_int(v) for v in values):
        raise ValueError('운항 식별자는 양의 정수여야 합니다.')
    return {'port_id': port_id, 'voyage_id': voyage_id, 'voyage_stop_id': voyage_stop_id}


class PlateDatabase:
    def __init__(self, dsn, context, connect=None):
        if not dsn:
            raise ValueError('RAMPWAY_DATABASE_URL이 필요합니다')
        for key in ('camera_id', 'recognition_type'):
            if context.get(key) in (None, ''):
                raise ValueError(f'카메라 설정 누락: {key}')
        camera_id = str(context['camera_id'])
        if camera_id not in CAMERA_TYPES or context['recognition_type'] != CAMERA_TYPES[camera_id]:
            raise ValueError('카메라 ID와 인식 유형이 일치하지 않습니다: 0=ENTRY, 1=LOADING, 2=UNLOADING')
        raw_voyage = [context.get(k) for k in VOYAGE_KEYS]
        if all(v in (None, '') for v in raw_voyage):
            voyage_ctx = {k: None for k in VOYAGE_KEYS}
        elif any(v in (None, '') for v in raw_voyage):
            missing = [k for k, v in zip(VOYAGE_KEYS, raw_voyage) if v in (None, '')]
            raise ValueError(f'카메라 설정 누락: {", ".join(missing)}')
        else:
            voyage_ctx = _validate_voyage_values(*raw_voyage)
        self.dsn = dsn
        self.context = {**context, 'camera_id': camera_id, **voyage_ctx}
        self._connect = connect

    def has_context(self):
        c = self.context
        return all(c.get(k) is not None for k in VOYAGE_KEYS)

    def get_context(self):
        return dict(self.context)

    def set_context(self, port_id, voyage_id, voyage_stop_id):
        voyage_ctx = _validate_voyage_values(port_id, voyage_id, voyage_stop_id)
        self.context = {**self.context, **voyage_ctx}
        return dict(self.context)

    def connect(self):
        if self._connect:
            return self._connect(self.dsn)
        import psycopg
        return psycopg.connect(self.dsn, connect_timeout=5)

    def save(self, event, crop_jpeg, context=None):
        c = dict(context) if context is not None else dict(self.context)
        if any(c.get(k) is None for k in VOYAGE_KEYS):
            raise ValueError('운항 정보가 설정되지 않았습니다: port_id, voyage_id, voyage_stop_id')
        with self.connect() as conn:
            with conn.cursor() as cur:
                # 동일 운항/기항지/업무의 번호판은 기존 판독 기록 한 건을 유지한다.
                # 문자열이 없는 판독은 같은 차량이라고 단정할 수 없어 중복 비교하지 않는다.
                plate = re.sub(r'[\s-]+', '', event['analysis']['plate_number'] or '').upper()
                if plate:
                    key = json.dumps(['rampway.plate_logs', c['voyage_id'], c['voyage_stop_id'],
                                      c['recognition_type'], plate], ensure_ascii=False)
                    # 같은 키를 여러 AI 작업이 동시에 제출해도 조회와 INSERT가 겹치지 않도록 한다.
                    cur.execute('SELECT pg_advisory_xact_lock(hashtextextended(%s, 0))', (key,))
                    cur.execute('''SELECT id FROM public.plate_logs
                        WHERE voyage_id=%s AND voyage_stop_id=%s AND recognition_type=%s
                          AND regexp_replace(upper(COALESCE(NULLIF(corrected_plate_number, ''), plate_number)),
                                             '[[:space:]-]+', '', 'g')=%s
                        ORDER BY id LIMIT 1''',
                                (c['voyage_id'], c['voyage_stop_id'], c['recognition_type'], plate))
                    existing = cur.fetchone()
                    if existing is not None:
                        return {'status': 'DUPLICATE', 'inserted': False, 'existing_log_id': existing[0]}
                # 일치 여부는 예비 검사: 최종 상태·운항 규칙은 백엔드가 다시 검증한다.
                matches = []
                if event['status'] == 'confirmed' and event['analysis']['plate_number']:
                    stop_column = 'alighting_stop_id' if c['recognition_type'] == 'UNLOADING' else 'boarding_stop_id'
                    cur.execute(f'''SELECT rv.id FROM public.reservation_vehicles rv
                        JOIN public.reservations r ON r.id=rv.reservation_id
                        JOIN public.voyage_stops s ON s.id=%s AND s.voyage_id=rv.voyage_id AND s.port_id=%s
                        WHERE rv.voyage_id=%s AND rv.plate_number=%s
                          AND r.status='CONFIRMED' AND rv.status=%s
                          AND r.{stop_column}=s.id
                        LIMIT 2''', (c['voyage_stop_id'],c['port_id'],c['voyage_id'],event['analysis']['plate_number'],
                                     {'ENTRY':'RESERVED','LOADING':'CHECKED_IN','UNLOADING':'LOADED'}[c['recognition_type']]))
                    matches = cur.fetchall()
                reasons = list(event['analysis']['reasons'])
                if event['status'] == 'confirmed' and len(matches) != 1:
                    reasons.append('no_matching_vehicle' if not matches else 'ambiguous_vehicle_match')
                status = 'SUCCESS' if event['status'] == 'confirmed' and len(matches) == 1 else 'MANUAL_REVIEW'
                cur.execute('''INSERT INTO public.plate_logs
                    (recognition_session_id,camera_id,camera_code,recognition_type,port_id,voyage_id,voyage_stop_id,
                     original_plate_number,plate_number,detection_confidence,ocr_confidence,status,recognized_at,
                     retry_count,retry_details,error_types,processing_time_ms,plate_crop,plate_crop_content_type,
                     reservation_vehicle_id,matched_at)
                    VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s::jsonb,%s::jsonb,%s,%s,%s,%s,%s)
                    ON CONFLICT (recognition_session_id) DO NOTHING RETURNING id''',
                    (event['session_id'],c['camera_id'],c['camera_id'],c['recognition_type'],c['port_id'],c['voyage_id'],c['voyage_stop_id'],
                     event.get('original_plate_number'),event['analysis']['plate_number'] or None,event.get('detection_confidence'),
                     event['analysis']['ocr_confidence'],status,event['recognized_at'],event['retry_attempts'],
                     json.dumps(event['retry_details'],ensure_ascii=False) if event.get('retry_details') is not None else None,
                     json.dumps(reasons,ensure_ascii=False),event['duration_ms'],crop_jpeg,'image/jpeg' if crop_jpeg else None,
                     matches[0][0] if status=='SUCCESS' else None,datetime.now(timezone.utc) if status=='SUCCESS' else None))
                inserted = cur.fetchone()
                if inserted is None:
                    return {'status': 'DUPLICATE', 'inserted': False}
        return {'status': status, 'matched_candidate': bool(len(matches)==1), 'reasons': reasons,
                'inserted': bool(inserted)}

    def read_crop(self, session_id):
        with self.connect() as conn:
            with conn.cursor() as cur:
                cur.execute('SELECT plate_crop,plate_crop_content_type FROM public.plate_logs WHERE recognition_session_id=%s AND camera_id=%s',
                            (session_id, self.context['camera_id']))
                row = cur.fetchone()
                return (bytes(row[0]), row[1]) if row and row[0] is not None else None


def derive_led_url(source):
    """라즈베리파이 MJPEG 주소(http://host:port/video)에서 /led 주소를 생성한다."""
    if not isinstance(source, str) or not source.strip():
        return None
    parsed = urlsplit(source.strip())
    if parsed.scheme not in ('http', 'https') or not parsed.hostname:
        return None
    return urlunsplit((parsed.scheme, parsed.netloc, '/led', '', ''))


def trigger_entry_led_async(led_url, timeout=1.5):
    """비동기로 라즈베리파이 /led 엔드포인트를 호출한다. 실패해도 인식 흐름을 막지 않는다."""
    if not led_url:
        return

    def _call():
        try:
            req = Request(led_url, method='POST', data=b'')
            with urlopen(req, timeout=timeout) as resp:
                print(f'[AI] LED 호출 성공: {led_url} ({resp.status})', flush=True)
        except Exception as exc:
            print(f'[AI] LED 호출 실패: {led_url} ({type(exc).__name__}: {exc})', flush=True)

    threading.Thread(target=_call, daemon=True, name='entry-led-trigger').start()


class DatabaseWorker:
    def __init__(self, database, on_complete, max_pending=64):
        self.database, self.on_complete = database, on_complete
        self.items = queue.Queue(max_pending)
        self.thread = threading.Thread(target=self._run, daemon=True, name='plate-db-writer')
        self.thread.start()

    def submit(self, event, crop_jpeg):
        try:
            ctx = self.database.get_context() if hasattr(self.database, 'get_context') else None
            self.items.put_nowait((event, crop_jpeg, ctx))
            return True
        except queue.Full:
            return False

    def _run(self):
        while True:
            item = self.items.get()
            try:
                event, crop, ctx = item
                try:
                    result = self.database.save(event, crop, context=ctx) if ctx is not None else self.database.save(event, crop)
                except Exception as exc:
                    result = {'status':'DB_ERROR', 'reason':type(exc).__name__}
                if result.get('status') == 'SUCCESS' and result.get('inserted'):
                    active_ctx = ctx if ctx is not None else getattr(self.database, 'context', {})
                    if active_ctx.get('recognition_type') == 'ENTRY':
                        trigger_entry_led_async(derive_led_url(active_ctx.get('source')))
                self.on_complete(event['session_id'], result)
            finally:
                self.items.task_done()
