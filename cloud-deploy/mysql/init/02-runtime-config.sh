#!/bin/sh
set -eu

sql_escape() {
  printf '%s' "$1" | sed "s/'/''/g"
}

minio_user=$(sql_escape "${MINIO_ROOT_USER:-ruoyi}")
minio_password=$(sql_escape "${MINIO_ROOT_PASSWORD}")
minio_public_url=$(sql_escape "${MINIO_PUBLIC_URL:-}")
qwen_key=$(sql_escape "${QWEN_API_KEY:-}")
deepseek_key=$(sql_escape "${DEEPSEEK_API_KEY:-}")

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" "${MYSQL_DATABASE}" <<SQL
UPDATE sys_oss_config
SET access_key='${minio_user}', secret_key='${minio_password}', endpoint='minio:9000', domain='${minio_public_url}'
WHERE config_key IN ('minio', 'image');

UPDATE chat_model
SET api_key='${qwen_key}'
WHERE provider_code='qianwen' AND api_key <> 'PYTHON_MODEL_GATEWAY';

UPDATE chat_model
SET api_key='${deepseek_key}'
WHERE provider_code='deepseek' AND api_key <> 'PYTHON_MODEL_GATEWAY';
SQL
