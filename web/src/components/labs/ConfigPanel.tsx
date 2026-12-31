import { useRef, useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatTime } from "../../utils/format";
import { usePolling } from "../../utils/usePolling";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface ConfigResp {
  instancePort: number;
  instanceId: string;
  dataId: string;
  group: string;
  config: {
    greeting: string;
    l1Enabled: boolean;
    cacheTtlSeconds: number;
  };
  refresh: {
    count: number;
    lastRefreshAt: number;
    lastChangedKeys: string[];
  };
  rawContent: string;
}

interface Observation {
  key: string;
  at: string;
  port: number;
  greeting: string;
  l1: string;
  ttl: number;
  refreshCount: number;
}

export function ConfigPanel() {
  const [data, setData] = useState<ConfigResp | null>(null);
  const [history, setHistory] = useState<Observation[]>([]);
  const [greeting, setGreeting] = useState("你好，Spring Cloud Alibaba");
  const [l1Enabled, setL1Enabled] = useState(true);
  const [ttl, setTtl] = useState("60");
  const [publishing, setPublishing] = useState(false);
  const [error, setError] = useState("");
  const inited = useRef(false);

  const fetchCurrent = async () => {
    try {
      const resp = await api.get<ConfigResp>("/api/config/current");
      setData(resp);
      setError("");
      if (!inited.current) {
        inited.current = true;
        setGreeting(resp.config.greeting);
        setL1Enabled(resp.config.l1Enabled);
        setTtl(String(resp.config.cacheTtlSeconds));
      }
      const obs: Observation = {
        key: String(Date.now()) + "-" + resp.instancePort,
        at: formatTime(Date.now()),
        port: resp.instancePort,
        greeting: resp.config.greeting,
        l1: resp.config.l1Enabled ? "开" : "关",
        ttl: resp.config.cacheTtlSeconds,
        refreshCount: resp.refresh.count,
      };
      setHistory((prev) => {
        const last = prev[0];
        if (
          last &&
          last.port === obs.port &&
          last.greeting === obs.greeting &&
          last.l1 === obs.l1 &&
          last.ttl === obs.ttl &&
          last.refreshCount === obs.refreshCount
        ) {
          return prev;
        }
        return [obs, ...prev].slice(0, 14);
      });
    } catch (e) {
      setError((e as Error).message);
    }
  };

  usePolling(fetchCurrent, 1500);

  const publish = async () => {
    const ttlNum = Number(ttl);
    if (!Number.isFinite(ttlNum) || ttlNum < 5 || ttlNum > 3600) {
      toast.error("cacheTtlSeconds 需在 5 ~ 3600 之间");
      return;
    }
    setPublishing(true);
    try {
      await api.post("/api/config/publish", { greeting, l1Enabled, cacheTtlSeconds: ttlNum });
      toast.success("已写入 Nacos，等待各实例收到推送并刷新 @RefreshScope Bean");
      await fetchCurrent();
      setTimeout(() => void fetchCurrent(), 1000);
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setPublishing(false);
    }
  };

  const columns: Column<Observation>[] = [
    { key: "at", title: "观察时间", render: (row) => <span className={ui.mono}>{row.at}</span> },
    {
      key: "port",
      title: "响应实例",
      render: (row) => (
        <Tag tone={row.port === 18001 ? "accent" : "ok"} dot>
          {row.port}
        </Tag>
      ),
    },
    { key: "greeting", title: "greeting", render: (row) => row.greeting },
    { key: "l1", title: "L1 缓存", render: (row) => row.l1 },
    { key: "ttl", title: "TTL(s)", render: (row) => row.ttl },
    { key: "refreshCount", title: "实例刷新次数", render: (row) => row.refreshCount },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        Nacos 配置中心保存 <code>lab-service.properties</code>（DEFAULT_GROUP）。lab-service 通过
        <code> spring.config.import=nacos:...</code> 拉取并监听这份配置；任何实例或控制台改动后，Nacos 推送变更 → Spring
        Cloud 发布 RefreshEvent → <code>@RefreshScope</code> 标记的 DynamicConfig Bean
        被销毁，下次访问按新配置重建，无需重启。
      </Callout>

      {error && (
        <Callout tone="warn" title="请求失败：">
          {error}
        </Callout>
      )}

      <div className={styles.split}>
        <Card title="发布配置到 Nacos" subtitle="写入的是 properties 文本，三行对应 DynamicConfig 的三个 @Value">
          <div className={styles.formGrid}>
            <div className={ui.field} style={{ gridColumn: "span 2" }}>
              <label className={ui.label} htmlFor="cfg-greeting">
                lab.dynamic.greeting
              </label>
              <input
                id="cfg-greeting"
                className={ui.input}
                value={greeting}
                onChange={(e) => setGreeting(e.target.value)}
                placeholder="问候语"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="cfg-ttl">
                lab.dynamic.cache-ttl-seconds
              </label>
              <input
                id="cfg-ttl"
                className={ui.input}
                value={ttl}
                onChange={(e) => setTtl(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>lab.dynamic.l1-enabled</span>
              <label className={ui.check} style={{ height: 34 }}>
                <input type="checkbox" checked={l1Enabled} onChange={(e) => setL1Enabled(e.target.checked)} />
                {l1Enabled ? "启用本地 L1 缓存" : "关闭本地 L1 缓存（只看 Redis L2）"}
              </label>
            </div>
          </div>

          <div className={ui.row} style={{ marginTop: 12 }}>
            <Button variant="primary" onClick={() => void publish()} disabled={publishing}>
              {publishing ? "发布中…" : "发布并观察热更新"}
            </Button>
            <span className={ui.small + " " + ui.muted}>
              {data ? "dataId=" + data.dataId + " · group=" + data.group : ""}
            </span>
          </div>

          <div style={{ height: 12 }} />
          <Callout tone="warn" title="联动实验：">
            把 <code>l1-enabled</code> 关掉并发布后，去「多级缓存与热点 Key」页面查询同一个商品，会看到 source 不再出现
            L1；再打开后重新微调，观察两个实例的 Refresh 次数变化。
          </Callout>
        </Card>

        <Card
          title="实例实时观察（每 1.5 秒轮询）"
          subtitle="直接读 @RefreshScope 代理 Bean 的当前值；刷新计数来自 EnvironmentChangeEvent 监听"
          actions={data ? <Tag tone="accent">响应实例 {data.instancePort}</Tag> : null}
        >
          {data ? (
            <>
              <div className={ui.grid3}>
                <div className={ui.stat}>
                  <div className={ui.statLabel}>greeting</div>
                  <div style={{ fontSize: 15, fontWeight: 600, marginTop: 4 }}>{data.config.greeting}</div>
                </div>
                <div className={ui.stat}>
                  <div className={ui.statLabel}>l1Enabled / ttl</div>
                  <div style={{ fontSize: 16, fontWeight: 600, marginTop: 4 }}>
                    {data.config.l1Enabled ? "true" : "false"} / {data.config.cacheTtlSeconds}s
                  </div>
                </div>
                <div className={ui.stat}>
                  <div className={ui.statLabel}>该实例刷新次数</div>
                  <div className={ui.statValue}>{data.refresh.count}</div>
                  <div className={ui.statHint}>最近：{formatTime(data.refresh.lastRefreshAt)}</div>
                </div>
              </div>

              <div style={{ height: 12 }} />
              <div className={ui.label} style={{ marginBottom: 4 }}>
                最近一次刷新的变更 key
              </div>
              <div className={styles.chips}>
                {data.refresh.lastChangedKeys.length === 0 && <Tag>暂无</Tag>}
                {data.refresh.lastChangedKeys.map((k) => (
                  <Tag key={k} tone="accent">
                    {k}
                  </Tag>
                ))}
              </div>

              <div style={{ height: 12 }} />
              <div className={ui.label} style={{ marginBottom: 4 }}>
                Nacos 中的 rawContent
              </div>
              <pre className={ui.codeBlock}>{data.rawContent || "(空)"}</pre>
            </>
          ) : (
            <div className={ui.empty}>加载中…</div>
          )}
        </Card>
      </div>

      <Card
        title="实例观察历史"
        subtitle="网关轮询两个 lab-service 实例，历史里会交替看到 18001 / 18004；发布后两个实例的刷新次数会依次 +1"
      >
        <div className={styles.history}>
          <DataTable columns={columns} rows={history} rowKey={(row) => row.key} empty="等待轮询结果" />
        </div>
      </Card>
    </div>
  );
}
