@echo off
cd /d "%~dp0"
if not exist "web\assets\icons.js" node prepare.mjs
node serve.mjs
pause
