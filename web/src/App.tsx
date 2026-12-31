import { useEffect, useState } from "react";
import classNames from "classnames";
import styles from "./App.module.css";
import { Icon, type IconName } from "./components/icons/Icon";
import { Toaster } from "./components/common/Toaster";
import { OverviewPanel } from "./components/labs/OverviewPanel";
import { ConfigPanel } from "./components/labs/ConfigPanel";
import { DiscoveryPanel } from "./components/labs/DiscoveryPanel";
import { SentinelPanel } from "./components/labs/SentinelPanel";
import { CachePanel } from "./components/labs/CachePanel";
import { LockPanel } from "./components/labs/LockPanel";
import { DelayPanel } from "./components/labs/DelayPanel";
import { OutboxPanel } from "./components/labs/OutboxPanel";
import { RocketMqPanel } from "./components/labs/RocketMqPanel";
import { IndexPanel } from "./components/labs/IndexPanel";

type LabKey = "overview" | "config" | "discovery" | "sentinel" | "cache" | "lock" | "delay" | "outbox" | "mq" | "index";

interface LabDef {
  key: LabKey;
  label: string;
  icon: IconName;
  group: string;
  tagline: string;
}

const LABS: LabDef[] = [
  { key: "overview", label: "总览", icon: "overview", group: "开始", tagline: "系统拓扑、基础设施与运行状态" },
  {
    key: "config",
    label: "配置中心 Nacos",
    icon: "config",
    group: "微服务基础",
    tagline: "Nacos 配置 + @RefreshScope 热更新，多实例广播生效",
  },
  {
    key: "discovery",
    label: "服务发现与 Feign",
    icon: "discovery",
    group: "微服务基础",
    tagline: "Nacos 注册发现 + LoadBalancer 轮询 + OpenFeign 降级",
  },
  {
    key: "sentinel",
    label: "Sentinel 限流熔断",
    icon: "sentinel",
    group: "流量治理",
    tagline: "QPS 限流与慢调用熔断，规则经 Nacos 同步到所有实例",
  },
  {
    key: "cache",
    label: "多级缓存与热点 Key",
    icon: "cache",
    group: "Redis 场景",
    tagline: "L1/L2 缓存、穿透/击穿/雪崩，以及 Pub/Sub 失效广播",
  },
  {
    key: "lock",
    label: "分布式锁",
    icon: "lock",
    group: "Redis 场景",
    tagline: "SET NX PX + Lua 比较 token 解锁；并发自增对比实验",
  },
  {
    key: "delay",
    label: "延迟队列",
    icon: "delay",
    group: "Redis 场景",
    tagline: "ZSet 定时 + Lua 原子搬运 + BRPOPLPUSH 可靠消费 + 死信",
  },
  {
    key: "outbox",
    label: "Outbox 本地消息表",
    icon: "outbox",
    group: "消息与一致性",
    tagline: "业务与欠条同事务，兜底重发，消费端唯一键幂等",
  },
  {
    key: "mq",
    label: "RocketMQ",
    icon: "mq",
    group: "消息与一致性",
    tagline: "Spring Cloud Stream + RocketMQ binder 发送、消费与重试",
  },
  {
    key: "index",
    label: "MySQL 索引实验",
    icon: "index",
    group: "数据库",
    tagline: "100 万行数据上的 EXPLAIN：最左前缀、覆盖索引、前缀索引、深分页",
  },
];

const GROUPS = ["开始", "微服务基础", "流量治理", "Redis 场景", "消息与一致性", "数据库"];

function readHash(): LabKey {
  const hash = window.location.hash.replace("#", "");
  return LABS.some((l) => l.key === hash) ? (hash as LabKey) : "overview";
}

function setHash(key: string): void {
  window.location.hash = key;
}

export default function App() {
  const [active, setActive] = useState<LabKey>(readHash());

  useEffect(() => {
    const onHash = () => setActive(readHash());
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  const navigate = (key: string) => {
    setHash(key);
    setActive(key as LabKey);
  };

  const lab = LABS.find((l) => l.key === active) ?? LABS[0];

  return (
    <div className={styles.shell}>
      <aside className={styles.sidebar}>
        <div className={styles.brand}>
          <div className={styles.brandMark}>S</div>
          <div>
            <div className={styles.brandName}>SCA Lab</div>
            <div className={styles.brandSub}>Spring Cloud Alibaba 实验台</div>
          </div>
        </div>
        <nav className={styles.nav} aria-label="实验导航">
          {GROUPS.map((group) => (
            <div key={group}>
              <div className={styles.navGroup}>{group}</div>
              {LABS.filter((l) => l.group === group).map((item) => (
                <button
                  key={item.key}
                  type="button"
                  className={classNames(styles.navItem, item.key === active && styles.navActive)}
                  onClick={() => navigate(item.key)}
                >
                  <Icon name={item.icon} size={16} />
                  <span>{item.label}</span>
                </button>
              ))}
            </div>
          ))}
        </nav>
        <div className={styles.sideFoot}>
          学习用实验台，不连接生产
          <br />
          网关 18000 · 服务 18001 / 18004
        </div>
      </aside>
      <main className={styles.main}>
        <header className={styles.header}>
          <div>
            <div className={styles.kicker}>{lab.group}</div>
            <h1 className={styles.title}>{lab.label}</h1>
            <p className={styles.tagline}>{lab.tagline}</p>
          </div>
          <div className={styles.headerMeta}>
            <span className={styles.metaItem}>
              Gateway <b>18000</b>
            </span>
            <span className={styles.metaItem}>
              Nacos <b>8848</b>
            </span>
            <span className={styles.metaItem}>
              <a href="http://127.0.0.1:18080" target="_blank" rel="noreferrer">
                Nacos 控制台 ↗
              </a>
            </span>
          </div>
        </header>
        <div className={styles.content}>
          {active === "overview" && <OverviewPanel onNavigate={navigate} />}
          {active === "config" && <ConfigPanel />}
          {active === "discovery" && <DiscoveryPanel />}
          {active === "sentinel" && <SentinelPanel />}
          {active === "cache" && <CachePanel />}
          {active === "lock" && <LockPanel />}
          {active === "delay" && <DelayPanel />}
          {active === "outbox" && <OutboxPanel />}
          {active === "mq" && <RocketMqPanel />}
          {active === "index" && <IndexPanel />}
        </div>
      </main>
      <Toaster />
    </div>
  );
}
