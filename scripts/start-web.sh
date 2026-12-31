#!/usr/bin/env bash
# 启动前端开发服务器（Vite 15173，/api 代理到网关 18000）
set -e
cd "$(dirname "$0")/.."
mkdir -p .data/logs .data/pids
if [ -f .data/pids/web.pid ] && kill -0 "$(cat .data/pids/web.pid)" 2>/dev/null; then
  echo "web 已在运行 (pid $(cat .data/pids/web.pid))"
  exit 0
fi
cd web
if [ ! -d node_modules ]; then
  pnpm install
fi
python3 - "$PWD" "$(cd .. && pwd)/.data/logs/web.log" "$(cd .. && pwd)/.data/pids/web.pid" <<'PYEOF'
import os, subprocess, sys
cwd, log_path, pid_path = sys.argv[1:]
log = open(log_path, 'a')
p = subprocess.Popen(['pnpm', 'dev', '--host', '127.0.0.1'], stdin=subprocess.DEVNULL,
                     stdout=log, stderr=subprocess.STDOUT, start_new_session=True, cwd=cwd)
open(pid_path, 'w').write(str(p.pid))
print(f"启动 web pid={p.pid}")
PYEOF
sleep 1
echo "前端: http://127.0.0.1:15173"
