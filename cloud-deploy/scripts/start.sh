#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."

if [ ! -f .env ]; then
  cp .env.example .env
  echo "已生成 cloud-deploy/.env，请先修改密码和模型 API Key。"
  exit 1
fi

docker compose config >/dev/null
docker compose up -d --build
docker compose ps

echo "管理端：http://服务器IP:5666"
echo "用户端：http://服务器IP:5137"
echo "MinIO 控制台：http://服务器IP:9090"
