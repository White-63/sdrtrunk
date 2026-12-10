@echo off
setlocal

set "APP_DIR=%~dp0"
set "SHORTCUT=%USERPROFILE%\Desktop\sdrtrunk - Tyler White.lnk"

powershell.exe -NoProfile -ExecutionPolicy Bypass -Command ^
"$ws = New-Object -ComObject WScript.Shell; $shortcut = $ws.CreateShortcut('%SHORTCUT%'); $shortcut.TargetPath = '%APP_DIR%bin\sdr-trunk.bat'; $shortcut.WorkingDirectory = '%APP_DIR%'; $shortcut.Description = 'sdrtrunk - Tyler White Custom Build'; $shortcut.Save()"

if errorlevel 1 (
    echo Unable to create the desktop shortcut.
    pause
    exit /b 1
)

echo Desktop shortcut created:
echo %SHORTCUT%
echo.
pause
