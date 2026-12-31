#!/usr/bin/env bash
# 一键：基础设施 → 后端（网关 + 双实例）→ 前端
set -e
cd "$(dirname "$0")/.."
./scripts/infra-up.sh
./scripts/start-backend.sh
./scripts/start-web.sh
echo ""
echo "实验台地址： http://127.0.0.1:15173"
echo "网关地址：   http://127.0.0.1:18000"
echo "Nacos 控制台：http://127.0.0.1:18080"
