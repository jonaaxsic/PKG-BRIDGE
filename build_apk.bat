@echo off
cd /d "%~dp0"
if exist gradlew.bat (call gradlew.bat assembleRelease) else (call gradle assembleRelease)
if errorlevel 1 exit /b 1
copy /Y app\build\outputs\apk\release\app-release.apk PKG-BRIDGE-V1.0.1.apk
echo Listo: PKG-BRIDGE-V1.0.1.apk
