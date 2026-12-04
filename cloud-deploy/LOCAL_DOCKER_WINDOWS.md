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
# 在当前仓库根目录执行
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass

# 生成 cloud-deploy\.env.local，自动设置本地 MySQL、MinIO 密码和内部 MCP 令牌
.\cloud-deploy\Start-LocalDocker.ps1 -Action Init

# 校验 Compose 配置，不打印环境文件中的密钥
.\cloud-deploy\Start-LocalDocker.ps1 -Action Config

# 按需逐个构建缺少的镜像，启动容器并检查访问
.\cloud-deploy\Start-LocalDocker.ps1
```

首次构建需要下载基础镜像和 Maven、npm、Python 依赖。按顺序构建可降低内存峰值。进度较慢时可在 Docker Desktop 查看资源占用。若服务初始化超过默认等待时间，可执行 `.\cloud-deploy\Start-LocalDocker.ps1 -WaitSeconds 1800`。

| 服务 | 本机地址 |
| --- | --- |
| 管理端 | http://127.0.0.1:5666 |
| 用户端 | http://127.0.0.1:5137 |
| 后端 API | http://127.0.0.1:6039 |
| MinIO API | http://127.0.0.1:19000 |
| MinIO 控制台 | http://127.0.0.1:19090 |

MySQL、Redis 和 Weaviate 通过 Docker 内部网络连接。MySQL 会在首次创建数据卷时导入仓库中的数据库快照。需要使用 AI 对话、财报分析等模型功能时，请在首次启动前编辑 `cloud-deploy/.env.local`，填入可用的 `QWEN_API_KEY` 或 `DEEPSEEK_API_KEY`，并按需调整默认模型。核心页面可以先启动。首次导入后再配置模型时，还需在管理端更新业务数据库里的模型配置；修改环境文件本身只会影响重新创建的容器。

## 3. 日常开发

```powershell
# 查看容器及健康状态
.\cloud-deploy\Start-LocalDocker.ps1 -Action Status

# 查看关键服务日志，可用 Ctrl+C 退出跟随
.\cloud-deploy\Start-LocalDocker.ps1 -Action Logs -Service backend,mysql -Follow
.\cloud-deploy\Start-LocalDocker.ps1 -Action Logs -Service admin-web,user-web,financial-agent

# 修改源码或 Skill 后重建对应镜像
.\cloud-deploy\Start-LocalDocker.ps1 -Build -Service backend,admin-web

# 源码没变且镜像已构建时，直接启动已有镜像
.\cloud-deploy\Start-LocalDocker.ps1 -SkipBuild

# 停止项目容器，保留数据库、上传文件和其他数据卷
.\cloud-deploy\Start-LocalDocker.ps1 -Action Stop
```

启动脚本使用固定的 Compose 项目名 `ruoyi-ai-local`。本地 MinIO 使用 19000 和 19090，可与占用 9000 和 9090 的原项目并行运行。修改本地 MinIO API 端口时，同步更新 `compose.local.yml` 中 MySQL 初始化所用的 `MINIO_PUBLIC_URL`。构建失败时保留首次报错，检查其中涉及的镜像源。npm、PyPI 和系统包镜像可以在 `.env.local` 中设置。

第六、七章 Skill 源文件在 `ruoyi-admin-main/apps/web-antd/src/views/skill/prospectus/imported/` 对应目录。启动时会从其中的 `SKILL.md`、`dimension.json` 和资源生成 `skill.zip`。修改规则后执行 `-Build -Service admin-web`，更新管理端的下载包。后台通过挂载目录读取新规则，新发起的任务会加载它。在撰写时选择「最新投行撰写 Skill · 四处重点」。

本地配置限制后端使用 2 核和 3 GB 内存，解析服务使用 1.5 核和 2 GB 内存。投行撰写同时处理最多两个章节和一份材料，扫描 OCR 最多并发两页。任务意外中断后，重新打开项目，等状态刷新后使用「继续生成」读取已保存的章节进度。
