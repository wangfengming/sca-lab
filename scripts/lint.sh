#!/usr/bin/env bash
# 全项目代码规范检查：后端（Spotless + Checkstyle）+ 前端（ESLint + Prettier + tsc --noEmit）
set -e
cd "$(dirname "$0")/.."
mvn -q validate
echo "Java 代码规范检查通过（Spotless + Checkstyle）"
pnpm --dir web lint
pnpm --dir web format
pnpm --dir web typecheck
echo "前端代码规范检查通过（ESLint + Prettier + tsc --noEmit）"
