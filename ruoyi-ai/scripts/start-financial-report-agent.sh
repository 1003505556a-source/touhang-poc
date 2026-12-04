#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
AGENT_DIR="$(cd "${SCRIPT_DIR}/../services/financial-report-agent" && pwd)"
LOCAL_ENV_FILE="${AGENT_DIR}/.env"
COMPAT_ENV_FILE="${FINANCIAL_REPORT_AGENT_ENV_FILE:-/Users/jiangzhilong/Documents/ChatGPT/reportanalysis/.env}"

if [[ -f "${LOCAL_ENV_FILE}" ]]; then
  set -a
  source "${LOCAL_ENV_FILE}"
  set +a
elif [[ -f "${COMPAT_ENV_FILE}" ]]; then
  set -a
  source "${COMPAT_ENV_FILE}"
  set +a
fi

if [[ -z "${QWEN_API_KEY:-}" ]]; then
  echo "缺少 QWEN_API_KEY，请配置 ${LOCAL_ENV_FILE} 或环境变量。" >&2
  exit 1
fi

cd "${AGENT_DIR}"
PYTHON_BIN="${AGENT_DIR}/.venv/bin/python"
if [[ ! -x "${PYTHON_BIN}" ]]; then
  PYTHON_BIN="python3"
fi
exec "${PYTHON_BIN}" run.py
