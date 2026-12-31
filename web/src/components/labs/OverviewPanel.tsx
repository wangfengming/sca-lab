import { useState } from 'react';
import { api } from '../../api/http';
import { usePolling } from '../../utils/usePolling';
import { Card } from '../common/Card';
import { Tag } from '../common/Tag';
import { Icon, type IconName } from '../icons/Icon';
import ui from '../common/ui.module.css';
import styles from './labs.module.css';

interface HealthResp {
  status: string;
  instancePort: number;
  instanceId: string;
  components: Record<string, { ok: boolean; error?: string }>;
}

interface InstanceView {
  instanceId: string;
  port: number;
  host: string;
  uri: string;
}

interface DiscoveryResp {
  instancePort: number;
  services: string[];
  'lab-service': InstanceView[];
  'lab-provider': InstanceView[];
}

interface QuickLab {
  key: IconName;
  title: string;
  desc: string;
}

const QUICK_LABS: QuickLab[] = [
  { key: 'config', title: '配置中心 Nacos', desc: '发配置 → @RefreshScope 热更新 → 两个实例都变' },
  { key: 'discovery', title: '服务发现与 Feign', desc: 'Nacos 实例列表 + OpenFeign 轮询 + 降级兜底' },
  { key: 'sentinel', title: 'Sentinel 限流熔断', desc: 'QPS 流控与慢调用熔断规则经 Nacos 下发' },
  { key: 'cache', title: '多级缓存与热点 Key', desc: 'L1/L2、缓存穿透/击穿/雪崩、Pub/Sub 失效广播' },
  { key: 'lock', title: '分布式锁', desc: '无锁丢更新 vs Redis 锁；Lua 比较 token 解锁' },
  { key: 'delay', title: '延迟队列', desc: 'ZSet 到期搬运、BRPOPLPUSH、可见性超时、死信' },
  { key: 'stream', title: 'Redis Stream', desc: '消费者组 + PENDING + XACK + 幂等' },
  { key: 'outbox', title: 'Outbox 本地消息表', desc: '业务与欠条同事务、兜底重发、消费幂等' },
  { key: 'mq', title: 'RocketMQ', desc: 'Spring Cloud Stream RocketMQ binder 收发与重试' },
  { key: 'index', title: 'MySQL 索引实验', desc: '20 万行数据 EXPLAIN：最左前缀、覆盖索引、深分页' },
];

export function OverviewPanel({ onNavigate }: { onNavigate: (key: string) => void }) {
  const [health, setHealth] = useState<HealthResp | null>(null);
  const [discovery, setDiscovery] = useState<DiscoveryResp | null>(null);
  const [error, setError] = useState('');

  usePolling(async () => {
    try {
      const [h, d] = await Promise.all([
        api.get<HealthResp>('/api/health'),
        api.get<DiscoveryResp>('/api/discovery/instances'),
      ]);
      setHealth(h);
      setDiscovery(d);
      setError('');
    } catch (e) {
      setError((e as Error).message);
    }
  }, 4000);

  return (
    <div className={styles.panel}>
      {error && <Card title="后端连接异常">{error}</Card>}

      <Card
        title="这是什么"
        subtitle="一个面向学习的 Spring Cloud Alibaba 微服务实验台：网关 + 双实例服务 + 双实例 provider，把常用的注册配置、流量治理、Redis、消息、MySQL 场景都做成了可点按钮触发的小实验。"
      >
        <div className={styles.chips}>
          <Tag tone="accent">Nacos 注册 / 配置</Tag>
          <Tag tone="accent">Spring Cloud Gateway</Tag>
          <Tag tone="accent">OpenFeign + LoadBalancer</Tag>
          <Tag tone="accent">Sentinel</Tag>
          <Tag tone="accent">Spring Cloud Stream RocketMQ</Tag>
          <Tag tone="neutral">Redis 7</Tag>
          <Tag tone="neutral">MySQL 8.4</Tag>
          <Tag tone="neutral">React 19 + Vite</Tag>
        </div>
      </Card>

      <Card title="运行拓扑" subtitle="前端 15173 → 网关 18000 → lab-service（18001 / 18004）→ lab-provider（18002 / 18003）">
        <div className={styles.flow}>
          <div className={styles.flowNode}>
            <div className={styles.flowNodeTitle}>浏览器 / React</div>
            <div className={styles.flowNodeDesc}>
              Vite dev server 15173
              <br />
              /api 代理到网关
            </div>
          </div>
          <div className={styles.flowArrow}>→</div>
          <div className={styles.flowNode + ' ' + styles.flowNodeAccent}>
            <div className={styles.flowNodeTitle}>lab-gateway :18000</div>
            <div className={styles.flowNodeDesc}>
              Spring Cloud Gateway
              <br />
              lb://lab-service · lb://lab-provider
            </div>
          </div>
          <div className={styles.flowArrow}>→</div>
          <div className={styles.flowNode}>
            <div className={styles.flowNodeTitle}>lab-service × 2</div>
            <div className={styles.flowNodeDesc}>
              18001 / 18004
              <br />
              所有实验接口 + Feign 调用方
            </div>
          </div>
          <div className={styles.flowArrow}>→</div>
          <div className={styles.flowNode}>
            <div className={styles.flowNodeTitle}>lab-provider × 2</div>
            <div className={styles.flowNodeDesc}>
              18002 / 18003
              <br />
              被 Feign 轮询调用的下游
            </div>
          </div>
        </div>

        <div style={{ height: 14 }} />

        <div className={styles.infraGrid}>
          <div className={styles.infraItem}>
            <div className={styles.infraName}>
              Nacos <Tag tone="accent">8848</Tag>
            </div>
            <div className={styles.infraDesc}>
              注册中心 + 配置中心。控制台 http://127.0.0.1:18080（匿名开放，仅本地学习）
            </div>
          </div>
          <div className={styles.infraItem}>
            <div className={styles.infraName}>
              MySQL <Tag tone="accent">13306</Tag>
            </div>
            <div className={styles.infraDesc}>库 lab，用户 lab/lab123；商品、锁计数、订单、outbox、20 万行索引实验表</div>
          </div>
          <div className={styles.infraItem}>
            <div className={styles.infraName}>
              Redis <Tag tone="accent">16379</Tag>
            </div>
            <div className={styles.infraDesc}>缓存、分布式锁、延迟队列、Stream、Pub/Sub；配置在 docker/redis/redis.conf</div>
          </div>
          <div className={styles.infraItem}>
            <div className={styles.infraName}>
              RocketMQ <Tag tone="accent">9876</Tag>
            </div>
            <div className={styles.infraDesc}>NameServer 9876 + Broker 10911（brokerIP1=127.0.0.1）</div>
          </div>
        </div>
      </Card>

      <div className={styles.split}>
        <Card
          title="当前实例状态"
          subtitle="网关按轮询转发，每次刷新可能落在不同 lab-service 实例上"
          actions={
            health ? (
              <Tag tone="ok" dot>
                {health.status} · 端口 {health.instancePort}
              </Tag>
            ) : (
              <Tag>加载中</Tag>
            )
          }
        >
          <div className={ui.grid2}>
            <div className={ui.stat}>
              <div className={ui.statLabel}>当前响应实例</div>
              <div className={ui.statValue}>{health ? health.instancePort : '-'}</div>
              <div className={ui.statHint}>instanceId {health ? health.instanceId : '-'}</div>
            </div>
            <div className={ui.stat}>
              <div className={ui.statLabel}>依赖检查</div>
              <div className={ui.row} style={{ marginTop: 6 }}>
                {health &&
                  Object.entries(health.components).map(([name, comp]) => (
                    <Tag key={name} tone={comp.ok ? 'ok' : 'danger'} dot>
                      {name} {comp.ok ? 'OK' : '异常'}
                    </Tag>
                  ))}
                {!health && <Tag>等待健康检查</Tag>}
              </div>
            </div>
          </div>

          <div style={{ height: 14 }} />

          <div className={ui.grid2}>
            <div>
              <div className={ui.label} style={{ marginBottom: 6 }}>
                lab-service 实例（Nacos 注册）
              </div>
              <div className={styles.resultList}>
                {(discovery?.['lab-service'] ?? []).map((inst) => (
                  <div key={inst.instanceId + inst.port} className={styles.resultRow}>
                    <span>
                      <span className={ui.mono}>{inst.uri}</span>
                    </span>
                    <Tag tone="ok" dot>
                      {inst.instanceId}
                    </Tag>
                  </div>
                ))}
                {!discovery && <div className={ui.empty}>加载中</div>}
              </div>
            </div>
            <div>
              <div className={ui.label} style={{ marginBottom: 6 }}>
                lab-provider 实例（Nacos 注册）
              </div>
              <div className={styles.resultList}>
                {(discovery?.['lab-provider'] ?? []).map((inst) => (
                  <div key={inst.instanceId + inst.port} className={styles.resultRow}>
                    <span>
                      <span className={ui.mono}>{inst.uri}</span>
                    </span>
                    <Tag tone="ok" dot>
                      {inst.instanceId}
                    </Tag>
                  </div>
                ))}
                {!discovery && <div className={ui.empty}>加载中</div>}
              </div>
            </div>
          </div>
        </Card>

        <Card title="快速进入实验" subtitle="每个页面上方都有说明，下方是可操作的触发按钮和实时结果">
          <div className={styles.labCards}>
            {QUICK_LABS.map((item) => (
              <button key={item.key} type="button" className={styles.labCard} onClick={() => onNavigate(item.key)}>
                <div className={styles.labCardHead}>
                  <Icon name={item.key} size={16} />
                  <span>{item.title}</span>
                </div>
                <div className={styles.labCardDesc}>{item.desc}</div>
              </button>
            ))}
          </div>
        </Card>
      </div>
    </div>
  );
}
