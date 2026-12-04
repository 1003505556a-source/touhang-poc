# RuoYi AI 财报分析侧车

该服务是 RuoYi 客户端财报入口的 Python 分析引擎，负责：

- PDF 原生文字解析与扫描页 OCR 回退，DOC/DOCX 自动转换后复用同一解析链路；
- 自动检测图表、图片和复杂版面，并使用视觉模型补充结构化证据；
- 自动识别文件是否为企业财报；
- 加载 `skills/financial-report-analysis` 总编排 Agent Skill；
- 固定执行需求规定的 7 个核心 Skill，并按当前注册清单执行可自由增删改查的自选 Skill；
- 使用 RuoYi 聊天框当前选择的模型执行产业基金多维财务与业务分析；
- 输出带原始页码证据的 Markdown 报告。

## 启动

扫描版或全页图片版 PDF 依赖 Poppler 和 Tesseract 中文 OCR；Word 财报还需要
LibreOffice。Docker 镜像已包含这些组件。在 macOS 上先安装：

```bash
brew install poppler tesseract tesseract-lang libreoffice
```

可用以下命令确认 `chi_sim` 已安装：

```bash
tesseract --list-langs
```

多模态识别默认开启。DOC/DOCX 会先在独立临时目录转换为 PDF，以保留分页、表格、
Office 图表和图片版式；之后解析器读取 PDF 原生文字和 OCR，再筛选文字稀疏页、含大图页和
财务图表页，渲染后调用 `VISION_MODEL`。默认最多处理 10 页，不会把整份 PDF 全量发送给
视觉模型。可通过 `ENABLE_VISION`、`VISION_MAX_PAGES`、`VISION_RENDER_DPI` 和
`VISION_MAX_IMAGE_BYTES` 调整；视觉服务失败时自动保留文字/OCR 结果继续处理。

```bash
cd ruoyi-ai/services/financial-report-agent
python3 -m pip install -r requirements.txt
cp .env.example .env
# 在 .env 中设置 QWEN_API_KEY 和可选的 DEEPSEEK_API_KEY，严禁提交该文件
python3 run.py
```

默认监听 `127.0.0.1:8000`。RuoYi 后端通过
`FINANCIAL_REPORT_AGENT_BASE_URL` 指定服务地址。

分析上下文默认按当前已注册维度均衡选择最多 28 个高相关证据页、约 4.5 万字符，
分别可通过 `MAX_ANALYSIS_PAGES` 和 `MAX_ANALYSIS_CHARS` 调整。该预算会为全部 Skill、
知识库证据和模型生成完整报告预留空间，也可避免首个 token 长时间无响应。

RuoYi 集成默认将全部已注册维度分任务执行：核心结论先流式返回，其余维度并行生成后
按固定顺序组装。单维度证据默认不超过 6 页、1 万字符，可通过
`MAX_DIMENSION_PAGES` 和 `MAX_DIMENSION_CHARS` 调整。

## 接口

- `GET /api/health`：健康检查。
- `GET /api/dimensions`：查看当前加载的核心与自选 Skill 及结构化配置。
- `POST /api/model/chat/stream`：RuoYi 普通聊天和财报分析共用的 Python 流式模型网关。
- `POST /api/model/chat`：同步模型网关，供现有 Agent/Supervisor 调用。
- `POST /api/files`：上传并识别 PDF、DOC 或 DOCX。
- `POST /api/analyze/stream`：以 SSE 输出识别阶段和报告正文。
- `GET /api/reports/{id}/download`：下载 Markdown 报告。

Qwen/DeepSeek Key 只允许通过环境变量或本目录未入库的 `.env` 注入。
