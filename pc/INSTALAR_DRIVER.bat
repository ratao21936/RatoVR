@echo off
REM Rode como administrador, com o SteamVR fechado. Coloque a pasta "ratovr" (artefato RatoVR-driver) ao lado deste arquivo.
set "SVR=%~1"
if "%SVR%"=="" set "SVR=C:\Program Files (x86)\Steam\steamapps\common\SteamVR"
if not exist "%~dp0ratovr\bin\win64\driver_ratovr.dll" (echo Falta a pasta ratovr compilada & pause & exit /b 1)
if not exist "%SVR%\drivers" (echo SteamVR nao encontrado & pause & exit /b 1)
if exist "%SVR%\drivers\stormvr" rmdir /S /Q "%SVR%\drivers\stormvr"
xcopy /E /I /Y "%~dp0ratovr" "%SVR%\drivers\ratovr"
netsh advfirewall firewall add rule name="RatoVR UDP" dir=in action=allow protocol=UDP localport=5555-5557
pause
