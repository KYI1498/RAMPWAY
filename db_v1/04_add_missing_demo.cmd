@echo off
setlocal EnableExtensions DisableDelayedExpansion
chcp 65001 >nul
set "PGCLIENTENCODING=UTF8"
set "PSQL=C:\Program Files\PostgreSQL\18\bin\psql.exe"
set "HERE=%~dp0"

if not exist "%PSQL%" goto :fail
if not exist "%HERE%04_linked_demo.sql" goto :fail
if not exist "%HERE%05_verify_linked_demo.sql" goto :fail

echo Adding the linked RWX123 demo to the existing rampway database.
echo This does not reset the database. Existing partial demo data stops the import.
"%PSQL%" -X -h localhost -p 5432 -U postgres -d rampway -v ON_ERROR_STOP=1 -f "%HERE%04_linked_demo.sql"
if errorlevel 1 goto :fail
"%PSQL%" -X -h localhost -p 5432 -U postgres -d rampway -v ON_ERROR_STOP=1 -f "%HERE%05_verify_linked_demo.sql"
if errorlevel 1 goto :fail
echo Done. Check that bad_placements and bad_stops are 0.
pause
exit /b 0

:fail
echo ERROR: Check PostgreSQL 18, the SQL files, and the message above.
pause
exit /b 1
