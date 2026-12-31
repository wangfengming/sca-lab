import { useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatMs } from "../../utils/format";
import { usePolling } from "../../utils/usePolling";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface Item {
  id: number;
  name: string;
  price: number | string;
  stock: number;
}

interface ItemsResp {
  items: Item[];
  instancePort: number;
}

interface QueryResp {
  id: number;
  item: Item | null;
  source: string;
  elapsedMs: number;
  instancePort: number;
  l1Enabled: boolean;
  ttlSeconds: number;
}

interface StatsResp {
  l1Hit: number;
  l2Hit: number;
  dbHit: number;
  nullHit: number;
  invalidationPublish: number;
  invalidationReceived: number;
  instancePort: number;
  l1Enabled: boolean;
  l1EstimatedSize: number;
}

interface QueryHistoryRow extends QueryResp {
  key: string;
  at: string;
}

interface HotResult {
  strategy: string;
  threads: number;
  dbDelayMs: number;
  logicalTtlMs: number;
  itemId: number;
  dbRebuildCount: number;
  staleReturns: number;
  sourceCounts: Record<string, number>;
  maxRequestElapsedMs: number;
  wallElapsedMs: number;
  freshAfterWait: boolean;
  waitPollMs: number;
  results: { source: string; elapsedMs: number }[];
  instancePort: number;
}

const SOURCE_TONE: Record<string, "accent" | "ok" | "warn" | "danger" | "neutral"> = {
  L1: "ok",
  L2: "accent",
  DB: "warn",
  DB_NULL: "neutral",
  L1_NULL: "neutral",
  L2_NULL: "neutral",
  BYPASS_DB: "warn",
  BYPASS_DB_NULL: "neutral",
};

export function CachePanel() {
  const [items, setItems] = useState<Item[]>([]);
  const [queryId, setQueryId] = useState("3");
  const [history, setHistory] = useState<QueryHistoryRow[]>([]);
  const [stats, setStats] = useState<StatsResp | null>(null);

  const [editId, setEditId] = useState("3");
  const [editName, setEditName] = useState("实验商品-3");
  const [editPrice, setEditPrice] = useState("29.70");
  const [editStock, setEditStock] = useState("103");

  const [strategy, setStrategy] = useState<"naive" | "mutex" | "logical">("mutex");
  const [hotItemId, setHotItemId] = useState("1");
  const [threads, setThreads] = useState("12");
  const [dbDelayMs, setDbDelayMs] = useState("200");
  const [logicalTtlMs, setLogicalTtlMs] = useState("1500");
  const [hotResult, setHotResult] = useState<HotResult | null>(null);
  const [hotBusy, setHotBusy] = useState(false);

  const fetchItems = async () => {
    try {
      const resp = await api.get<ItemsResp>("/api/cache/items");
      setItems(resp.items);
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const fetchStats = async () => {
    try {
      setStats(await api.get<StatsResp>("/api/cache/stats"));
    } catch {
      // 轮询失败下一轮自然重试
    }
  };

  usePolling(async () => {
    await fetchStats();
    if (items.length === 0) {
      await fetchItems();
    }
  }, 2500);

  const queryItem = async (useCache: boolean, idOverride?: string) => {
    const id = idOverride ?? queryId;
    try {
      const resp = await api.get<QueryResp>("/api/cache/item/" + encodeURIComponent(id) + "?useCache=" + useCache);
      const row: QueryHistoryRow = {
        ...resp,
        key: String(Date.now()) + "-" + Math.random(),
        at: new Date().toLocaleTimeString("zh-CN"),
      };
      setHistory((prev) => [row, ...prev].slice(0, 14));
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const evict = async () => {
    try {
      await api.del("/api/cache/item/" + encodeURIComponent(queryId));
      toast.info("已删除 L2 并广播各实例失效 L1（key = 商品 " + queryId + "）");
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const updateItem = async () => {
    try {
      const resp = await api.put<{ updated: boolean; instancePort: number }>(
        "/api/cache/item/" + encodeURIComponent(editId),
        {
          name: editName,
          price: editPrice,
          stock: editStock,
        },
      );
      toast.success("更新成功（实例 " + resp.instancePort + "）：已删 L2 + 清本地 L1 + 通过 Pub/Sub 通知其它实例清 L1");
      await fetchItems();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const resetStats = async () => {
    try {
      setStats(await api.post<StatsResp>("/api/cache/stats/reset"));
      toast.info("已重置当前实例的统计计数");
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const runHot = async () => {
    setHotBusy(true);
    try {
      const resp = await api.post<HotResult>("/api/cache/hot", {
        itemId: Number(hotItemId),
        strategy,
        threads: Number(threads),
        dbDelayMs: Number(dbDelayMs),
        logicalTtlMs: Number(logicalTtlMs),
      });
      setHotResult(resp);
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setHotBusy(false);
    }
  };

  const itemColumns: Column<Item>[] = [
    { key: "id", title: "id", render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: "name", title: "名称", render: (row) => row.name },
    { key: "price", title: "价格", render: (row) => row.price },
    { key: "stock", title: "库存", render: (row) => row.stock },
    {
      key: "actions",
      title: "操作",
      render: (row) => (
        <div className={ui.row}>
          <Button
            size="sm"
            variant="primary"
            onClick={() => {
              setQueryId(String(row.id));
              void queryItem(true, String(row.id));
            }}
          >
            查
          </Button>
          <Button
            size="sm"
            onClick={() => {
              setEditId(String(row.id));
              setEditName(row.name);
              setEditPrice(String(row.price));
              setEditStock(String(row.stock));
            }}
          >
            带出编辑
          </Button>
        </div>
      ),
    },
  ];

  const historyColumns: Column<QueryHistoryRow>[] = [
    { key: "at", title: "时间", render: (row) => <span className={ui.mono}>{row.at}</span> },
    { key: "id", title: "id", render: (row) => row.id },
    {
      key: "source",
      title: "来源",
      render: (row) => (
        <Tag tone={SOURCE_TONE[row.source] ?? "neutral"} dot>
          {row.source}
        </Tag>
      ),
    },
    { key: "item", title: "数据", render: (row) => (row.item ? row.item.name : "空值缓存（商品不存在）") },
    { key: "port", title: "实例", render: (row) => row.instancePort },
    { key: "elapsed", title: "耗时", render: (row) => formatMs(row.elapsedMs) },
  ];

  const strategyHint =
    strategy === "naive"
      ? "普通 cache-aside：热点 key 失效瞬间，N 个请求都未命中且同时回源数据库，DB QPS 被打满。"
      : strategy === "mutex"
        ? "互斥重建：SET NX 抢锁，只有 1 个请求查库并回填缓存，其余请求等锁后读缓存。DB 只承受 1 次回源，代价是其余请求需要等待。"
        : "逻辑过期：缓存存 expireAt 且不设 Redis 过期时间；所有请求先拿到旧值（STALE，不阻塞），抢到重建锁的唯一线程后台异步刷新。体验好，但会短暂读到旧数据。";

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        标准 Cache-Aside 读路径：L1 Caffeine（单实例短 TTL）→ L2 Redis（共享，TTL 带 ±20% 随机抖动防雪崩）→
        MySQL。更新数据时先写库，再删 L2，再删本机 L1，并通过 Redis Pub/Sub 通知其他实例删除各自的
        L1。空值缓存防穿透；热点 key 提供 naive / mutex / logical 三种对比策略。
      </Callout>

      <div className={styles.split}>
        <Card title="多级缓存查询 / 更新 / 失效" subtitle="顶部统计每 2.5 秒轮询一次当前响应实例的计数">
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="cache-id">
                商品 id
              </label>
              <input
                id="cache-id"
                className={ui.input}
                value={queryId}
                onChange={(e) => setQueryId(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>操作</span>
              <div className={ui.row}>
                <Button variant="primary" onClick={() => void queryItem(true)}>
                  查询（走缓存）
                </Button>
                <Button onClick={() => void queryItem(false)}>绕过缓存查库</Button>
                <Button variant="ghost" onClick={() => void evict()}>
                  失效缓存
                </Button>
              </div>
            </div>
          </div>

          <div style={{ height: 12 }} />
          <div className={ui.grid3}>
            <StatCard label="L1 命中" value={stats?.l1Hit ?? "-"} hint={"实例 " + (stats?.instancePort ?? "-")} />
            <StatCard label="L2 命中" value={stats?.l2Hit ?? "-"} />
            <StatCard label="DB 回源" value={stats?.dbHit ?? "-"} tone="accent" />
            <StatCard label="空值命中" value={stats?.nullHit ?? "-"} />
            <StatCard
              label="失效发布 / 接收"
              value={(stats?.invalidationPublish ?? 0) + " / " + (stats?.invalidationReceived ?? 0)}
            />
            <StatCard
              label="L1 开关"
              value={stats?.l1Enabled ? "开" : "关"}
              hint={"L1 本地条目 " + (stats?.l1EstimatedSize ?? 0)}
            />
          </div>
          <div className={ui.row} style={{ marginTop: 8 }}>
            <Button size="sm" onClick={() => void resetStats()}>
              重置统计
            </Button>
            <Button size="sm" variant="ghost" onClick={() => void fetchStats()}>
              立即刷新
            </Button>
            <span className={ui.small + " " + ui.muted}>
              提示：id 填 9999 试空值缓存（连查两次看 DB_NULL → L*_NULL）
            </span>
          </div>

          <div style={{ height: 12 }} />
          <div className={ui.label} style={{ marginBottom: 4 }}>
            更新商品（写库 + 失效 L2 + Pub/Sub 清所有实例的 L1）
          </div>
          <div className={styles.formGridWide}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="edit-id">
                id
              </label>
              <input
                id="edit-id"
                className={ui.input}
                value={editId}
                onChange={(e) => setEditId(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="edit-name">
                名称
              </label>
              <input
                id="edit-name"
                className={ui.input}
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="edit-price">
                价格
              </label>
              <input
                id="edit-price"
                className={ui.input}
                value={editPrice}
                onChange={(e) => setEditPrice(e.target.value)}
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="edit-stock">
                库存
              </label>
              <input
                id="edit-stock"
                className={ui.input}
                value={editStock}
                onChange={(e) => setEditStock(e.target.value)}
                inputMode="numeric"
              />
            </div>
          </div>
          <div className={ui.row} style={{ marginTop: 10 }}>
            <Button variant="primary" onClick={() => void updateItem()}>
              更新商品并广播失效
            </Button>
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 4 }}>
            查询记录（看 source 与实例端口交替）
          </div>
          <div className={styles.history}>
            <DataTable columns={historyColumns} rows={history} rowKey={(row) => row.key} empty="还没有查询记录" />
          </div>
        </Card>

        <Card title="商品表" subtitle="MySQL lab_item（点「查」会走缓存查询；带出编辑可修改上面的表单）">
          <DataTable columns={itemColumns} rows={items} rowKey={(row) => row.id} empty="加载中…" />
          <div style={{ height: 12 }} />
          <Callout tone="info" title="读路径怎么观察：">
            浏览器经网关轮询两个 lab-service 实例（18001 / 18004）。同一 key 第一次查询通常 DB（某实例回源并写
            L2），下一次落到另一实例可能是 L2 命中并回填它的 L1，再交替查询就会看到 L1 命中。开启/关闭
            L1（配置中心页）可对比效果。
          </Callout>
        </Card>
      </div>

      <Card title="缓存击穿（热点 key）三种策略对比" subtitle="同时清空热点缓存并让 N 个线程并发的去读同一个热点商品">
        <div className={styles.controlBar}>
          <div className={ui.row}>
            <span className={ui.label}>策略</span>
            <div className={styles.pillGroup}>
              {(["naive", "mutex", "logical"] as const).map((s) => (
                <button
                  key={s}
                  type="button"
                  className={styles.pillOption + (strategy === s ? " " + styles.pillActive : "")}
                  onClick={() => setStrategy(s)}
                >
                  {s === "naive" ? "naive 不处理" : s === "mutex" ? "mutex 互斥锁" : "logical 逻辑过期"}
                </button>
              ))}
            </div>
          </div>
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="hot-id">
                热点商品 id
              </label>
              <input
                id="hot-id"
                className={ui.input}
                value={hotItemId}
                onChange={(e) => setHotItemId(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="hot-threads">
                并发线程数
              </label>
              <input
                id="hot-threads"
                className={ui.input}
                value={threads}
                onChange={(e) => setThreads(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="hot-delay">
                模拟查库耗时 (ms)
              </label>
              <input
                id="hot-delay"
                className={ui.input}
                value={dbDelayMs}
                onChange={(e) => setDbDelayMs(e.target.value)}
                inputMode="numeric"
              />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="hot-ttl">
                逻辑过期时间 (ms)
              </label>
              <input
                id="hot-ttl"
                className={ui.input}
                value={logicalTtlMs}
                onChange={(e) => setLogicalTtlMs(e.target.value)}
                inputMode="numeric"
              />
            </div>
          </div>
          <div className={ui.row}>
            <Button variant="primary" onClick={() => void runHot()} disabled={hotBusy}>
              {hotBusy ? "执行中…" : "开始击穿实验"}
            </Button>
            <span className={ui.small + " " + ui.muted}>{strategyHint}</span>
          </div>
        </div>

        {hotResult && (
          <>
            <div style={{ height: 12 }} />
            <div className={ui.grid4}>
              <StatCard
                label="DB 回源次数"
                value={hotResult.dbRebuildCount}
                tone={hotResult.dbRebuildCount <= 1 ? "accent" : "danger"}
                hint={"线程数 " + hotResult.threads}
              />
              <StatCard
                label="最大请求耗时"
                value={formatMs(hotResult.maxRequestElapsedMs)}
                hint={"总耗时 " + formatMs(hotResult.wallElapsedMs)}
              />
              <StatCard
                label="旧值返回次数"
                value={hotResult.staleReturns}
                hint={
                  hotResult.strategy === "logical"
                    ? hotResult.freshAfterWait
                      ? "后台已刷新完成"
                      : "等待刷新超时"
                    : "-"
                }
              />
              <StatCard label="执行实例" value={hotResult.instancePort} hint={"waitPollMs " + hotResult.waitPollMs} />
            </div>
            <div style={{ height: 10 }} />
            <div className={styles.chips}>
              {Object.entries(hotResult.sourceCounts).map(([source, count]) => (
                <Tag key={source} tone={SOURCE_TONE[source] ?? "accent"}>
                  {source} × {count}
                </Tag>
              ))}
            </div>
            <div style={{ height: 10 }} />
            <div className={styles.resultList}>
              {hotResult.results.map((r, i) => (
                <div key={i} className={styles.resultRow}>
                  <span>请求 #{i + 1}</span>
                  <span>
                    <Tag tone={r.source === "DB_REBUILD" ? "warn" : r.source === "STALE" ? "neutral" : "accent"}>
                      {r.source}
                    </Tag>{" "}
                    <span className={ui.small + " " + ui.muted}>{formatMs(r.elapsedMs)}</span>
                  </span>
                </div>
              ))}
            </div>
          </>
        )}
      </Card>
    </div>
  );
}
