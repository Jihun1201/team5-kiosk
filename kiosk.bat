@echo off
setlocal
cd /d "%~dp0"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" (
  set "PATH=%JAVA_HOME%\bin;%PATH%"
) else (
  set "JAVA_HOME="
)
if not defined JAVA_HOME for /d %%J in ("%ProgramFiles%\Java\jdk-*") do if exist "%%J\bin\javac.exe" set "PATH=%%J\bin;%PATH%"
if not exist out mkdir out
javac -encoding UTF-8 --release 17 -cp "lib/*" -d out src\kiosk\*.java
if errorlevel 1 goto failure
if /i "%~1"=="test" goto tests
if /i "%~1"=="docs" goto docs
java -cp "out;lib/*" kiosk.Server %1
if errorlevel 1 goto failure
exit /b 0
:tests
javac -encoding UTF-8 --release 17 -cp "out;lib/*" -d out test\kiosk\*.java
if errorlevel 1 goto failure
java -jar lib\junit-platform-console-standalone-1.11.4.jar execute --class-path "out;lib/h2-2.3.232.jar" --scan-class-path --fail-if-no-tests --disable-ansi-colors --details=tree --details-theme=ascii
exit /b %errorlevel%
:docs
javadoc -quiet -encoding UTF-8 -docencoding UTF-8 -charset UTF-8 -Xdoclint:all,-missing -private -d docs -sourcepath src kiosk
exit /b %errorlevel%
:failure
echo Check JDK 17+ and the port number. See README.md.
exit /b 1
