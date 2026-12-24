@echo off
setlocal
set APP_HOME=%~dp0
cd /d "%APP_HOME%"
java %JAVA_OPTS% "-Dorg.gradle.appname=gradlew" -classpath "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
endlocal
