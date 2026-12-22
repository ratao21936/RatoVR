@echo off
rem RatoVR - abre o painel em Python (funciona com o SteamVR fechado; mudancas em tempo real)
where py >nul 2>nul && (py -3 "%~dp0ratovr_painel.py") || (python "%~dp0ratovr_painel.py")
if errorlevel 1 pause
