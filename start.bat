@echo off
chcp 65001 >nul
cd /d %~dp0

if not exist .env (
  echo [MyZone] 未找到 .env,正在从模板创建...
  copy .env.example .env >nul
  echo [MyZone] 已生成 .env,请先编辑其中的密码与密钥再重新运行本脚本!
  notepad .env
  pause
  exit /b
)

echo [MyZone] 正在构建并启动全部服务,首次构建需要几分钟...
docker compose up -d --build
echo.
echo [MyZone] 启动完成!浏览器访问: http://localhost:%MYZONE_PORT%
echo [MyZone] 默认管理员: admin / admin123(请立即修改密码)
pause
