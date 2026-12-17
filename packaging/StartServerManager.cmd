@echo off
setlocal
set "ROOT=%~dp0.."
set "BUILD=%ROOT%\target\server-manager"
if not exist "%BUILD%\classes\chat\admin\ServerManager.class" goto missing
if not exist "%BUILD%\dependency\javafx-controls-*-win.jar" goto missing
where javaw.exe >nul 2>nul
if errorlevel 1 goto nojava
start "" /D "%ROOT%" javaw.exe --enable-native-access=ALL-UNNAMED -cp "%BUILD%\classes;%BUILD%\dependency\*" chat.admin.ServerManager
exit /b %errorlevel%

:missing
echo Build the server manager first. See "Windows server manager" in README.md.
pause
exit /b 1

:nojava
echo Java 21 is required. Add its bin directory to PATH.
pause
exit /b 1
