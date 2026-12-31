#!/usr/bin/env bash
cd "$(dirname "$0")/.."
for pid_file in .data/pids/*.pid; do
  [ -e "$pid_file" ] || continue
  case "$(basename "$pid_file")" in
    web.pid) continue ;;   # 前端由 stop-all.sh 或手动 kill web.pid 处理
  esac
  pid=$(cat "$pid_file")
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" && echo "已停止 $(basename "$pid_file" .pid) (pid $pid)"
  fi
  python3 -c "import os,sys; os.remove(sys.argv[1]) if os.path.exists(sys.argv[1]) else None" "$pid_file"
done
