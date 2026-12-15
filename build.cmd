@echo off
setlocal
cd /d "%~dp0"
if exist D:\develop\java17\bin\java.exe set JAVA_HOME=D:\develop\java17
set TEMP=%CD%\tmp
set TMP=%TEMP%
if not exist tmp mkdir tmp
set GRADLE_USER_HOME=%CD%\.tools\cache
set ANDROID_HOME=%CD%\.tools\sdk
set ANDROID_USER_HOME=%CD%\.tools\android
set JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=%TEMP%" "-Duser.home=%CD%\.tools" -XX:-UsePerfData
python -B bootstrap.py || exit /b 1
if "%~1"=="" (
 call .tools\gradle-8.10.2\bin\gradle.bat testDebugUnitTest assembleDebug
) else (
 call .tools\gradle-8.10.2\bin\gradle.bat %*
)
exit /b %errorlevel%
