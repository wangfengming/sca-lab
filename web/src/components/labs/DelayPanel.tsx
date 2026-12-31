import { useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatMs, formatTime } from "../../utils/format";
import { usePolling } from "../../utils/usePolling";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface DelayJob {
  jobId: string;
  payload?: string;
  fail?: boolean;
  delayMs?: number;
  state: string;
  retries?: number;
  createdAt?: number;
  dueAt?: number;
  updatedAt?: number;
  result?: string;
  reason?: string;
  lastError?: string;
  workerPort?: number;
  instancePort?: number;
  note?: string;
}

interface DelayState {
  instancePort: number;
  pending: { jobId: string; dueAt: number; waitMs: number }[];
  ready: string[];
  processing: string[];
  dead: string[];
  inflight: { jobId: string; at: number; inMs: number }[];
  jobs: DelayJob[];
  counts: { pending: number; ready: number; processing: number; dead: number };
}

const STATE_TONE: Record<string, "accent" | "ok" | "warn" | "danger" | "neutral"> = {
  PENDING: "accent",
  PROCESSING: "warn",
  RETRY_WAIT: "warn",
  DONE: "ok",
  DEAD: "danger",
};

export function DelayPanel() {
  const [state, setState] = useState<DelayState | null>(null);
  const [delayMs, setDelayMs] = useState("1500");
  const [payload, setPayload] = useState("hello-delay");
  const [fail, setFail] = useState(false);
  const [busy, setBusy] = useState(false);
  const [lastRefreshAt, setLastRefreshAt] = useState<number | null>(null);

  const refresh = async () => {
    try {
      setState(await api.get<DelayState>("/api/delay/state"));
      setLastRefreshAt(Date.now());
    } catch {
      // 下一轮重试
    }
  };

  usePolling(refresh, 1000);

  const enqueue = async (forceFail?: boolean) => {
    setBusy(true);
    try {
      const resp = await api.post<{ jobId: string; dueAt: number; delayMs: number }>("/api/delay/jobs", {
        delayMs: Number(delayMs),
        payload,
        fail: forceFail ?? fail,
      });
      toast.success("已投递 " + resp.jobId + "，" + resp.delayMs + "ms 后到期");
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const reset = async () => {
    try {
      await api.post("/api/delay/reset");
      toast.info("延迟队列已清空");
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const columns: Column<DelayJob>[] = [
    { key: "jobId", title: "jobId", render: (row) => <span className={ui.mono}>{row.jobId}</span> },
    { key: "payload", title: "payload", render: (row) => row.payload ?? "-" },
    {
      key: "state",
      title: "状态",
      render: (row) => (
        <Tag tone={STATE_TONE[row.state] ?? "neutral"} dot>
          {row.state}
        </Tag>
      ),
    },
    { key: "retries", title: "重试", render: (row) => row.retries ?? 0 },
    { key: "delayMs", title: "延迟", render: (row) => formatMs(row.delayMs) },
    { key: "worker", title: "执行实例", render: (row) => row.workerPort ?? row.instancePort ?? "-" },
    {
      key: "detail",
      title: "结果 / 原因",
      render: (row) => <span className={ui.small}>{row.result ?? row.reason ?? row.lastError ?? row.note ?? "-"}</span>,
    },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        ZSet <code>lab:delay:pending</code> 按到期时间排序。定时器用 Lua 原子地把到期任务从 ZSet 搬到 ready 列表；worker
        用 <code>BRPOPLPUSH</code>（Spring Data Redis 的 <code>rightPopAndLeftPush</code>）把任务从 ready
        原子弹出并登记到 processing，处理成功后 LREM 确认；失败不确认，留在 processing 等可见性超时到期后由 Lua 搬回
        pending 重试，超过 3 次进死信列表。所有搬运都是原子操作，两个 lab-service 实例抢同一个队列也不会重复消费。
      </Callout>

      <div className={styles.split}>
        <Card title="投递延迟任务" subtitle="到点后由任一实例的 worker 消费">
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="delay-ms">
                延迟毫秒数
              </label>
              <input
                id="delay-ms"
                className={ui.input}
                value={delayMs}
                onChange={(e) => setDelayMs(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="delay-payload">
                payload
              </label>
              <input
                id="delay-payload"
                className={ui.input}
                value={payload}
                onChange={(e) => setPayload(e.target.value)}
              />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>选项</span>
              <label className={ui.check} style={{ height: 34 }}>
                <input type="checkbox" checked={fail} onChange={(e) => setFail(e.target.checked)} />
                模拟处理失败（重试 3 次后进死信）
              </label>
            </div>
          </div>
          <div className={ui.row} style={{ marginTop: 12 }}>
            <Button variant="primary" onClick={() => void enqueue()} disabled={busy}>
              {busy ? "投递中…" : "投递任务"}
            </Button>
            <Button onClick={() => void enqueue(true)} disabled={busy}>
              投递一个必失败任务
            </Button>
            <Button variant="ghost" onClick={() => void reset()}>
              清空队列
            </Button>
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            当前队列长度（实例 {state?.instancePort ?? "-"}）
          </div>
          <div className={ui.grid4}>
            <StatCard label="pending（ZSet）" value={state?.counts.pending ?? 0} />
            <StatCard label="ready（List）" value={state?.counts.ready ?? 0} />
            <StatCard label="processing（List）" value={state?.counts.processing ?? 0} />
            <StatCard
              label="dead（死信）"
              value={state?.counts.dead ?? 0}
              tone={(state?.counts.dead ?? 0) > 0 ? "danger" : "default"}
            />
          </div>
          <div style={{ height: 10 }} />
          <div className={styles.resultList}>
            {(state?.pending ?? []).slice(0, 6).map((p) => (
              <div key={p.jobId} className={styles.resultRow}>
                <span className={ui.mono}>{p.jobId}</span>
                <span className={ui.small + " " + ui.muted}>还需等待 {formatMs(p.waitMs)}</span>
              </div>
            ))}
            {(state?.inflight ?? []).slice(0, 6).map((i) => (
              <div key={"inflight-" + i.jobId} className={styles.resultRow + " " + styles.resultRowWarn}>
                <span className={ui.mono}>{i.jobId}</span>
                <span className={ui.small + " " + ui.muted}>
                  inflight {i.inMs >= 0 ? "剩余 " : "已超时 "}
                  {formatMs(Math.abs(i.inMs))}
                </span>
              </div>
            ))}
          </div>
        </Card>

        <Card title="任务状态（每秒轮询）" subtitle="状态流转：PENDING → PROCESSING → DONE / RETRY_WAIT → DEAD">
          <Callout tone="info" title="怎么玩：">
            点「投递任务」看它 ~1.5 秒后变 DONE；点「投递一个必失败任务」看它 RETRY_WAIT 重试 3 次（每次约 1.2
            秒）后进入 DEAD。两个 lab-service 实例都在抢同一个 Redis 队列，所以执行实例可能不是投递的那个。
          </Callout>
          <div style={{ height: 12 }} />
          <DataTable columns={columns} rows={state?.jobs ?? []} rowKey={(row) => row.jobId} empty="还没有任务" />
          {state && state.dead.length > 0 && (
            <>
              <div style={{ height: 10 }} />
              <div className={styles.chips}>
                <span className={ui.label}>死信列表：</span>
                {state.dead.map((id) => (
                  <Tag key={id} tone="danger">
                    {id}
                  </Tag>
                ))}
              </div>
            </>
          )}
          {state && (state.ready.length > 0 || state.processing.length > 0) && (
            <>
              <div style={{ height: 8 }} />
              <div className={ui.small + " " + ui.muted}>
                ready: {state.ready.join(", ") || "-"} · processing: {state.processing.join(", ") || "-"}
              </div>
            </>
          )}
          <div style={{ height: 8 }} />
          <div className={ui.small + " " + ui.muted}>
            最近刷新：{lastRefreshAt === null ? "-" : formatTime(lastRefreshAt)}
          </div>
        </Card>
      </div>
    </div>
  );
}
