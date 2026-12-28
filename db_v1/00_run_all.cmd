@echo off
setlocal EnableExtensions DisableDelayedExpansion
chcp 65001 >nul
set "PGCLIENTENCODING=UTF8"
set "BIN=C:\Program Files\PostgreSQL\18\bin"
set "HERE=%~dp0"
for %%I in ("%HERE%..") do set "BACKUP_DIR=%%~fI"

if /I "%~1"=="--help" goto :help
for %%F in (psql.exe pg_dump.exe pg_restore.exe dropdb.exe createdb.exe) do (
  if not exist "%BIN%\%%F" (
    echo Missing PostgreSQL executable: %BIN%\%%F
    goto :fail
  )
)
for %%F in (01_schema.sql 02_daily_data.sql 03_verify.sql 04_linked_demo.sql 05_verify_linked_demo.sql) do (
  if not exist "%HERE%%%F" (
    echo Missing SQL file: %HERE%%%F
    goto :fail
  )
)

echo This resets the entire rampway database on localhost:5432.
echo Stop the RampWay backend before continuing.
choice /C YN /N /M "Back up if present, reset, and seed rampway? [Y/N] "
if errorlevel 2 goto :cancel

:pick_state
set "STATE=%TEMP%\rampway_check_%RANDOM%_%RANDOM%.tmp"
if exist "%STATE%" goto :pick_state
"%BIN%\psql.exe" -X -h localhost -p 5432 -U postgres -d template1 -v ON_ERROR_STOP=1 -qAt -c "SELECT CASE WHEN EXISTS (SELECT 1 FROM pg_database WHERE datname='rampway') THEN 1 ELSE 0 END;" > "%STATE%"
if errorlevel 1 goto :fail
set "DB_EXISTS="
set /p "DB_EXISTS="<"%STATE%"
del /q "%STATE%" >nul 2>&1
set "STATE="
if not "%DB_EXISTS%"=="0" if not "%DB_EXISTS%"=="1" goto :fail
if "%DB_EXISTS%"=="0" goto :create

:pick_backup
set "BACKUP=%BACKUP_DIR%\rampway_before_reset_%RANDOM%_%RANDOM%.dump"
if exist "%BACKUP%" goto :pick_backup
echo [1/7] Backing up existing database to %BACKUP%
"%BIN%\pg_dump.exe" -h localhost -p 5432 -U postgres -W -d rampway -Fc -f "%BACKUP%"
if errorlevel 1 goto :fail
"%BIN%\pg_restore.exe" -l "%BACKUP%" >nul
if errorlevel 1 goto :fail
echo Backup archive listing verified.
"%BIN%\dropdb.exe" -h localhost -p 5432 -U postgres --maintenance-db=template1 --force rampway
if errorlevel 1 goto :fail

:create
echo [2/7] Creating rampway database
"%BIN%\createdb.exe" -h localhost -p 5432 -U postgres --maintenance-db=template1 -T template0 -E UTF8 rampway
if errorlevel 1 goto :fail
echo [3/7] Creating schema
call :run_sql 01_schema.sql
if errorlevel 1 goto :fail
echo [4/7] Loading daily data
call :run_sql 02_daily_data.sql
if errorlevel 1 goto :fail
echo [5/7] Verifying daily timetable
call :run_sql 03_verify.sql
if errorlevel 1 goto :fail
echo [6/7] Loading linked synthetic demo
call :run_sql 04_linked_demo.sql
if errorlevel 1 goto :fail
echo [7/7] Verifying linked synthetic demo
call :run_sql 05_verify_linked_demo.sql
if errorlevel 1 goto :fail
echo Done. Check days_with_missing_slots and unassigned_standard_stops are 0.
pause
exit /b 0

:run_sql
"%BIN%\psql.exe" -X -h localhost -p 5432 -U postgres -d rampway -v ON_ERROR_STOP=1 -f "%HERE%%~1"
exit /b %errorlevel%

:cancel
echo Cancelled. No database changes were made.
pause
exit /b 0

:fail
if defined STATE if exist "%STATE%" del /q "%STATE%" >nul 2>&1
echo ERROR: Stopped. Check the message above before trying again.
if defined BACKUP echo Backup path: %BACKUP%
pause
exit /b 1

:help
echo Run 00_run_all.cmd to back up and reset rampway, then load and verify the SQL files.
echo To add only the linked demo to an existing database, run 04_add_missing_demo.cmd.
echo Stop the backend first. PostgreSQL 18 must be installed in %BIN%.
exit /b 0
