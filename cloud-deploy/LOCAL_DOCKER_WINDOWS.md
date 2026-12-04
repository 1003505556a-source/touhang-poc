# RuoYi AI 本地 Docker 启动

本指南针对当前仓库中的完整系统。PowerShell 脚本使用源码构建 Java 后端、管理端、用户端和 Python 财报 Agent，并启动 MySQL、Redis、MinIO 和 Weaviate。

## 1. Windows 环境准备

1. 在**管理员 PowerShell** 中安装 WSL 2。Windows 提示重启时，保存工作后重启，再执行版本检查：

   ```powershell
   wsl --install --no-distribution
   wsl --version
   ```

   参考 [Microsoft WSL 命令说明](https://learn.microsoft.com/windows/wsl/reference)。
2. 下载并安装 [Docker Desktop for Windows](https://docs.docker.com/desktop/setup/install/windows-install/)。选择 WSL 2 后端，打开 Docker Desktop，按首次启动界面的提示操作，等待引擎就绪。
3. 在普通 PowerShell 中确认引擎类型和 Compose 版本：

   ```powershell
   docker info --format '{{.OSType}}'
   docker compose version
   ```

   第一条命令应返回 `linux`。本项目的本地配置要求 Docker Compose 2.24.4 或更新版本。

## 2. 首次启动

打开 PowerShell，进入本机项目根目录。Windows 的脚本执行策略如需调整，以下设置仅在当前 PowerShell 窗口生效。

```powershell
Set-Location -LiteralPath 'C:\Users\86189\Desktop\poc投行招募\ruoyi-main'
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass

# 生成 cloud-deploy\.env.local，自动设置本地 MySQL、MinIO 密码和内部 MCP 令牌
.\cloud-deploy\Start-LocalDocker.ps1 -Action Init

# 校验 Compose 配置，不打印环境文件中的密钥
.\cloud-deploy\Start-LocalDocker.ps1 -Action Config

# 构建镜像、启动容器，等待依赖就绪并检查两个前端的 HTTP 响应
.\cloud-deploy\Start-LocalDocker.ps1
```

首次构建需要下载基础镜像和 Maven、npm、Python 依赖。按顺序构建可降低内存峰值。进度较慢时可在 Docker Desktop 查看资源占用。若服务初始化超过默认等待时间，可执行 `.\cloud-deploy\Start-LocalDocker.ps1 -WaitSeconds 1800`。

| 服务 | 本机地址 |
| --- | --- |
| 管理端 | http://127.0.0.1:5666 |
| 用户端 | http://127.0.0.1:5137 |
| 后端 API | http://127.0.0.1:6039 |
| MinIO 控制台 | http://127.0.0.1:9090 |

MySQL、Redis 和 Weaviate 通过 Docker 内部网络连接。MySQL 会在首次创建数据卷时导入仓库中的数据库快照。需要使用 AI 对话、财报分析等模型功能时，请在首次启动前编辑 `cloud-deploy/.env.local`，填入可用的 `QWEN_API_KEY` 或 `DEEPSEEK_API_KEY`，并按需调整默认模型。核心页面可以先启动。首次导入后再配置模型时，还需在管理端更新业务数据库里的模型配置；修改环境文件本身只会影响重新创建的容器。

## 3. 日常开发

```powershell
# 查看容器及健康状态
.\cloud-deploy\Start-LocalDocker.ps1 -Action Status

# 查看关键服务日志，可用 Ctrl+C 退出跟随
.\cloud-deploy\Start-LocalDocker.ps1 -Action Logs -Service backend,mysql -Follow
.\cloud-deploy\Start-LocalDocker.ps1 -Action Logs -Service admin-web,user-web,financial-agent

# 修改源码后重新构建并启动
.\cloud-deploy\Start-LocalDocker.ps1

# 源码没变且镜像已构建时，直接启动已有镜像
.\cloud-deploy\Start-LocalDocker.ps1 -SkipBuild

# 停止项目容器，保留数据库、上传文件和其他数据卷
.\cloud-deploy\Start-LocalDocker.ps1 -Action Stop
```

启动脚本使用固定的 Compose 项目名 `ruoyi-ai-local`。端口挤占时先定位并停止对应进程，或修改 `compose.local.yml` 的宿主机端口及脚本里的页面检查地址。修改 MinIO API 的宿主机端口时，还需同步更新 `MINIO_PUBLIC_URL`。构建失败时保留首次报错，检查其中涉及的镜像源；npm、PyPI 和系统包镜像可以在 `.env.local` 中设置。
