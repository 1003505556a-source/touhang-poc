# RuoYi 客户端 AI 财报分析集成说明

## 交付结果

RuoYi 客户端聊天框已增加财报 PDF 专用链路：

1. 用户添加一个不超过 100MB 的 PDF；
2. 点击发送后自动建立/复用 RuoYi 会话；
3. RuoYi 后端校验登录用户与会话归属，并代理上传；
4. Python Agent Skill 解析 PDF，识别是否为财报；
5. 非财报文件立即拒绝并返回识别依据；
6. 财报文件按聊天框当前选择的模型，组合九个独立 Agent Skill 流式生成报告；
7. 分析正文保存到 RuoYi `chat_message`，刷新后仍可查看；
8. 完成卡片提供 Markdown 报告下载。

## 架构边界

```mermaid
flowchart LR
  UI["RuoYi Vue 聊天框"] -->|"JWT + PDF / SSE"| JAVA["RuoYi ruoyi-chat"]
  JAVA -->|"内网 HTTP / SSE"| PY["Python 财报 Agent"]
  PY --> PARSER["PDF 文本提取 / OCR"]
  PY --> SKILL["financial-report-analysis Skill"]
  SKILL --> DIM["九个独立维度 Agent Skill"]
  DIM --> DS["聊天框当前选择的模型"]
  JAVA --> DB["RuoYi chat_message"]
  PY --> REPORT["Markdown 报告"]
```

Java 层不重复实现 PDF/OCR 与提示词编排，只承担认证、会话权限、协议适配和持久化；
Agent Skill 可以独立调整识别阈值、分析维度与报告模板。

## 启动顺序

```bash
# 1. Python 财报 Agent（本机兼容读取原智能体 .env，不复制 Key）
cd ruoyi-ai
./scripts/start-financial-report-agent.sh

# 2. RuoYi 后端，默认 6039
mvn -pl ruoyi-admin -am spring-boot:run

# 3. RuoYi 客户端
cd ../ruoyi-web-main
pnpm dev
```

修改 Java 配置后必须重启 RuoYi 后端；Vue 开发服务可热更新。

## 后端配置

`ruoyi-admin/src/main/resources/application.yml` 已提供以下环境变量：

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `FINANCIAL_REPORT_AGENT_ENABLED` | `true` | 是否开放财报入口 |
| `FINANCIAL_REPORT_AGENT_BASE_URL` | `http://127.0.0.1:8000` | Python 服务地址 |
| `FINANCIAL_REPORT_AGENT_CONNECT_TIMEOUT_MS` | `10000` | 连接超时 |
| `FINANCIAL_REPORT_AGENT_READ_TIMEOUT_MS` | `1800000` | 解析/推理读取超时 |
| `FINANCIAL_REPORT_MAX_FILE_BYTES` | `104857600` | 最大文件字节数 |

## Agent Skill

总编排 Skill 目录：`services/financial-report-agent/skills/financial-report-analysis/`

- `SKILL.md`：执行约束、证据要求和风险分级；
- `references/dimension-skills.json`：9 个独立维度 Skill 的加载顺序；
- `references/recognition-rules.json`：财报识别信号与阈值；
- `references/report-template.md`：最终报告结构；
- `agents/openai.yaml`：Agent 元数据。

九个维度分别位于 `services/financial-report-agent/skills/financial-report-*` 目录，每个目录都包含独立的 `SKILL.md`、`agents/openai.yaml` 和 `references/dimension.json`。新增业务维度为“主营业务与行业竞争力”和“成长性与产业基金投资价值”，分别覆盖行业链位置/竞争壁垒/产业协同，以及增长质量/投资假设/投后价值创造/退出约束。

调整维度或模板不需要改 Java/Vue 代码，重启 Python 服务即可生效。

## 安全说明

- DeepSeek API Key 不进入浏览器、不进入 Java 配置，也不提交 Git；
- 客户端只能访问 RuoYi 代理接口，不能直接访问 Python Agent；
- 上传与分析接口会验证当前用户对 RuoYi 会话的归属；
- Python 服务默认只监听 `127.0.0.1`，生产环境应部署在受控内网；
- 财报报告用于辅助研判，关键投资判断应回到原始披露页复核。
