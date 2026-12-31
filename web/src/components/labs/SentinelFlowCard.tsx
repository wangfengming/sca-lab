import { useState } from 'react';
import { api, rawGet } from '../../api/http';
import { toast } from '../../stores/toast';
import { formatMs } from '../../utils/format';
import { Button } from '../common/Button';
import { Card } from '../common/Card';
import { StatCard } from '../common/StatCard';
import { Tag } from '../common/Tag';
import ui from '../common/ui.module.css';
import styles from './labs.module.css';

export interface FlowRuleView {
  resource: string;
  grade: string;
  count: number;
  controlBehavior: string;
}

interface BurstSummary {
  pass: number;
  blocked: number;
  other: number;
  totalElapsedMs: number;
  samples: { status: number; elapsedMs: number; detail: string }[];
}

interface SentinelFlowCardProps {
  loaded: boolean;
  flowRules: FlowRuleView[];
  onRefresh: () => Promise<void>;
}

export function SentinelFlowCard({ loaded, flowRules, onRefresh }: SentinelFlowCardProps) {
  const [qps, setQps] = useState('2');
  const [burst, setBurst] = useState<BurstSummary | null>(null);
  const [busy, setBusy] = useState(false);

  const applyFlow = async () => {
    try {
      await api.post('/api/sentinel/rules/flow', { qps: Number(qps) });
      await onRefresh();
      toast.success('限流规则已写入 Nacos，所有实例同步生效');
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const clearFlow = async () => {
    try {
      await api.del('/api/sentinel/rules/flow');
      await onRefresh();
      toast.info('已清除限流规则');
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const runBurst = async () => {
    setBusy(true);
    try {
      const start = performance.now();
      const results = await Promise.all(
        Array.from({ length: 20 }, () => rawGet('/api/sentinel/hello')),
      );
      const totalElapsedMs = performance.now() - start;
      let pass = 0;
      let blocked = 0;
      let other = 0;
      const samples: BurstSummary['samples'] = [];
      for (const r of results) {
        if (r.status === 200) pass++;
        else if (r.status === 429) blocked++;
        else other++;
        const data = r.data as { instancePort?: number; exception?: string; message?: string } | null;
        samples.push({
          status: r.status,
          elapsedMs: r.elapsedMs,
          detail:
            r.status === 429
              ? (data?.exception ?? 'Blocked') + ' · port ' + data?.instancePort
              : 'port ' + (data?.instancePort ?? '-'),
        });
      }
      setBurst({ pass, blocked, other, totalElapsedMs, samples });
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card
      title="QPS 限流实验"
      subtitle="资源 lab-sentinel-hello（GET /api/sentinel/hello）"
      actions={
        loaded ? (
          <Tag tone="accent">{flowRules.length > 0 ? '规则生效中' : '未设置规则'}</Tag>
        ) : null
      }
    >
      <div className={styles.formGrid}>
        <div className={ui.field}>
          <label className={ui.label} htmlFor="qps">
            QPS 阈值
          </label>
          <input id="qps" className={ui.input} value={qps} onChange={(e) => setQps(e.target.value)} inputMode="decimal" />
        </div>
        <div className={ui.field}>
          <span className={ui.label}>操作</span>
          <div className={ui.row}>
            <Button variant="primary" onClick={() => void applyFlow()}>
              下发限流规则
            </Button>
            <Button onClick={() => void clearFlow()}>清除</Button>
          </div>
        </div>
      </div>

      <div style={{ height: 12 }} />
      <div className={ui.label} style={{ marginBottom: 4 }}>
        当前规则
      </div>
      <div className={styles.chips}>
        {flowRules.length === 0 && <Tag>尚未下发限流规则</Tag>}
        {flowRules.map((r) => (
          <Tag key={r.resource} tone="accent">
            {r.resource} · {r.grade} ≤ {r.count} · {r.controlBehavior}
          </Tag>
        ))}
      </div>

      <div style={{ height: 14 }} />
      <div className={ui.row}>
        <Button variant="primary" onClick={() => void runBurst()} disabled={busy}>
          {busy ? '轰炸中…' : '并发轰炸 20 次'}
        </Button>
        <span className={ui.small + ' ' + ui.muted}>
          同时发出 20 个 GET /api/sentinel/hello，统计 200 与 429
        </span>
      </div>

      {burst && (
        <>
          <div style={{ height: 12 }} />
          <div className={ui.grid3}>
            <StatCard label="通过 200" value={burst.pass} tone="accent" />
            <StatCard label="被限流 429" value={burst.blocked} tone={burst.blocked > 0 ? 'danger' : 'default'} />
            <StatCard label="总耗时" value={formatMs(burst.totalElapsedMs)} hint={'其它状态 ' + burst.other} />
          </div>
          <div style={{ height: 10 }} />
          <div className={styles.resultList}>
            {burst.samples.map((s, i) => (
              <div
                key={i}
                className={
                  styles.resultRow + ' ' + (s.status === 429 ? styles.resultRowDanger : styles.resultRowAccent)
                }
              >
                <span>请求 #{i + 1}</span>
                <span>
                  <Tag tone={s.status === 429 ? 'danger' : 'ok'}>{s.status}</Tag>{' '}
                  <span className={ui.small + ' ' + ui.muted}>
                    {formatMs(s.elapsedMs)} · {s.detail}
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
