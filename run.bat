@echo off
rem ============================================================
rem DSH 周计划助手 - Windows 一键启动（交互式确认模式）
rem
rem 可移植：以脚本所在目录为项目根目录，不依赖任何硬编码路径。
rem 需要 JDK 17+ 与 Maven 3.6+（见 README「环境要求」）。
rem ============================================================
chcp 65001 >nul
cd /d "%~dp0"

rem 首次运行先打包 fat jar（含 Jackson 依赖），之后直接复用。
if not exist target\dsh-planner.jar (
    echo [dsh-week-plan] 首次运行：正在构建 target\dsh-planner.jar ...
    call mvn -q package -DskipTests
    if errorlevel 1 goto :build_failed
)

java -Dfile.encoding=UTF-8 -jar target\dsh-planner.jar
goto :eof

:build_failed
echo.
echo 构建失败：请确认已安装 JDK 17+ 与 Maven 3.6+，且网络可访问 Maven Central。
echo 或者按 README「快速开始」手动执行：mvn package -DskipTests
pause
exit /b 1
