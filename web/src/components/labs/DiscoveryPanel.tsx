import { useState } from "react";
import { api } from "../../api/http";
import { usePolling } from "../../utils/usePolling";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface InstanceView {
  instanceId: string;
  serviceId: string;
  host: string;
  port: number;
  uri: string;
  healthy: string;
}

interface DiscoveryResp {
  instancePort: number;
  instanceId: string;
  services: string[];
  "lab-service": InstanceView[];
  "lab-provider": InstanceView[];
}

interface FeignCall {
  round: number;
  fallback: boolean;
  port: number | null;
  instanceId: string | null;
  reason: string | null;
}

interface FeignResp {
  instancePort: number;
  times: number;
  calls: FeignCall[];
  distinctPorts: number[];
  fallbackCount: number;
}

export function DiscoveryPanel() {
  const [discovery, setDiscovery] = useState<DiscoveryResp | null>(null);
  const [feign, setFeign] = useState<FeignResp | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  usePolling(async () => {
    try {
      setDiscovery(await api.get<DiscoveryResp>("/api/discovery/instances"));
      setError("");
    } catch (e) {
      setError((e as Error).message);
    }
  }, 4000);

  const callFeign = async () => {
    setLoading(true);
    try {
      setFeign(await api.get<FeignResp>("/api/discovery/feign?times=6"));
      setError("");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const instanceColumns: Column<InstanceView>[] = [
    {
      key: "port",
      title: "端口",
      render: (row) => (
        <Tag tone="accent" dot>
          {row.port}
        </Tag>
      ),
    },
    { key: "uri", title: "URI", render: (row) => <span className={ui.mono}>{row.uri}</span> },
    { key: "instanceId", title: "instanceId", render: (row) => <span className={ui.mono}>{row.instanceId}</span> },
    { key: "serviceId", title: "serviceId", render: (row) => row.serviceId },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        lab-provider 启动后把自己的 IP:端口注册到 Nacos；lab-service 的{" "}
        <code>@FeignClient(name = &quot;lab-provider&quot;)</code> 会通过 Nacos 拿到实例列表，由 Spring Cloud
        LoadBalancer 默认的轮询策略挑选实例。开启 <code>feign.sentinel.enabled=true</code> 后，
        <code>fallbackFactory</code> 会在调用失败时返回兜底结果。
      </Callout>

      {error && (
        <Callout tone="warn" title="请求失败：">
          {error}
        </Callout>
      )}

      <div className={styles.split}>
        <Card
          title="Nacos 注册实例列表"
          subtitle="来自 /api/discovery/instances，每 4 秒刷新"
          actions={
            discovery ? (
              <Tag tone="ok" dot>
                当前实例 {discovery.instancePort}
              </Tag>
            ) : null
          }
        >
          <div className={ui.label} style={{ marginBottom: 6 }}>
            lab-service（调用方）
          </div>
          <DataTable
            columns={instanceColumns}
            rows={discovery?.["lab-service"] ?? []}
            rowKey={(row) => row.instanceId + "-" + row.port}
            empty="加载中"
          />
          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            lab-provider（被调用方）
          </div>
          <DataTable
            columns={instanceColumns}
            rows={discovery?.["lab-provider"] ?? []}
            rowKey={(row) => row.instanceId + "-" + row.port}
            empty="加载中"
          />
          <div style={{ height: 12 }} />
          <div className={ui.label} style={{ marginBottom: 4 }}>
            注册在 Nacos 的所有服务
          </div>
          <div className={styles.chips}>
            {(discovery?.services ?? []).map((s) => (
              <Tag key={s}>{s}</Tag>
            ))}
          </div>
        </Card>

        <Card
          title="OpenFeign 轮询调用"
          subtitle="在 lab-service 里连续调用 6 次 providerClient.info()"
          actions={
            <Button variant="primary" onClick={() => void callFeign()} disabled={loading}>
              {loading ? "调用中…" : "调用 Feign 6 次"}
            </Button>
          }
        >
          {feign ? (
            <>
              <div className={ui.grid3}>
                <StatCard label="调用方实例" value={feign.instancePort} />
                <StatCard label="命中的 provider 端口" value={feign.distinctPorts.join(" / ") || "-"} tone="accent" />
                <StatCard
                  label="降级次数"
                  value={feign.fallbackCount}
                  tone={feign.fallbackCount > 0 ? "danger" : "default"}
                />
              </div>
              <div style={{ height: 12 }} />
              <div className={styles.resultList}>
                {feign.calls.map((call) => (
                  <div
                    key={call.round}
                    className={
                      styles.resultRow + " " + (call.fallback ? styles.resultRowDanger : styles.resultRowAccent)
                    }
                  >
                    <span>第 {call.round} 次</span>
                    {call.fallback ? (
                      <Tag tone="danger">降级：{call.reason}</Tag>
                    ) : (
                      <Tag tone="ok" dot>
                        provider 端口 {call.port} · {call.instanceId}
                      </Tag>
                    )}
                  </div>
                ))}
              </div>
            </>
          ) : (
            <div className={ui.empty}>点击「调用 Feign 6 次」观察轮询效果</div>
          )}

          <div style={{ height: 12 }} />
          <Callout tone="info" title="试试降级：">
            把 provider 进程停掉（例如在项目目录执行{" "}
            <code>kill $(cat .data/pids/provider-18002.pid) $(cat .data/pids/provider-18003.pid)</code>
            ）后再点调用，会观察到 fallbackFactory 返回的降级结果；重启时再运行 <code>./scripts/start-backend.sh</code>
            。
          </Callout>
        </Card>
      </div>
    </div>
  );
}
