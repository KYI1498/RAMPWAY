"""RAMPWAY 승선 안내용 Edge TTS 시연 서비스."""
import asyncio
import re

from fastapi import APIRouter, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel, Field

router = APIRouter(prefix='/tts')
VOICE = 'ko-KR-SunHiNeural'
RATE_NORMAL = '-1%'  # 한글 안내 문구 속도 (기본 속도)
RATE_PLATE = '-10%'   # 번호판(숫자) 읽기 속도 (더 느리게: '-45%', '-50%')
KOREAN_DIGITS = '영일이삼사오육칠팔구'
PLATE_TAIL_SILENCE_RATIO = 0.5  # 번호판 끝 무음 유지 비율 (0.5 = 기존 텀의 절반)
MP3_FRAME_SIZE = 144  # Edge TTS 24kHz 48kbps CBR mono = 144 bytes / 24ms
# 고정 안내 문구("차량번호 ", ", 지금 승선해 주세요.")를 메모리에 캐싱해 응답 지연 단축
_FIXED_CACHE: dict[tuple[str, str], bytes] = {}


class Announcement(BaseModel):
    plate: str = Field(min_length=2, max_length=16)
    reminder: bool = False
    entry: bool = False


def spoken_vehicle_plate(plate: str) -> str:
    tokens = []
    i = 0
    n = len(plate)
    while i < n:
        ch = plate[i]
        if ch.isdigit():
            tokens.append(KOREAN_DIGITS[int(ch)])
            i += 1
        elif '가' <= ch <= '힣':
            j = i
            while j < n and '가' <= plate[j] <= '힣':
                j += 1
            tokens.append(plate[i:j])
            i = j
        else:
            tokens.append(ch)
            i += 1
    return ', '.join(tokens)


async def _fetch_segment(text: str, rate: str, cache: bool = False, tail_keep_ratio: float = 1.0) -> bytes:
    key = (text, rate, tail_keep_ratio)
    if cache and key in _FIXED_CACHE:
        return _FIXED_CACHE[key]
    import edge_tts

    audio = bytearray()
    last_word_end_ms = 0.0
    async for chunk in edge_tts.Communicate(text, VOICE, rate=rate, boundary='WordBoundary').stream():
        if chunk['type'] == 'audio':
            audio.extend(chunk['data'])
        elif chunk['type'] == 'WordBoundary':
            end_ms = (chunk['offset'] + chunk['duration']) / 1e4
            if end_ms > last_word_end_ms:
                last_word_end_ms = end_ms
    data = bytes(audio)
    if tail_keep_ratio < 1.0 and last_word_end_ms > 0:
        data = _trim_tail_by_word_boundary(data, last_word_end_ms, tail_keep_ratio)
    if cache and data:
        _FIXED_CACHE[key] = data
    return data


def _trim_tail_by_word_boundary(mp3: bytes, last_word_end_ms: float, keep_ratio: float) -> bytes:
    """WordBoundary 기준 마지막 단어 종료 이후 무음 구간을 keep_ratio 비율만 남기고 MP3 프레임 단위로 자른다."""
    total_frames = len(mp3) // MP3_FRAME_SIZE
    if total_frames <= 4 or len(mp3) % MP3_FRAME_SIZE != 0:
        return mp3
    total_ms = total_frames * 24.0
    tail_ms = total_ms - last_word_end_ms
    if tail_ms <= 50.0:
        return mp3
    target_ms = last_word_end_ms + (tail_ms * keep_ratio)
    target_frames = max(1, min(total_frames, round(target_ms / 24.0)))
    return mp3[: target_frames * MP3_FRAME_SIZE]


async def synthesize_segments(segments: list[tuple[str, str, bool, float]]) -> bytes:
    tasks = [_fetch_segment(text, rate, cache, ratio) for text, rate, cache, ratio in segments if text]
    parts = await asyncio.gather(*tasks)
    audio = b''.join(parts)
    if not audio:
        raise RuntimeError('empty audio')
    return audio


@router.post('/announce')
async def announce(body: Announcement):
    plate = re.sub(r'[\s-]', '', body.plate)
    if not re.fullmatch(r'[0-9가-힣A-Za-z]+', plate):
        raise HTTPException(400, '차량 번호 형식을 확인해 주세요.')
    prefix = '차량번호 '
    suffix = ''
    if body.reminder:
        suffix += '다시 안내드립니다. '
    suffix += '지금 승선해 주세요.'
    segments = [
        (prefix, RATE_NORMAL, True, 1.0),
        (spoken_vehicle_plate(plate), RATE_PLATE, False, PLATE_TAIL_SILENCE_RATIO),
        (suffix, RATE_NORMAL, True, 1.0),
    ]
    try:
        audio = await synthesize_segments(segments)
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(audio, media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})

class BoardingNotice(BaseModel):
    vessel_name: str = Field(min_length=1, max_length=100)


@router.post('/boarding-notice')
async def boarding_notice(body: BoardingNotice):
    name = ' '.join(body.vessel_name.split())
    if not name:
        raise HTTPException(400, '선박명을 확인해 주세요.')
    message = (f'{name} 승선 30분 전입니다. 탑승객 여러분께서는 준비를 하여 주시고 '
               '카페리를 하시는 분들은 승선 순서를 확인해 주세요.')
    try:
        audio = await _fetch_segment(message, '-15%')
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(audio, media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})


class PlacementNotice(BaseModel):
    vessel_name: str = Field(min_length=1, max_length=100)
    departure_within_thirty_minutes: bool = False


@router.post('/placement-notice')
async def placement_notice(body: PlacementNotice):
    # 출항까지 30분 이내인 경우에만 시간 안내를 포함한다.
    name = ' '.join(body.vessel_name.split())
    if not name:
        raise HTTPException(400, '선박명을 확인해 주세요.')
    message = f'{name} 승선 30분 전입니다. 탑승객 여러분께서는 준비를 하여 주시고 카페리를 하시는 분들은 승선 준비를 해 주세요.'
    try:
        audio = await _fetch_segment(message, '-15%')
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(audio, media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})


class OperationNotice(BaseModel):
    vessel_name: str = Field(min_length=1, max_length=100)
    type: str
    destinations: list[str] = Field(default_factory=list, max_length=30)


@router.post('/operation-notice')
async def operation_notice(body: OperationNotice):
    # 안내 종류를 제한해 임의 문구가 방송되지 않도록 한다.
    name = ' '.join(body.vessel_name.split())
    messages = {
        'APPROVED': f'{name} 카페리를 하시는 분들은 승선 순서를 확인해 주세요.',
        'RAMP_OPEN': f'{name} 승객 탑승이 시작되었습니다. {", ".join(body.destinations)}을 가시는 승객 여러분은 탑승을 시작하여 주세요.' if body.destinations else f'{name} 승객 탑승이 시작되었습니다. 승객 여러분은 탑승을 시작하여 주세요.',
        'START': f'{name} 차량 운전자께서는 승선 순서 안내에 맞춰 준비해 주세요.',
    }
    if not name or body.type not in messages:
        raise HTTPException(400, '안내 정보를 확인해 주세요.')
    try:
        audio = await _fetch_segment(messages[body.type], '-15%')
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(audio, media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})
