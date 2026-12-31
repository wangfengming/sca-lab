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

interface SentMsg {
  id: string;
  content: string;
  failOnce: boolean;
  sentAt: number;
  fromPort: number;
  elapsedMs?: number;
}

interface ReceivedMsg {
  id: string;
  content: string;
  failOnce: boolean;
  consumerPort: number;
  receivedAt: number;
  status: string;
}

interface MqState {
  instancePort: number;
  sent: SentMsg[];
  received: ReceivedMsg[];
  receivedCount: number;
}

export function RocketMqPanel() {
  const [state, setState] = useState<MqState | null>(null);
  const [content, setContent] = useState("rocketmq-hello");
  const [failOnce, setFailOnce] = useState(false);
  const [busy, setBusy] = useState(false);

  const refresh = async () => {
    try {
      setState(await api.get<MqState>("/api/mq/state"));
    } catch {
      // 下一轮重试
    }
  };

  usePolling(refresh, 2000);

  const send = async (fail: boolean) => {
    setBusy(true);
    try {
      const resp = await api.post<{ id: string; elapsedMs: number }>("/api/mq/send", { content, failOnce: fail });
      toast.success("已发送到 RocketMQ，id=" + resp.id + "，耗时 " + formatMs(resp.elapsedMs));
      await refresh();
      if (fail) {
        setTimeout(() => void refresh(), 12000);
      }
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const reset = async () => {
    try {
      await api.post("/api/mq/reset");
      toast.info("MQ 日志已清空");
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const sentColumns: Column<SentMsg>[] = [
    { key: "id", title: "消息 id", render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: "content", title: "内容", render: (row) => row.content },
    {
      key: "failOnce",
      title: "failOnce",
      render: (row) => (row.failOnce ? <Tag tone="warn">true</Tag> : <Tag>false</Tag>),
    },
    { key: "port", title: "发送实例", render: (row) => row.fromPort },
    { key: "elapsed", title: "发送耗时", render: (row) => formatMs(row.elapsedMs) },
  ];

  const receivedColumns: Column<ReceivedMsg>[] = [
    { key: "id", title: "消息 id", render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: "content", title: "内容", render: (row) => row.content },
    {
      key: "status",
      title: "消费结果",
      render: (row) => <Tag tone={row.status.startsWith("RECEIVED") ? "ok" : "warn"}>{row.status}</Tag>,
    },
    { key: "port", title: "消费实例", render: (row) => row.consumerPort },
    { key: "at", title: "时间", render: (row) => <span className={ui.mono}>{formatTime(row.receivedAt)}</span> },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        使用 Spring Cloud Stream 函数式绑定 + RocketMQ binder：
        <code>StreamBridge.send(&quot;labMqOut-0&quot;, json)</code> 往 topic <code>lab-mq-topic</code> 发送（默认等待
        broker 确认）；消费端 bean <code>labMqIn</code> 监听同 topic、消费组 <code>lab-mq-consumer-group</code>，两个
        lab-service 实例在同一消费组里竞争消费。消费方法抛异常时返回错误，RocketMQ 会按延迟级别（约 10 秒后）重投。
      </Callout>

      <div className={styles.split}>
        <Card title="发送消息（StreamBridge）" subtitle="目的地 lab-mq-topic · 生产者组 lab-mq-producer-group">
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="mq-content">
                消息内容
              </label>
              <input
                id="mq-content"
                className={ui.input}
                value={content}
                onChange={(e) => setContent(e.target.value)}
              />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>选项</span>
              <label className={ui.check} style={{ height: 34 }}>
                <input type="checkbox" checked={failOnce} onChange={(e) => setFailOnce(e.target.checked)} />
                模拟消费失败一次（等 broker 自动重投）
              </label>
            </div>
          </div>
          <div className={ui.row} style={{ marginTop: 12 }}>
            <Button variant="primary" onClick={() => void send(failOnce)} disabled={busy}>
              发送消息
            </Button>
            <Button onClick={() => void send(true)} disabled={busy}>
              发送会失败一次的消息
            </Button>
            <Button variant="ghost" onClick={() => void reset()}>
              清空日志
            </Button>
          </div>
          <div style={{ height: 14 }} />
          <div className={ui.grid3}>
            <StatCard label="已发送（当前实例显示）" value={state?.sent.length ?? 0} />
            <StatCard label="消费成功累计" value={state?.receivedCount ?? 0} tone="accent" />
            <StatCard label="当前响应实例" value={state?.instancePort ?? "-"} />
          </div>
          <div style={{ height: 12 }} />
          <Callout tone="warn" title="失败重试：">
            勾选「模拟消费失败一次」后发送，received 列表会先出现一条 <code>FAILED_ONCE</code>，消费方法抛出异常；约 10
            秒后 RocketMQ 自动重投，同一条消息第二次被处理（fail 标记已在 Redis 里），出现 <code>RECEIVED</code> 且
            receivedCount +1。请保持页面打开，面板每 2 秒轮询。
          </Callout>
        </Card>

        <Card title="发送与消费日志" subtitle="状态存在 Redis 列表，由当前响应实例返回">
          <div className={ui.label} style={{ marginBottom: 6 }}>
            发送记录（最近 30 条）
          </div>
          <div className={styles.history}>
            <DataTable columns={sentColumns} rows={state?.sent ?? []} rowKey={(row) => row.id} empty="还没有发送记录" />
          </div>
          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            消费记录（最近 30 条）
          </div>
          <div className={styles.history}>
            <DataTable
              columns={receivedColumns}
              rows={state?.received ?? []}
              rowKey={(row) => row.id + row.receivedAt}
              empty="还没有消费记录"
            />
          </div>
        </Card>
      </div>
    </div>
  );
}
