@echo off
chcp 65001 >nul
setlocal

if not defined BASH set "BASH=bash"
where "%BASH%" >nul 2>nul
if not errorlevel 1 goto run_bash
if exist "%ProgramFiles%\Git\bin\bash.exe" (
  set "BASH=%ProgramFiles%\Git\bin\bash.exe"
  goto run_bash
)
if exist "%LocalAppData%\Programs\Git\bin\bash.exe" (
  set "BASH=%LocalAppData%\Programs\Git\bin\bash.exe"
  goto run_bash
)

echo 未找到 bash。请安装 Git Bash，或设置 BASH 变量指向 bash.exe。
exit /b 1

:run_bash
"%BASH%" "%~dp0w1-demo.sh"
exit /b %errorlevel%
