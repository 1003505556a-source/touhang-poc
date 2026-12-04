# RuoYi AI 本地启动指南

本文档适用于在本地以源码方式启动 **RuoYi AI 后端、管理端和用户端**，并通过 Docker 启动所需的基础服务。

本文档基于以下本地目录结构：

```text
ruoyi/
├── ruoyi-ai/          # 后端
├── ruoyi-admin-main/  # 管理端
└── ruoyi-web-main/    # 用户端
```

## 1. 环境要求

| 软件 | 建议版本 | 用途 |
| --- | --- | --- |
| JDK | 17 | 编译、运行后端（项目 `pom.xml` 指定 Java 17） |
| Maven | 3.9+ | 下载依赖、编译项目 |
| MySQL | 8.0 | 业务数据库 |
| Redis | 6.2+ | 缓存、会话等 |
| Node.js | 20.10+ | 运行前端 |
| pnpm | 9.12+ | 管理端依赖管理（项目锁定 pnpm 10.14.0） |
| Git | 任意较新版本 | 获取源码（已有源码可忽略） |
| Docker Desktop | 推荐 | 启动 MySQL、Redis、Neo4j 和 Milvus |

检查本机环境：

```bash
java -version
mvn -version
docker --version
docker compose version
node -v
pnpm -v
```

`java -version` 和 `mvn -version` 中显示的 Java 版本都应为 17。项目未提供 Maven Wrapper，因此需要本机安装 Maven。

## 2. 获取代码并进入项目

```bash
git clone https://github.com/ageerle/ruoyi-ai.git
cd ruoyi-ai
```

如果已经获取代码，直接进入项目根目录即可。后续命令默认都在项目根目录执行。

## 3. 启动基础服务

本地启动至少需要 MySQL 和 Redis。本指南同时使用 Docker 启动 Neo4j 和 Milvus。

### 方式 A：使用 Docker 启动（推荐）

后端仓库已分别提供基础服务、Neo4j 和 Milvus 的 Compose 配置。先启动 MySQL 和 Redis：

```bash
docker compose -f docs/docker/ruoyi-ai/docker-compose.yaml up -d mysql redis
```

启动 Neo4j：

```bash
docker compose -f 'docs/docker/ neo4j/docker-compose.yml' up -d
```

启动 Milvus、etcd、Milvus 专用 MinIO 和 Attu 管理界面：

```bash
docker compose -f docs/docker/milvus/docker-compose.yml up -d
```

查看服务状态：

```bash
docker compose -f docs/docker/ruoyi-ai/docker-compose.yaml ps
docker compose -f 'docs/docker/ neo4j/docker-compose.yml' ps
docker compose -f docs/docker/milvus/docker-compose.yml ps
```

默认连接信息：

| 服务 | 地址 | 用户名 | 密码 |
| --- | --- | --- | --- |
| MySQL | `127.0.0.1:23306` | `root` | `root` |
| Redis | `127.0.0.1:6379` | - | 无密码 |
| Neo4j Browser | `http://localhost:7474` | `neo4j` | `your_password` |
| Neo4j Bolt | `bolt://localhost:7687` | `neo4j` | `your_password` |
| Milvus | `http://localhost:19530` | - | 无认证 |
| Milvus 健康端点 | `http://localhost:9091/healthz` | - | - |
| Attu | `http://localhost:19500` | - | 连接 `standalone:19530` |

首次创建 MySQL 容器时，Compose 会自动执行以下初始化脚本：

- `docs/script/sql/ruoyi-ai.sql`
- `docs/script/sql/snail_job_mysql.sql`

其中主业务数据库名为 `ruoyi-ai`。

> 如果该 Compose 项目以前已启动过，MySQL 数据卷已经存在，初始化脚本不会再次自动执行。需要重新初始化时，请先备份数据，再删除对应数据卷；不要在有重要数据时直接执行 `docker compose down -v`。

### 方式 B：使用本机 MySQL 和 Redis

1. 启动 MySQL 8.0 和 Redis。
2. 将项目 SQL 导入 MySQL：

```bash
mysql -uroot -p < docs/script/sql/ruoyi-ai.sql
```

该脚本会创建并初始化 `ruoyi-ai` 主库，同时包含 `snail_job` 库的基础数据。`snail_job_mysql.sql` 是供需要单独初始化 SnailJob 时使用的脚本，两者不需要重复执行。

默认开发配置使用：

- MySQL：`127.0.0.1:3306/ruoyi-ai`
- MySQL 用户名：`root`
- MySQL 密码：`root`
- Redis：`localhost:6379`，无密码

## 4. 配置本地连接

开发环境配置文件为：

```text
ruoyi-admin/src/main/resources/application-dev.yml
```

### 使用 Docker 基础服务时

Docker 中 MySQL 映射到本机 `23306`，而项目默认配置连接 `3306`。启动后端时可通过环境变量覆盖连接信息，无需修改仓库配置：

```bash
export SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_URL='jdbc:mysql://127.0.0.1:23306/ruoyi-ai?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=false&serverTimezone=GMT%2B8&autoReconnect=true&rewriteBatchedStatements=true&allowPublicKeyRetrieval=true&nullCatalogMeansCurrent=true'
export SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_USERNAME='root'
export SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD='root'
export SPRING_DATA_REDIS_HOST='127.0.0.1'
export SPRING_DATA_REDIS_PORT='6379'
export SYS_UPLOAD_PATH='./data/upload'
export VECTOR_STORE_TYPE='milvus'
```

`VECTOR_STORE_TYPE=milvus` 会将后端的知识库向量存储从默认 Weaviate 切换为 Milvus。项目默认 Milvus 地址已经是 `http://localhost:19530`，通常无需额外修改。

Neo4j 当前不会在后端启动时自动连接，因为项目明确排除了 Spring Boot 的 Neo4j 自动配置。启动 Neo4j 容器不会影响后端启动；需要使用图数据库功能时，再按具体功能配置 Bolt 地址 `bolt://localhost:7687`。

### 使用本机基础服务时

如果本机 MySQL、Redis 的端口和账号与默认配置一致，只需设置一个适合当前操作系统的上传目录：

```bash
export SYS_UPLOAD_PATH='./data/upload'
```

如果连接信息不同，也可使用上一节的同名环境变量进行覆盖。

> `application-dev.yml` 中默认上传路径为 Windows 路径 `D:\\DownLoad`，macOS/Linux 用户建议务必设置 `SYS_UPLOAD_PATH`。

## 5. 编译并启动后端

### 命令行启动

首次启动建议先在项目根目录完成编译：

```bash
mvn clean install -DskipTests
```

然后进入后端模块启动：

```bash
cd ruoyi-admin
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

执行完成后如需继续运行本文中的项目根目录命令，请先执行 `cd ..` 返回根目录。

也可以运行打包后的 JAR：

```bash
java -jar ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev
```

### IntelliJ IDEA 启动

1. 使用 IDEA 打开项目根目录，等待 Maven 依赖加载完成。
2. 将 Project SDK 设置为 JDK 17。
3. 找到启动类：

   ```text
   ruoyi-admin/src/main/java/org/ruoyi/RuoYiAIApplication.java
   ```

4. 在运行配置中设置环境变量（按实际连接信息调整）：

   ```text
   SPRING_PROFILES_ACTIVE=dev;SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_URL=jdbc:mysql://127.0.0.1:23306/ruoyi-ai?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8&allowPublicKeyRetrieval=true;SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_USERNAME=root;SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD=root;SPRING_DATA_REDIS_HOST=127.0.0.1;SPRING_DATA_REDIS_PORT=6379;SYS_UPLOAD_PATH=./data/upload
   ```

5. 运行 `RuoYiAIApplication`。

## 6. 验证启动结果

看到以下日志，表示后端启动成功：

```text
(♥◠‿◠)ﾉﾞ     RuoYi-AI启动成功   ლ(´ڡ`ლ)
```

默认后端端口为 `6039`，可访问：

- 服务首页：<http://localhost:6039/>
- OpenAPI 数据：<http://localhost:6039/v3/api-docs>
- 健康信息：<http://localhost:6039/actuator/health>

首页返回欢迎信息即说明 Web 服务已正常运行。

## 7. 启动管理端

打开一个新终端，进入管理端目录：

```bash
cd ../ruoyi-admin-main
corepack enable
pnpm install
pnpm dev:antd
```

访问：<http://localhost:5666>

管理端开发配置已经将 `/api` 代理到 `http://127.0.0.1:6039`，正常情况下无需修改 API 地址。

## 8. 启动用户端

再打开一个新终端，进入用户端目录：

```bash
cd ../ruoyi-web-main
corepack enable
pnpm install --frozen-lockfile
pnpm dev
```

用户端同时存在 npm 和 pnpm 锁文件，但当前依赖树由 `pnpm-lock.yaml` 锁定。请使用 pnpm；直接执行 `npm install` 会因为 `hook-fetch` 的 peer 版本范围检查而报 `ERESOLVE`。

Vite 默认访问地址为：<http://localhost:5173>

用户端的 `.env.development` 已配置：

```text
VITE_API_URL=http://127.0.0.1:6039
```

因此本地开发时也无需修改后端地址。数据库初始化数据对应的登录账号为：

```text
用户名：admin
密码：admin123
```

## 9. 本地服务一览

| 服务 | 地址 | 说明 |
| --- | --- | --- |
| 后端 API | <http://localhost:6039> | Spring Boot |
| 管理端 | <http://localhost:5666> | Vue/Vben |
| 用户端 | <http://localhost:5173> | Vue/Vite 源码开发端口 |
| MySQL | `127.0.0.1:23306` | `root / root` |
| Redis | `127.0.0.1:6379` | 无密码 |
| Neo4j Browser | <http://localhost:7474> | `neo4j / your_password` |
| Neo4j Bolt | `bolt://localhost:7687` | 应用连接端口 |
| Milvus | `http://localhost:19530` | 向量数据库 |
| Attu | <http://localhost:19500> | Milvus 管理界面 |

AI 对话功能还需要在管理端配置可用的大模型及 API Key；后端成功启动不代表模型调用已经可用。

## 10. 推荐启动顺序

1. 启动 Docker Desktop。
2. 启动 MySQL、Redis、Neo4j 和 Milvus。
3. 等待 MySQL 与 Milvus 变为健康状态。
4. 设置后端环境变量并启动后端。
5. 启动管理端和用户端。
6. 先访问后端首页，再访问两个前端页面。

## 11. 常见问题

### 产业基金智能填单初始化

1. 使用 `docs/docker/ruoyi-ai/docker-compose.yaml` 新建数据库卷时，MySQL 会按顺序自动执行产业基金表结构、菜单、工作流和智能体初始化脚本，无需手工导入。
2. 使用 `Dockerfile.mysql` 构建 MySQL 镜像时，上述脚本也会打包到 `/docker-entrypoint-initdb.d` 并在首次初始化时自动执行。
3. 已存在数据卷的环境不会重新执行 MySQL 初始化目录；升级时手工依次执行：
   - `docs/script/sql/update/2026-08-10-trace-tables.sql`
   - `docs/script/sql/update/2026-08-09-industry-fund-smart-form.sql`
   - `docs/script/sql/update/2026-08-10-industry-fund-agent.sql`
   - `docs/script/sql/update/2026-08-10-industry-fund-shared-knowledge.sql`
   - `docs/script/sql/update/2026-08-10-industry-fund-detail-menu-hidden.sql`
   - 早期版本再补充执行 `docs/script/sql/update/2026-08-09-industry-fund-existing-db-upgrade.sql`
4. 在“系统管理 → 参数设置”配置环境实际可用的模型：
   - `industry.fund.embeddingModel`：Embedding 模型名称。
   - `industry.fund.vectorStore`：默认 `milvus`。
   - `industry.fund.agentId`：默认自动写入产业基金智能体 ID `2086700000000000001`。
   - `industry.fund.visionModel`：扫描 PDF 和图片使用的多模态 Chat 模型。
5. 初始化脚本会自动选择一个已存在的 Chat 模型绑定智能体；部署人员仍需将该模型的 API Key 替换为真实值，必要时在智能体管理中切换模型并绑定客户知识库。
6. 首次打开产业基金表单下拉框时，系统会自动导入 3601 条内置码值；后续可在“产业基金 → 码值维护”中修改。
7. 可调用 `GET /industry-fund/draft/config/status` 检查模型、智能体、知识库和向量库配置。

数据库脚本同时会向 AI Flow 注册“产业基金智能填单”节点和标准工作流模板。

### 数据库连接失败

- Docker MySQL 的宿主机端口是 `23306`，不是 `3306`。
- 确认数据库名是 `ruoyi-ai`，与 `application-dev.yml` 保持一致。
- 检查 MySQL 容器是否健康：

  ```bash
  docker compose -f docs/docker/ruoyi-ai/docker-compose.yaml ps mysql
  ```

### 提示表不存在

通常是初始化 SQL 没有执行。检查 `ruoyi-ai` 数据库是否已有表；若使用已存在的 Docker 数据卷，请手动导入 SQL。

### Redis 连接失败

确认 Redis 已启动、端口为 `6379`。如果本机 Redis 设置了密码，还需要增加：

```bash
export SPRING_DATA_REDIS_PASSWORD='你的密码'
```

### Maven 编译使用了错误的 JDK

执行 `mvn -version`，确认其中显示的 Java version 是 17。仅修改 IDEA 的 Project SDK 不一定会改变终端 Maven 使用的 JDK。

### 端口被占用

后端默认使用 `6039`。可临时指定其他端口：

```bash
export SERVER_PORT=6040
cd ruoyi-admin
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

### Milvus 或 Attu 无法连接

确认 Milvus 的三个依赖服务都已启动：

```bash
docker compose -f docs/docker/milvus/docker-compose.yml ps
```

Milvus 首次启动通常比 MySQL、Redis 更慢。等待 `standalone` 健康后，再通过 <http://localhost:19500> 使用 Attu。

如果曾遇到旧版 MinIO 镜像 `RELEASE.2023-03-20T20-16-18Z` 无法解析，当前 Compose 已改用与 Milvus 2.5.7 兼容的 `RELEASE.2024-05-28T17-19-04Z`，并从 MinIO 官方 Quay 仓库拉取，以绕过 Docker Hub 的 `auth.docker.io` 连接问题。更新后重新拉取并启动：

```bash
docker compose -f docs/docker/milvus/docker-compose.yml pull
docker compose -f docs/docker/milvus/docker-compose.yml up -d
```

可先单独验证 MinIO 镜像：

```bash
docker pull quay.io/minio/minio:RELEASE.2024-05-28T17-19-04Z
```

如果其他镜像随后也提示 `failed to fetch oauth token`，说明 Docker Desktop 到 Docker Hub 的整体连接仍不正常。进入 Docker Desktop 的 **Settings → Resources → Proxies**，根据当前网络选择系统代理或填写可用的 HTTP/HTTPS 代理，然后应用设置并重启 Docker Desktop。

### Neo4j 无法登录

默认账号为 `neo4j / your_password`。密码只在首次创建数据卷时设置；后续修改 Compose 中的 `NEO4J_AUTH` 不会重置已有数据库密码。

### 停止 Docker 基础服务

```bash
docker compose -f docs/docker/ruoyi-ai/docker-compose.yaml stop mysql redis
docker compose -f 'docs/docker/ neo4j/docker-compose.yml' stop
docker compose -f docs/docker/milvus/docker-compose.yml stop
```

该命令只停止容器，不会删除数据库数据卷。
