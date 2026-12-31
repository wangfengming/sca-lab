#!/usr/bin/env bash
# 代码格式化：后端 Google Java Format（AOSP 风格：4 空格、100 列）+ 前端 Prettier（120 列）
set -e
cd "$(dirname "$0")/.."
mvn -q spotless:apply
pnpm --dir web format:fix
echo "后端 + 前端代码格式化完成"
