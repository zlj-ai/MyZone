# MyZone 私人云盘

一个自托管的私人加密云盘:安全的存储视频、图片、文件等资料,并在浏览器中查看和管理。
适合部署在家里的电脑 / 服务器 / NAS 上,给家人朋友一起使用。

## 功能特性

- **多用户体系**:邀请码注册、登录鉴权(JWT)、独立空间、存储配额、自助修改密码、管理员后台
- **文件管理**:文件夹树形浏览(网格/列表双视图)、上传(8MiB 分片、断点续传、暂停/继续)、下载、重命名、移动、批量打包 zip 下载、按名称搜索、按类型浏览(图片/视频/音频/文档)
- **在线预览**:图片画廊、视频播放(支持拖动进度条)、音频、PDF、文本;文本类文件(txt/md/json/代码等,≤2MB)支持在线编辑保存
- **回收站**:删除先进回收站,可还原或彻底删除
- **分享链接**:可设提取码与有效期,对方无需账号即可查看/下载,可随时取消
- **加密存储**:文件先经 AES-256-GCM 加密再写入对象存储,磁盘/MinIO 中没有任何明文

## 加密设计

- **两层密钥体系**:根密钥(KEK)→ 包裹每个用户独立的数据密钥(DEK)→ 文件用 DEK 加密。
  用户密码不参与加密链路;删除用户即销毁其密钥,该用户文件永久不可读。
- **分块认证加密**:明文按 1MiB 分块,AES-256-GCM 独立加密,块序号与文件头参与认证(AAD),
  篡改任何一个比特都会导致解密失败;密文体积仅增加约 0.0015%。
- 分块设计支持:**边加密边上传**(服务端不落明文临时文件)与 **视频 Range 随机解密**(拖动秒切)。

## 一键部署(Docker)

前置要求:安装 Docker Desktop(或任意 Docker 引擎)。

### 步骤

1. 双击运行 `start.bat`(或手动执行下面第 2~3 步);
2. 生成配置(二选一):
   - **自动**:Git Bash 中运行 `bash scripts/gen-env.sh`,一键生成全部随机密钥;
   - **手动**:复制 `.env.example` 为 `.env`,按文件内注释逐项替换 `change-me` 值;
3. 构建并启动:

```bash
docker compose up -d --build
```

4. 浏览器访问 `http://localhost`(端口由 `.env` 的 `MYZONE_PORT` 控制,默认 80)。
5. 默认管理员:`admin / admin123`,**请立即修改密码**;在「管理后台 → 邀请码」生成邀请码发给家人朋友注册。

> 首次构建需要下载依赖,大约 5~10 分钟,之后利用 Docker 缓存很快。

### 服务组成

| 服务 | 说明 | 端口 |
|---|---|---|
| frontend(nginx) | 托管前端页面,反向代理 API | 对外暴露 `MYZONE_PORT` |
| backend(Spring Boot) | 全部业务逻辑 | 仅内部网络 |
| mysql | 元数据(用户/文件索引/分享) | 仅内部网络 |
| minio | 文件密文对象存储 | 仅内部网络 |

数据持久化在三个 Docker 卷:`mysql-data`、`minio-data`、`app-data`(存放根密钥文件)。

### 配置模板与环境变量说明

所有配置集中在 `.env`(由模板 `.env.example` 生成,**永不提交仓库**)。变量一览:

| 变量 | 用途 | 要求 |
|---|---|---|
| `MYSQL_ROOT_PASSWORD` | MySQL root 密码 | ≥16 位随机字符串 |
| `MYSQL_PASSWORD` | MySQL 业务账号 `myzone` 密码 | ≥16 位随机字符串 |
| `MINIO_ACCESS_KEY` | MinIO 访问账号 | 随机,勿用默认 minioadmin |
| `MINIO_SECRET_KEY` | MinIO 访问密钥 | ≥24 位随机字符串 |
| `MYZONE_JWT_SECRET` | 登录令牌签名密钥 | **≥32 字符**随机字符串 |
| `MYZONE_MASTER_KEY` | 根加密密钥(KEK) | **32 字节的 base64**;留空则首次启动自动生成 |
| `MYZONE_PORT` | Web 对外端口 | 默认 80 |
| `MYZONE_FFMPEG_PATH` | ffmpeg 路径(可选) | 未安装则视频缩略图自动降级 |
| `MYZONE_TZ` | 时区(页面显示的时间、定时任务触发时刻) | 默认 `Asia/Shanghai` |
| `MYZONE_TRASH_RETENTION_DAYS` | 回收站保留天数,过期自动清理 | 默认 30,`0` 关闭 |
| `MYZONE_UPLOAD_STALE_HOURS` | 未完成上传任务的无进展清理时限(小时) | 默认 24,`0` 关闭 |

密钥生成命令(或直接用 `scripts/gen-env.sh` 一键完成):

```bash
openssl rand -base64 18   # MySQL / MinIO 密码
openssl rand -hex 32      # JWT 签名密钥
openssl rand -base64 32   # 根加密密钥(MYZONE_MASTER_KEY)
```

### 从 v1.6 及更早版本升级:时间戳迁移(重要)

v1.7 之前容器时区为 UTC,数据库里写入的时间比本地时间慢 `MYZONE_TZ` 与 UTC 的时差(东八区为 8 小时)。
升级后新记录按本地时间写入,旧记录仍是 UTC 时间。首次升级到 v1.7 后执行一次迁移脚本,把旧记录统一到本地时间:

```bash
bash scripts/migrate-utc-timestamps.sh           # 预览各表受影响的记录数
bash scripts/migrate-utc-timestamps.sh --apply   # 执行;原值自动备份到 data/timestamp-backup/
```

`--boundary` 为升级到 v1.7 的时刻(本地时间),`--hours` 为时差;脚本按行判断:创建于切换时刻之前的记录整体前移。
**每个环境只能执行一次**,重复执行会把旧记录再前移一次。全新部署无需执行。

### ⚠️ 备份与安全须知(重要)

- **一键备份**:双击运行 `scripts/backup.bat`,自动导出 MySQL 元数据 + MinIO 全部密文到 `backup/` 目录(建议定期执行并复制到异地);
- 需要备份的只有两样:**`.env` 文件** 和 **三个 Docker 数据卷**;
- 根密钥决定一切:若未在 `.env` 配置 `MYZONE_MASTER_KEY`,系统会在首次启动自动生成并保存到 `app-data` 卷。
  **请务必把它导出并妥善保管**(`docker exec myzone-backend cat /data/keys/master.key`),
  丢失根密钥 = 所有文件永久无法解密;
- 若要公网访问,建议在前面加一层 HTTPS 反向代理(如 Nginx/Caddy),避免明文 HTTP 传输登录凭据;
- **恢复流程**:1) 全新 `docker compose up -d` → 2) 恢复 `.env`(含根密钥)并重启 →
  3) `docker exec -i myzone-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" myzone' < myzone-meta.sql` →
  4) `mc mirror` 反向把备份的 minio-files 回灌到桶(或直接把备份目录挂为 minio-data 卷)。

## 常用运维命令

```bash
docker compose ps                 # 查看服务状态
docker compose logs -f backend    # 看后端日志
docker compose restart backend    # 重启后端
docker compose down               # 停止(数据卷保留)
docker compose up -d --build      # 修改代码后重新构建启动
```

## 本地开发

```bash
# 1. 启动基础设施(只含 MySQL + MinIO)
cp .env.example .env
docker compose -f docker-compose.dev.yml up -d

# 2. 启动后端(需本机 JDK 17 + Maven)
cd backend
MYSQL_HOST=localhost MYSQL_USER=myzone MYSQL_PASSWORD=<你的密码> mvn spring-boot:run

# 3. 启动前端(需本机 Node 18+)
cd frontend
npm install
npm run dev    # http://localhost:5173,已配置代理到 8080
```

单元测试:`cd backend && mvn test`(覆盖加密核心:密钥分层、整文件往返、Range 随机读、篡改检测)。

## 可选:视频缩略图(ffmpeg)

backend Docker 镜像已内置 ffmpeg,Docker 部署开箱即用生成视频缩略图。
本地裸跑后端时需自行安装 ffmpeg 并通过 `MYZONE_FFMPEG_PATH` 指定路径;未安装时视频显示图标,其他功能不受影响。

## 技术栈

- 后端:Java 17 + Spring Boot 3 + MyBatis-Plus + MySQL 8 + MinIO(S3 兼容)+ JJWT + Thumbnailator
- 前端:Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router
- 部署:Docker Compose(nginx / Spring Boot / MySQL / MinIO 四服务)

## 已知边界(后续迭代方向)

- 上传会话在浏览器刷新后需要重新选择文件续传(分片进度服务端仍保留)
- 秒传去重、在线文档编辑、非浏览器友好格式(mkv 等)的视频转码尚未实现(接口已预留)
