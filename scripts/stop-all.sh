#!/usr/bin/env bash
cd "$(dirname "$0")/.."
for pid_file in .data/pids/*.pid; do
  [ -e "$pid_file" ] || continue
  pid=$(cat "$pid_file")
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" && echo "已停止 $(basename "$pid_file" .pid) (pid $pid)"
  fi
  python3 -c "import os,sys; os.remove(sys.argv[1]) if os.path.exists(sys.argv[1]) else None" "$pid_file"
done
echo "基础设施容器仍在运行；如需关闭执行 ./scripts/infra-down.sh"
