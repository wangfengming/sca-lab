import { useState } from 'react';
import { api, rawGet } from '../../api/http';
import { toast } from '../../stores/toast';
import { formatMs } from '../../utils/format';
import { Button } from '../common/Button';
import { Callout } from '../common/Callout';
import { Card } from '../common/Card';
import { StatCard } from '../common/StatCard';
import { Tag } from '../common/Tag';
import ui from '../common/ui.module.css';
import styles from './labs.module.css';

interface FlowRuleView {
  resource: string;
  grade: string;
  count: number;
  controlBehavior: string;
}

interface DegradeRuleView {
  resource: string;
  grade: string;
  rtMs: number;
  timeWindowSeconds: number;
  minRequestAmount: number;
  statIntervalMs: number;
  slowRatioThreshold: number;
}

interface RulesResp {
  flowRules: FlowRuleView[];
  degradeRules: DegradeRuleView[];
  instancePort?: number;
}

interface BurstSummary {
  pass: number;
  blocked: number;
  other: number;
  totalElapsedMs: number;
  samples: { status: number; elapsedMs: number; detail: string }[];
}

interface SlowResult {
  round: number;
  status: number;
  elapsedMs: number;
  port: number | null;
  blocked: boolean;
  exception: string | null;
}

export function SentinelPanel() {
  const [rules, setRules] = useState<RulesResp | null>(null);
  const [qps, setQps] = useState('2');
  const [rtMs, setRtMs] = useState('200');
  const [windowSec, setWindowSec] = useState('5');
  const [minReq, setMinReq] = useState('3');
  const [burst, setBurst] = useState<BurstSummary | null>(null);
  const [slowResults, setSlowResults] = useState<SlowResult[]>([]);
  const [busy, setBusy] = useState(false);

  const applyFlow = async () => {
    try {
      const q = Number(qps);
      const resp = await api.post<RulesResp>('/api/sentinel/rules/flow', { qps: q });
      setRules(resp);
      toast.success('限流规则已写入 Nacos，所有实例同步生效');
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const clearFlow = async () => {
    try {
      setRules(await api.del<RulesResp>('/api/sentinel/rules/flow'));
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

  const applyDegrade = async () => {
    try {
      const resp = await api.post<RulesResp>('/api/sentinel/rules/degrade', {
        rtMs: Number(rtMs),
        timeWindowSeconds: Number(windowSec),
        minRequestAmount: Number(minReq),
      });
      setRules(resp);
      toast.success('熔断规则已写入 Nacos，所有实例同步生效');
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const clearDegrade = async () => {
    try {
      setRules(await api.del<RulesResp>('/api/sentinel/rules/degrade'));
      toast.info('已清除熔断规则');
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const runSlow = async () => {
    setBusy(true);
    setSlowResults([]);
    try {
      const collected: SlowResult[] = [];
      for (let i = 0; i < 8; i++) {
        const r = await rawGet('/api/sentinel/slow?slowMs=300');
        const data = r.data as { instancePort?: number; calledByPort?: number; blocked?: boolean; exception?: string } | null;
        const row: SlowResult = {
          round: i + 1,
          status: r.status,
          elapsedMs: r.elapsedMs,
          port: data?.instancePort ?? data?.calledByPort ?? null,
          blocked: r.status === 429 || Boolean(data?.blocked),
          exception: data?.exception ?? null,
        };
        collected.push(row);
        setSlowResults([...collected]);
      }
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        <code>@SentinelResource</code> 标记的资源会被 Sentinel 环绕；QPS 流控超过阈值直接走 blockHandler（返回 429），慢调用熔断在统计窗口内 RT
        超阈值且慢调用比例 ≥ 50% 后打开断路器，后续请求走 blockHandler（DegradeException）指定时间窗。规则通过 Nacos 配置文件{' '}
        <code>lab-sentinel-flow.json</code> / <code>lab-sentinel-degrade.json</code> 同步给两个 lab-service 实例。
      </Callout>

      <div className={styles.split}>
        <Card
          title="QPS 限流实验"
          subtitle="资源 lab-sentinel-hello（GET /api/sentinel/hello）"
          actions={
            rules ? (
              <Tag tone="accent">
                {rules.flowRules.length > 0 ? '规则生效中' : '未设置规则'}
              </Tag>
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
            {(rules?.flowRules ?? []).length === 0 && <Tag>尚未下发限流规则</Tag>}
            {(rules?.flowRules ?? []).map((r) => (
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
                      styles.resultRow +
                      ' ' +
                      (s.status === 429 ? styles.resultRowDanger : styles.resultRowAccent)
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

        <Card
          title="慢调用熔断实验"
          subtitle="资源 lab-sentinel-slow（GET /api/sentinel/slow?slowMs=300 经 Feign 调 provider）"
          actions={
            rules ? (
              <Tag tone={rules.degradeRules.length > 0 ? 'warn' : 'neutral'}>
                {rules.degradeRules.length > 0 ? '熔断规则生效中' : '未设置熔断'}
              </Tag>
            ) : null
          }
        >
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="rtms">
                最大 RT (ms)
              </label>
              <input id="rtms" className={ui.input} value={rtMs} onChange={(e) => setRtMs(e.target.value)} inputMode="numeric" />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="win">
                熔断时长 (s)
              </label>
              <input id="win" className={ui.input} value={windowSec} onChange={(e) => setWindowSec(e.target.value)} inputMode="numeric" />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="minreq">
                最小请求数
              </label>
              <input id="minreq" className={ui.input} value={minReq} onChange={(e) => setMinReq(e.target.value)} inputMode="numeric" />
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
            {(rules?.degradeRules ?? []).length === 0 && <Tag>尚未下发熔断规则</Tag>}
            {(rules?.degradeRules ?? []).map((r) => (
              <Tag key={r.resource} tone="warn">
                {r.resource} · RT &gt; {r.rtMs}ms × {r.minRequestAmount} 次 · 熔断 {r.timeWindowSeconds}s
              </Tag>
            ))}
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.row}>
            <Button variant="primary" onClick={() => void runSlow()} disabled={busy}>
              {busy ? '执行中…' : '连续调用慢接口 8 次'}
            </Button>
            <span className={ui.small + ' ' + ui.muted}>每次耗时 300ms，观察后几次触发 DegradeException</span>
          </div>

          {slowResults.length > 0 && (
            <>
              <div style={{ height: 12 }} />
              <div className={styles.resultList}>
                {slowResults.map((r) => (
                  <div
                    key={r.round}
                    className={
                      styles.resultRow +
                      ' ' +
                      (r.blocked ? styles.resultRowDanger : styles.resultRowAccent)
                    }
                  >
                    <span>第 {r.round} 次</span>
                    <span>
                      <Tag tone={r.blocked ? 'danger' : 'ok'}>{r.status}</Tag>{' '}
                      <span className={ui.small + ' ' + ui.muted}>
                        {formatMs(r.elapsedMs)} · {r.blocked ? (r.exception ?? 'Blocked') : 'provider done'}
                        {r.port ? ' · port ' + r.port : ''}
                      </span>
                    </span>
                  </div>
                ))}
              </div>
            </>
          )}
        </Card>
      </div>

      <Callout tone="warn" title="提示：">
        若「并发轰炸 20 次」全部 200，请确认已先下发限流规则（阈值 2 比较合适）；并发请求会经网关分摊到 18001 / 18004
        两个实例，各实例独立统计 QPS，但规则一致（由 Nacos 同步）。
      </Callout>
    </div>
  );
}
