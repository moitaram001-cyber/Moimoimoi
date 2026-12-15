@echo off
if not defined JAVA_HOME (
  echo Please install JDK 21 and set JAVA_HOME.
  pause
  exit /b 1
)
call gradlew.bat clean build
if errorlevel 1 (
  echo BUILD FAILED
  pause
  exit /b 1
)
echo Built JAR is in build\libs\Shinnono-1.21.11.jar
pause
