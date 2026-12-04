# 构建阶段
FROM node:22-alpine AS builder

# 接收后端 API 地址（docker-compose 传入）
ARG VITE_GLOB_API_URL=/api
ENV VITE_GLOB_API_URL=${VITE_GLOB_API_URL}

# `.env` files are intentionally omitted from deployment archives. Keep the
# non-secret application identity available during the Vite HTML build.
ARG VITE_APP_TITLE="中软华腾管理平台"
ARG VITE_APP_NAMESPACE=vben-web-antd
ARG VITE_APP_STORE_SECURE_KEY=zhongruan-huateng-web
ENV VITE_APP_TITLE=${VITE_APP_TITLE} \
    VITE_APP_NAMESPACE=${VITE_APP_NAMESPACE} \
    VITE_APP_STORE_SECURE_KEY=${VITE_APP_STORE_SECURE_KEY}

# Node 构建堆内存上限，默认 4G 足够 vben 打包；机器内存小可下调，OOM 再加到 6144/8192
# 通过 --build-arg NODE_MAX_OLD_SPACE=4096 覆盖
ARG NODE_MAX_OLD_SPACE=4096
ARG NPM_REGISTRY=https://registry.npmmirror.com
ARG ALPINE_MIRROR=https://mirrors.aliyun.com/alpine

# 设置环境变量 - 优化资源使用，增加内存限制
ENV PNPM_HOME="/pnpm"
ENV PATH="$PNPM_HOME:$PATH"
ENV NODE_OPTIONS=--max-old-space-size=${NODE_MAX_OLD_SPACE}

# 安装 pnpm 和设置时区
RUN npm config set registry "${NPM_REGISTRY}" && npm i -g pnpm@10.14.0 && \
    sed -i "s|https://dl-cdn.alpinelinux.org/alpine|${ALPINE_MIRROR}|g" /etc/apk/repositories && \
    apk add --no-cache tzdata && \
    cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

# 设置工作目录
WORKDIR /app

# 一并复制 workspace 及可选的锁文件。源码 ZIP 可能没有管理端锁文件。
COPY . .
RUN --mount=type=cache,id=pnpm,target=/pnpm/store \
    if [ -f pnpm-lock.yaml ]; then \
      pnpm install --frozen-lockfile --registry "${NPM_REGISTRY}"; \
    else \
      pnpm install --no-frozen-lockfile --registry "${NPM_REGISTRY}"; \
    fi

# 构建 workspace 依赖包（使用 turbo）
RUN pnpm exec turbo build --filter="./packages/**" --concurrency=2

# 构建 web-antd 应用（直接构建，避免 turbo 过滤器问题）
WORKDIR /app/apps/web-antd
RUN pnpm run build:prod
WORKDIR /app

# 生产阶段 - 使用 nginx 部署
FROM nginx:stable-alpine AS production
ARG ALPINE_MIRROR=https://mirrors.aliyun.com/alpine

# 安装 tzdata 并设置时区
RUN sed -i "s|https://dl-cdn.alpinelinux.org/alpine|${ALPINE_MIRROR}|g" /etc/apk/repositories && \
    apk add --no-cache tzdata && \
    cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

# 配置 nginx 支持 mjs
RUN echo "types { application/javascript js mjs; }" > /etc/nginx/conf.d/mjs.conf \
    && rm -rf /etc/nginx/conf.d/default.conf

# 从构建阶段复制构建产物
COPY --from=builder /app/apps/web-antd/dist /usr/share/nginx/html

# 复制 nginx 配置文件模板
COPY apps/web-antd/nginx.conf /etc/nginx/nginx.conf.template

# 复制启动脚本
COPY apps/web-antd/docker-entrypoint.sh /docker-entrypoint.sh
RUN chmod +x /docker-entrypoint.sh

# 暴露端口
EXPOSE 5666

# 设置默认后端地址（可被 docker-compose environment 覆盖）
ENV UPSTREAM_HOST=127.0.0.1:6039

# 启动脚本（处理环境变量并启动 nginx）
CMD ["/docker-entrypoint.sh"]
