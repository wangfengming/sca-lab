#!/usr/bin/env bash
# 启动基础设施：MySQL(13306) Redis(16379) Nacos(8848, 控制台 18080) RocketMQ(9876/10911)
set -e
cd "$(dirname "$0")/.."
docker compose up -d "$@"
echo "等待 MySQL / Redis / Nacos 就绪..."
for i in $(seq 1 60); do
  ok=0
  docker exec lab-mysql mysqladmin ping -hlocalhost -plab123 --silent >/dev/null 2>&1 && ok=$((ok+1))
  docker exec lab-redis redis-cli ping 2>/dev/null | grep -q PONG && ok=$((ok+1))
  curl -fsS --max-time 2 -o /dev/null http://127.0.0.1:18080/ && ok=$((ok+1))
  if [ "$ok" -eq 3 ]; then
    echo "基础设施已就绪"
    exit 0
  fi
  sleep 2
done
echo "等待超时，请检查 docker compose logs" >&2
exit 1
