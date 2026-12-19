#!/usr/bin/env bash
# ============================================================================
# 中间件部署前置脚本（在服务器上跑，幂等）
# ----------------------------------------------------------------------------
# 干三件事：
#   1. 建目录骨架 /opt/weave/{data,logs,static}
#   2. 若 .env 不存在，从 .env.example 复制并自动生成强随机密码
#   3. 打印关键凭据（本地开发配置要照着填）
#
# 不改动任何容器，可反复执行。
# ============================================================================
set -euo pipefail

BASE="/opt/weave"
cd "$BASE"

echo "==> 目录骨架"
mkdir -p "$BASE"/data/{redis,nacos/data,nacos/logs,rabbitmq,minio,registry}
mkdir -p "$BASE"/data/logs
mkdir -p "$BASE"/static
chown -R ubuntu:ubuntu "$BASE/data" "$BASE/static"

if [[ ! -f .env ]]; then
    echo "==> 生成 .env（使用随机密码）"
    cp .env.example .env
    # Redis
    sed -i "s|^REDIS_PASSWORD=.*|REDIS_PASSWORD=$(openssl rand -hex 16)|" .env
    # RabbitMQ
    sed -i "s|^RABBITMQ_PASSWORD=.*|RABBITMQ_PASSWORD=$(openssl rand -hex 16)|" .env
    # MinIO
    sed -i "s|^MINIO_ROOT_USER=.*|MINIO_ROOT_USER=weave|" .env
    sed -i "s|^MINIO_ROOT_PASSWORD=.*|MINIO_ROOT_PASSWORD=$(openssl rand -hex 16)|" .env
    # 应用密钥
    sed -i "s|^INTERNAL_SECRET=.*|INTERNAL_SECRET=$(openssl rand -hex 24)|" .env
    sed -i "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -hex 24)|" .env
    chmod 600 .env
    echo "    .env 已生成（权限 600）"
else
    echo "==> .env 已存在，跳过生成"
fi

echo
echo "==> 当前凭据（本地 application-dev.yml / 运行配置要照抄这几项）"
grep -E '^(REDIS_PASSWORD|RABBITMQ_USER|RABBITMQ_PASSWORD|MINIO_ROOT_USER|MINIO_ROOT_PASSWORD|MINIO_BUCKET|MINIO_PUBLIC_ENDPOINT|INTERNAL_SECRET|JWT_SECRET)=' .env
echo
echo "==> 注意：DB_* 仍是占位值，业务服务不在服务器上跑，暂时不影响中间件。"
echo "==> 编排校验："
docker compose config --quiet && echo "    OK"