@echo off
cd /d "%~dp0"
set PYTHONDONTWRITEBYTECODE=1
:: Prefer the local .venv, with legacy venv fallback.
set "PYTHON_EXE=.venv\Scripts\python.exe"
if not exist "%PYTHON_EXE%" set "PYTHON_EXE=venv\Scripts\python.exe"
if not exist "%PYTHON_EXE%" (
  echo AI virtual environment not found. See README.md.
  pause
  exit /b 1
)
if not exist "camera_config.json" (
  echo camera_config.json not found. Set the camera and voyage first.
  pause
  exit /b 1
)
"%PYTHON_EXE%" -B app.py --camera-config camera_config.json %*
pause
