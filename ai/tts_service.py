"""RAMPWAY 승선 안내용 Edge TTS 시연 서비스."""
import re

from fastapi import APIRouter, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel, Field

router = APIRouter(prefix='/tts')
VOICE = 'ko-KR-SunHiNeural'


class Announcement(BaseModel):
    plate: str = Field(min_length=2, max_length=16)
    reminder: bool = False


@router.post('/announce')
async def announce(body: Announcement):
    plate = re.sub(r'[\s-]', '', body.plate)
    if not re.fullmatch(r'[0-9가-힣A-Za-z]+', plate):
        raise HTTPException(400, '차량 번호 형식을 확인해 주세요.')
    text = f'차량번호 {plate}님, ' + ('다시 승선해 주세요.' if body.reminder else '승선해 주세요.')
    try:
        import edge_tts
        audio = bytearray()
        async for chunk in edge_tts.Communicate(text, VOICE).stream():
            if chunk['type'] == 'audio':
                audio.extend(chunk['data'])
        if not audio:
            raise RuntimeError('empty audio')
    except Exception as exc:
        raise HTTPException(503, 'Edge TTS 음성 생성에 실패했습니다.') from exc
    return Response(bytes(audio), media_type='audio/mpeg', headers={'Cache-Control': 'no-store'})
