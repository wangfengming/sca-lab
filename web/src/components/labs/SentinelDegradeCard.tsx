import { useState } from "react";
import { api, rawGet, type RawResult } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatMs } from "../../utils/format";
import { Button } from "../common/Button";
import { Card } from "../common/Card";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

export interface DegradeRuleView {
  resource: string;
  grade: string;
  rtMs: number;
  timeWindowSeconds: number;
  minRequestAmount: number;
  statIntervalMs: number;
  slowRatioThreshold: number;
}

interface SlowResult {
  round: number;
  status: number;
  elapsedMs: number;
  port: number | null;
  blocked: boolean;
  exception: string | null;
}

interface SentinelDegradeCardProps {
  loaded: boolean;
  degradeRules: DegradeRuleView[];
  onRefresh: () => Promise<void>;
}

/** 并发 8 次触发断路器，等待 400ms 后顺序 4 次观察 DegradeException。 */
async function probeSlow(slowMs: number): Promise<SlowResult[]> {
  let round = 0;
  const toRow = (r: RawResult): SlowResult => {
    round += 1;
    const data = r.data as {
      instancePort?: number;
      calledByPort?: number;
      blocked?: boolean;
      exception?: string;
    } | null;
    return {
      round,
      status: r.status,
      elapsedMs: r.elapsedMs,
      port: data?.instancePort ?? data?.calledByPort ?? null,
      blocked: r.status === 429 || Boolean(data?.blocked),
      exception: data?.exception ?? null,
    };
  };
  const url = "/api/sentinel/slow?slowMs=" + slowMs;
  const burst = await Promise.all(Array.from({ length: 8 }, () => rawGet(url)));
  await new Promise((resolve) => setTimeout(resolve, 400));
  const sequential: RawResult[] = [];
  for (let i = 0; i < 4; i++) {
    sequential.push(await rawGet(url));
  }
  return [...burst.map(toRow), ...sequential.map(toRow)];
}

export function SentinelDegradeCard({ loaded, degradeRules, onRefresh }: SentinelDegradeCardProps) {
  const [rtMs, setRtMs] = useState("200");
  const [windowSec, setWindowSec] = useState("5");
  const [minReq, setMinReq] = useState("3");
  const [slowResults, setSlowResults] = useState<SlowResult[]>([]);
  const [busy, setBusy] = useState(false);

  const applyDegrade = async () => {
    try {
      await api.post("/api/sentinel/rules/degrade", {
        rtMs: Number(rtMs),
        timeWindowSeconds: Number(windowSec),
        minRequestAmount: Number(minReq),
      });
      await onRefresh();
      toast.success("熔断规则已写入 Nacos，所有实例同步生效");
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const clearDegrade = async () => {
    try {
      await api.del("/api/sentinel/rules/degrade");
      await onRefresh();
      toast.info("已清除熔断规则");
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const runSlow = async () => {
    setBusy(true);
    setSlowResults([]);
    try {
      setSlowResults(await probeSlow(300));
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card
      title="慢调用熔断实验"
      subtitle="资源 lab-sentinel-slow（GET /api/sentinel/slow?slowMs=300 经 Feign 调 provider）"
      actions={
        loaded ? (
          <Tag tone={degradeRules.length > 0 ? "warn" : "neutral"}>
            {degradeRules.length > 0 ? "熔断规则生效中" : "未设置熔断"}
          </Tag>
        ) : null
      }
    >
      <div className={styles.formGrid}>
        <div className={ui.field}>
          <label className={ui.label} htmlFor="rtms">
            最大 RT (ms)
          </label>
          <input
            id="rtms"
            className={ui.input}
            value={rtMs}
            onChange={(e) => setRtMs(e.target.value)}
            inputMode="numeric"
          />
        </div>
        <div className={ui.field}>
          <label className={ui.label} htmlFor="win">
            熔断时长 (s)
          </label>
          <input
            id="win"
            className={ui.input}
            value={windowSec}
            onChange={(e) => setWindowSec(e.target.value)}
            inputMode="numeric"
          />
        </div>
        <div className={ui.field}>
          <label className={ui.label} htmlFor="minreq">
            最小请求数
          </label>
          <input
            id="minreq"
            className={ui.input}
            value={minReq}
            onChange={(e) => setMinReq(e.target.value)}
            inputMode="numeric"
          />
        </div>
      </div>

      <div className={ui.row} style={{ marginTop: 10 }}>
        <Button variant="primary" onClick={() => void applyDegrade()}>
          下发熔断规则
        </Button>
        <Button onClick={() => void clearDegrade()}>清除</Button>
      </div>

      <div style={{ height: 12 }} />
      <div className={styles.chips}>
        {degradeRules.length === 0 && <Tag>尚未下发熔断规则</Tag>}
        {degradeRules.map((r) => (
          <Tag key={r.resource} tone="warn">
            {r.resource} · RT &gt; {r.rtMs}ms × {r.minRequestAmount} 次 · 熔断 {r.timeWindowSeconds}s
          </Tag>
        ))}
      </div>

      <div style={{ height: 14 }} />
      <div className={ui.row}>
        <Button variant="primary" onClick={() => void runSlow()} disabled={busy}>
          {busy ? "执行中…" : "并发 8 次 + 顺序 4 次验证熔断"}
        </Button>
        <span className={ui.small + " " + ui.muted}>先并发 8 次触发熔断，再顺序 4 次观察 429 / DegradeException</span>
      </div>

      {slowResults.length > 0 && (
        <>
          <div style={{ height: 12 }} />
          <div className={styles.resultList}>
            {slowResults.map((r) => (
              <div
                key={r.round}
                className={styles.resultRow + " " + (r.blocked ? styles.resultRowDanger : styles.resultRowAccent)}
              >
                <span>{r.round <= 8 ? "并发 #" + r.round : "顺序 #" + (r.round - 8)}</span>
                <span>
                  <Tag tone={r.blocked ? "danger" : "ok"}>{r.status}</Tag>{" "}
                  <span className={ui.small + " " + ui.muted}>
                    {formatMs(r.elapsedMs)} · {r.blocked ? (r.exception ?? "Blocked") : "provider done"}
                    {r.port ? " · port " + r.port : ""}
                  </span>
                </span>
              </div>
            ))}
          </div>
        </>
      )}
    </Card>
  );
}
