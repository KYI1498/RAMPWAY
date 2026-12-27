"""RAMPWAY 승선 안내용 Edge TTS 시연 서비스."""
import re

from fastapi import APIRouter, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel, Field

router = APIRouter(prefix='/tts')
VOICE = 'ko-KR-SunHiNeural'
RATE = '-15%'  # 예: '-10%' (약간 느리게), '-15%' (적당히 또박또박), '-20%' (많이 느리게)
KOREAN_DIGITS = '영일이삼사오육칠팔구'


class Announcement(BaseModel):
    plate: str = Field(min_length=2, max_length=16)
    reminder: bool = False
    entry: bool = False


def spoken_vehicle_plate(plate: str) -> str:
    spoken = re.sub(
        r'\d+',
        lambda match: ' ' + ' '.join(KOREAN_DIGITS[int(digit)] for digit in match.group()) + ' ',
        plate,
    )
    return ' '.join(spoken.split())


@router.post('/announce')
async def announce(body: Announcement):
    plate = re.sub(r'[\s-]', '', body.plate)
    if not re.fullmatch(r'[0-9가-힣A-Za-z]+', plate):
        raise HTTPException(400, '차량 번호 형식을 확인해 주세요.')
    text = f'차량번호 {spoken_vehicle_plate(plate)}님, '
    if body.reminder:
        text += '다시 안내드립니다. '
    text += '지금 승선해 주세요.'
    try:
        import edge_tts
        audio = bytearray()
        async for chunk in edge_tts.Communicate(text, VOICE, rate=RATE).stream():
            if chunk['type'] == 'audio':
                audio.extend(chunk['data'])
        if not audio:
            raise RuntimeError('empty audio')
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(bytes(audio), media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})
