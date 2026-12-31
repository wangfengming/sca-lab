#!/usr/bin/env bash
# 启动 1 个网关 + 2 个 lab-provider（18002/18003）+ 2 个 lab-service（18001/18004）
set -e
cd "$(dirname "$0")/.."
ROOT=$(pwd)
mkdir -p .data/logs .data/pids

if [ "${SKIP_BUILD:-0}" != "1" ]; then
  echo "构建（mvn -q -DskipTests package）..."
  mvn -q -DskipTests package
fi

start_one() {
  local name="$1" jar="$2"; shift 2
  local pid_file="$ROOT/.data/pids/$name.pid"
  if [ -f "$pid_file" ] && kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    echo "$name 已在运行 (pid $(cat "$pid_file"))"
    return
  fi
  python3 - "$name" "$jar" "$ROOT/.data/logs/$name.log" "$pid_file" "$@" <<'PYEOF'
import os, subprocess, sys
name, jar, log_path, pid_path, *extra = sys.argv[1:]
log = open(log_path, 'a')
p = subprocess.Popen(['java', '-Xms128m', '-Xmx384m', '-jar', jar, *extra], stdin=subprocess.DEVNULL,
                     stdout=log, stderr=subprocess.STDOUT, start_new_session=True, cwd=os.getcwd())
open(pid_path, 'w').write(str(p.pid))
print(f"启动 {name} pid={p.pid}")
PYEOF
}

start_one provider-18002 "$ROOT/lab-provider/target/lab-provider-0.1.0-SNAPSHOT.jar" --server.port=18002
start_one provider-18003 "$ROOT/lab-provider/target/lab-provider-0.1.0-SNAPSHOT.jar" --server.port=18003
start_one service-18001 "$ROOT/lab-service/target/lab-service-0.1.0-SNAPSHOT.jar" --server.port=18001
start_one service-18004 "$ROOT/lab-service/target/lab-service-0.1.0-SNAPSHOT.jar" --server.port=18004
start_one gateway "$ROOT/lab-gateway/target/lab-gateway-0.1.0-SNAPSHOT.jar"

echo "等待网关与后端就绪（首次启动需灌 100 万行索引实验数据，约 15~20 秒）..."
for i in $(seq 1 60); do
  if curl -fsS --max-time 2 http://127.0.0.1:18000/api/health >/dev/null 2>&1 \
     && curl -fsS --max-time 2 http://127.0.0.1:18000/provider/api/provider/info >/dev/null 2>&1; then
    echo "后端已就绪：网关 http://127.0.0.1:18000"
    exit 0
  fi
  sleep 2
done
echo "后端启动超时，查看 .data/logs/*.log" >&2
exit 1
