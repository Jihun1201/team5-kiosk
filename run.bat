@echo off
call "%~dp0kiosk.bat" %1
if errorlevel 1 pause
