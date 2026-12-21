@echo off
cd /d "%~dp0"
set PYTHONDONTWRITEBYTECODE=1
if exist "pydev\Scripts\python.exe" (
  "pydev\Scripts\python.exe" -B app.py %*
) else (
  echo [안내] ai 폴더의 .venv가 없습니다. README.md 설치 방법을 확인하세요.
)
pause
