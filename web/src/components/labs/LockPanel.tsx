import { useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatMs } from "../../utils/format";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface LockResult {
  mode: "none" | "redis";
  threads: number;
  incrementsPerThread: number;
  expected: number;
  actual: number;
  lostUpdates: number;
  workMs: number;
  leaseMs: number;
  elapsedMs: number;
  errors: number;
  instancePort: number;
}

interface HistoryRow extends LockResult {
  id: number;
}

export function LockPanel() {
  const [mode, setMode] = useState<"none" | "redis">("redis");
  const [threads, setThreads] = useState("8");
  const [increments, setIncrements] = useState("10");
  const [workMs, setWorkMs] = useState("5");
  const [leaseMs, setLeaseMs] = useState("3000");
  const [result, setResult] = useState<LockResult | null>(null);
  const [history, setHistory] = useState<HistoryRow[]>([]);
  const [running, setRunning] = useState(false);

  const run = async (runMode: "none" | "redis") => {
    setRunning(true);
    try {
      const resp = await api.post<LockResult>("/api/lock/demo", {
        mode: runMode,
        threads: Number(threads),
        incrementsPerThread: Number(increments),
        workMs: Number(workMs),
        leaseMs: Number(leaseMs),
      });
      setResult(resp);
      setHistory((prev) => [{ ...resp, id: Date.now() }, ...prev].slice(0, 10));
      if (resp.errors > 0) toast.info("本次有 " + resp.errors + " 个线程异常，可查看结果");
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setRunning(false);
    }
  };

  const columns: Column<HistoryRow>[] = [
    {
      key: "id",
      title: "时间",
      render: (row) => <span className={ui.mono}>{new Date(row.id).toLocaleTimeString("zh-CN")}</span>,
    },
    {
      key: "mode",
      title: "模式",
      render: (row) => (
        <Tag tone={row.mode === "redis" ? "accent" : "neutral"}>{row.mode === "redis" ? "Redis 锁" : "不加锁"}</Tag>
      ),
    },
    { key: "expected", title: "期望值", render: (row) => row.expected },
    { key: "actual", title: "实际值", render: (row) => row.actual },
    {
      key: "lostUpdates",
      title: "丢失更新",
      render: (row) => <Tag tone={row.lostUpdates > 0 ? "danger" : "ok"}>{row.lostUpdates}</Tag>,
    },
    { key: "elapsedMs", title: "耗时", render: (row) => formatMs(row.elapsedMs) },
    { key: "port", title: "实例", render: (row) => row.instancePort },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        「读 value → 改 → 写回」不是原子操作。不加锁时多个线程读到同一个旧值，写回后互相覆盖导致丢更新。加锁使用{" "}
        <code>SET lock token NX PX leaseMs</code> 一条命令加锁并带租期；解锁用 Lua 脚本比较自己的 token 再
        DEL，防止锁过期后误删别人的锁。 生产里还要配合 watchdog 续期、可重入等，这里保留最小正确骨架。
      </Callout>

      <div className={styles.split}>
        <Card title="实验参数" subtitle="目标：把 lab_counter 的 lock-demo 从 0 加到 threads × incrementsPerThread">
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <span className={ui.label}>模式</span>
              <div className={styles.pillGroup}>
                <button
                  type="button"
                  className={styles.pillOption + (mode === "none" ? " " + styles.pillActive : "")}
                  onClick={() => setMode("none")}
                >
                  不加锁
                </button>
                <button
                  type="button"
                  className={styles.pillOption + (mode === "redis" ? " " + styles.pillActive : "")}
                  onClick={() => setMode("redis")}
                >
                  Redis 锁
                </button>
              </div>
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="lock-threads">
                线程数
              </label>
              <input
                id="lock-threads"
                className={ui.input}
                value={threads}
                onChange={(e) => setThreads(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="lock-inc">
                每线程自增次数
              </label>
              <input
                id="lock-inc"
                className={ui.input}
                value={increments}
                onChange={(e) => setIncrements(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="lock-work">
                读改写耗时 workMs
              </label>
              <input
                id="lock-work"
                className={ui.input}
                value={workMs}
                onChange={(e) => setWorkMs(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="lock-lease">
                锁租期 leaseMs
              </label>
              <input
                id="lock-lease"
                className={ui.input}
                value={leaseMs}
                onChange={(e) => setLeaseMs(e.target.value)}
                inputMode="numeric"
              />
            </div>
          </div>

          <div className={ui.row} style={{ marginTop: 14 }}>
            <Button variant="primary" onClick={() => void run(mode)} disabled={running}>
              {running ? "执行中…" : mode === "redis" ? "用 Redis 锁跑一次" : "不加锁跑一次"}
            </Button>
            <Button onClick={() => void run("none")} disabled={running}>
              对比：不加锁
            </Button>
            <Button onClick={() => void run("redis")} disabled={running}>
              对比：Redis 锁
            </Button>
          </div>

          <div style={{ height: 12 }} />
          <Callout tone="info" title="观察点：">
            不加锁通常会出现 lostUpdates &gt; 0（实际值远小于期望值）；Redis 锁跑完 actual 应等于
            expected、lostUpdates=0，耗时约为 expected × workMs。两个实例共用同一把 Redis 锁与同一张 MySQL 计数表。
          </Callout>
        </Card>

        <Card
          title="本次结果"
          actions={
            result ? (
              <Tag tone={result.mode === "redis" ? "accent" : "neutral"}>
                {result.mode === "redis" ? "Redis 锁" : "不加锁"}
              </Tag>
            ) : null
          }
        >
          {result ? (
            <>
              <div className={ui.grid3}>
                <StatCard label="期望值" value={result.expected} />
                <StatCard
                  label="实际值"
                  value={result.actual}
                  tone={result.actual === result.expected ? "accent" : "danger"}
                />
                <StatCard
                  label="丢失更新"
                  value={result.lostUpdates}
                  tone={result.lostUpdates > 0 ? "danger" : "default"}
                  hint={"耗时 " + formatMs(result.elapsedMs)}
                />
              </div>
              <div style={{ height: 12 }} />
              <div className={styles.resultRow}>
                <span>执行参数</span>
                <span className={ui.mono}>
                  {result.threads} 线程 × {result.incrementsPerThread} 次 · workMs={result.workMs} · leaseMs=
                  {result.leaseMs}
                </span>
              </div>
              <div style={{ height: 6 }} />
              <div className={styles.resultRow}>
                <span>服务实例</span>
                <span className={ui.mono}>
                  port {result.instancePort} · errors {result.errors}
                </span>
              </div>
            </>
          ) : (
            <div className={ui.empty}>点击左侧按钮运行一次并发实验</div>
          )}

          <div style={{ height: 12 }} />
          <div className={ui.label} style={{ marginBottom: 4 }}>
            解锁 Lua（RedisLockHelper）
          </div>
          <pre className={ui.codeBlock}>{`if redis.call('get', KEYS[1]) == ARGV[1] then
  return redis.call('del', KEYS[1])
else
  return 0
end`}</pre>
        </Card>
      </div>

      <Card title="历史结果" subtitle="便于对比多次运行；加锁更慢但结果准确，不加锁更快却丢更新">
        <DataTable columns={columns} rows={history} rowKey={(row) => row.id} empty="还没有运行记录" />
      </Card>
    </div>
  );
}
