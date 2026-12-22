@echo off
cd /d "%~dp0"
set PYTHONDONTWRITEBYTECODE=1
if not exist ".venv\Scripts\python.exe" (
  echo AI virtual environment not found. See README.md.
  pause
  exit /b 1
)
if not exist "camera_config.json" (
  echo camera_config.json not found. Set the camera and voyage first.
  pause
  exit /b 1
)
".venv\Scripts\python.exe" -B app.py --camera-config camera_config.json %*
pause
