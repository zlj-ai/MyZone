@echo off
chcp 65001 >nul
rem MyZone 一键备份:MySQL 元数据 + MinIO 全部桶(文件密文/缩略图)
rem 用法:backup.bat [备份目录],默认脚本同级 backup 文件夹
setlocal
cd /d %~dp0

docker inspect myzone-mysql >nul 2>&1 || (echo [备份] 容器未在运行,请先 docker compose up -d & pause & exit /b 1)

rem 从 .env 读取 MinIO 凭据
if not exist "%~dp0..\.env" (echo [备份] 未找到 .env & pause & exit /b 1)
for /f "usebackq tokens=1,* delims==" %%a in ("%~dp0..\.env") do (
  if "%%a"=="MINIO_ACCESS_KEY" set "MINIO_USER=%%b"
  if "%%a"=="MINIO_SECRET_KEY" set "MINIO_KEY=%%b"
)

for /f %%i in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd_HHmmss"') do set "TS=%%i"
set "DEST=%~dp0..\backup\backup-%TS%"
mkdir "%DEST%" 2>nul

echo [备份/2] 1. 导出 MySQL 元数据...
docker exec myzone-mysql sh -c "mysqldump -uroot -p\"$MYSQL_ROOT_PASSWORD\" --single-transaction myzone" > "%DEST%\myzone-meta.sql" || (echo [备份] MySQL 导出失败 & pause & exit /b 1)

echo [备份/2] 2. 同步 MinIO 对象存储(密文)...
docker run --rm --network myzone_default -v "%DEST%:/backup" --entrypoint /bin/sh minio/mc -c "mc alias set local http://minio:9000 %MINIO_USER% %MINIO_KEY% >/dev/null && mc mirror --quiet local/myzone-files /backup/minio-files && mc mirror --quiet local/myzone-thumbs /backup/minio-thumbs" || (echo [备份] MinIO 同步失败 & pause & exit /b 1)

echo.
echo [备份完成] %DEST%
echo 包含: myzone-meta.sql + minio-files(密文) + minio-thumbs
echo 请将此目录复制到异地保管;恢复方法见 README「备份与恢复」。
pause
