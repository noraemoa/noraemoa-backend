@echo off
REM ==========================================================================
REM  noraemoa perf: run the R1 procedure 3 times in a row (conditions: docs/perf/results.md)
REM    shift-dates.sql -> restart db/app/redis -> wait for app -> k6 -> OOM check
REM  Usage (from backend\songrec, cmd):
REM    set K6_PASSWORD=...            (never written in this file)
REM    perf\run-3x.bat popular popular-cache 2026-12-03
REM      arg1 API   : yesterday | popular
REM      arg2 LABEL : file name part, e.g. popular-cache
REM      arg3 DATE  : file name prefix (measurement date)
REM  Output (docs\perf\raw\): DATE-k6-LABEL-runN.json / .txt / -stats.txt
REM  Messages are in English because cmd reads .bat files in the ANSI code page.
REM ==========================================================================
setlocal enabledelayedexpansion

set API=%~1
set LABEL=%~2
set DAY=%~3
if "%API%"=="" goto usage
if "%LABEL%"=="" goto usage
if "%DAY%"=="" goto usage
if "%K6_PASSWORD%"=="" (
  echo [error] K6_PASSWORD is not set. Run: set K6_PASSWORD=...
  exit /b 1
)

set OUTDIR=..\..\docs\perf\raw
if not exist "%OUTDIR%" (
  echo [error] %OUTDIR% not found. Run this from backend\songrec
  exit /b 1
)

REM other project's DB must be stopped while measuring (PLAN ch.5)
docker stop maple-backend-postgres-1 >nul 2>&1

for /L %%i in (1,1,3) do (
  set BASE=%OUTDIR%\%DAY%-k6-%LABEL%-run%%i
  echo.
  echo ===== run %%i / 3  [%API%]  start !date! !time! =====

  echo [1/5] shift-dates.sql
  docker compose exec -T db sh -c "exec mysql -uroot -p$MYSQL_ROOT_PASSWORD songrec" < perf\dummy\shift-dates.sql > "!BASE!.txt" 2>&1

  echo [2/5] restart db app redis
  docker compose restart db app redis >> "!BASE!.txt" 2>&1

  echo [3/5] waiting for app on :8080 ^(max 5 min^)
  set READY=
  for /L %%w in (1,1,60) do (
    if not defined READY (
      for /f %%c in ('curl -s -o NUL -w "%%{http_code}" http://localhost:8080/playlists/popular') do (
        if not "%%c"=="000" set READY=1
      )
      if not defined READY ping -n 6 127.0.0.1 >nul
    )
  )
  if not defined READY (
    echo [error] app did not start within 5 minutes. stop.
    exit /b 1
  )
  echo     app is up at !time!

  echo [4/5] k6 ^(about 14 min^). docker stats snapshot at ~11 min ^(vu200^)
  start "" /b cmd /c "ping -n 661 127.0.0.1 >nul & docker stats --no-stream > !BASE!-stats.txt 2>&1"
  k6 run --no-color -e API=%API% -e OUT=!BASE!.json perf\k6\read-apis.js >> "!BASE!.txt" 2>&1

  echo [5/5] OOM check
  docker inspect noraemoa-app-1 --format "OOMKilled={{.State.OOMKilled}} Restarts={{.RestartCount}} StartedAt={{.State.StartedAt}}" >> "!BASE!.txt" 2>&1
  echo ===== run %%i done !time! =====
)

echo.
echo All 3 runs finished. Results: %OUTDIR%\%DAY%-k6-%LABEL%-run*.txt / .json
exit /b 0

:usage
echo Usage: perf\run-3x.bat API LABEL DATE
echo   e.g. perf\run-3x.bat popular popular-cache 2026-12-03
exit /b 1
