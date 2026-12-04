# 中软华腾 AI 系统云服务器部署包

## 服务器要求

- Linux x86_64 或 ARM64，Docker 24+，Docker Compose v2；
- 建议至少 8 核 CPU、16 GB 内存、80 GB 可用磁盘；
- 安全组按需开放 `5666`（管理端）、`5137`（用户端）。`6039`、`9000`、`9090` 建议仅在运维时开放；
- 首次构建需要访问 Maven、npm、Docker Hub/Quay 镜像仓库。

## 启动

```bash
tar -xzf zhongruan-huateng-ai-docker-*.tar.gz
cd zhongruan-huateng-ai/cloud-deploy
cp .env.example .env
vi .env
chmod +x scripts/*.sh
./scripts/start.sh
```

首次构建约需 10～30 分钟。查看状态与日志：

```bash
docker compose ps
./scripts/logs.sh backend
./scripts/logs.sh financial-agent
```

默认入口：管理端 `http://服务器IP:5666`，用户端 `http://服务器IP:5137`。

构建依赖默认使用国内镜像：阿里云 Debian/Ubuntu/Alpine/PyPI/Maven 和 npmmirror。镜像地址均可在 `.env` 中覆盖。

## 数据说明

`mysql/init/01-current-database.sql` 是打包时的本地数据库快照，仅在 MySQL 数据卷第一次创建时导入。快照中的模型密钥已经脱敏，首次初始化会从 `.env` 写入。再次启动不会重复导入。MySQL、Redis、Weaviate 使用 Docker 数据卷；MinIO 和 Python 财报文件随包携带并绑定到容器中。

生产环境部署完成后，请立即修改默认管理员密码；不要把 `.env` 上传到公开仓库。建议再使用 Nginx/Caddy 配置域名、HTTPS 和访问控制。

## 常用操作

```bash
# 停止（保留数据）
./scripts/stop.sh

# 更新代码后重新构建
docker compose up -d --build

# 危险：同时删除所有业务数据卷
docker compose down -v
```
