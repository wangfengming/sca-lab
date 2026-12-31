import { useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatTime } from "../../utils/format";
import { usePolling } from "../../utils/usePolling";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface OrderRow {
  id: number;
  biz_id: string;
  amount: number | string;
  status: string;
  created_at: string;
  updated_at: string;
}

interface OutboxRow {
  id: number;
  event_id: string;
  topic: string;
  status: string;
  attempts: number;
  created_at: string;
  sent_at: string | null;
}

interface EventRow {
  id: number;
  event_id: string;
  biz_id: string;
  amount: number | string;
  processed_at: string;
}

interface ConsumeRow {
  id: number;
  event_id: string;
  consumer: string;
  status: string;
  consumed_at: string;
}

interface OutboxState {
  instancePort: number;
  orders: OrderRow[];
  outboxes: OutboxRow[];
  events: EventRow[];
  consumeLogs: ConsumeRow[];
  duplicateSkipped: number;
  pendingOutboxCount: number;
}

export function OutboxPanel() {
  const [state, setState] = useState<OutboxState | null>(null);
  const [bizId, setBizId] = useState("order-001");
  const [amount, setAmount] = useState("88.00");
  const [simulateFail, setSimulateFail] = useState(false);
  const [busy, setBusy] = useState(false);

  const refresh = async () => {
    try {
      setState(await api.get<OutboxState>("/api/outbox/state"));
    } catch {
      // 下一轮重试
    }
  };

  usePolling(refresh, 1500);

  const createOrder = async (simulate?: boolean) => {
    setBusy(true);
    try {
      const resp = await api.post<{
        duplicateRequest: boolean;
        eventId?: string;
        instancePort: number;
        message: string;
      }>("/api/outbox/orders", {
        bizId,
        amount,
        simulateSendFail: simulate ?? simulateFail,
      });
      toast.success("实例 " + resp.instancePort + "：" + resp.message);
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const redeliver = async (id: number) => {
    try {
      const resp = await api.post<{ eventId: string; instancePort: number }>("/api/outbox/" + id + "/redeliver");
      toast.info("已重复投递 " + resp.eventId + "，观察事件表是否不会重复");
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const reset = async () => {
    try {
      await api.post("/api/outbox/reset");
      toast.info("outbox 实验数据已清空");
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const orderColumns: Column<OrderRow>[] = [
    { key: "biz", title: "biz_id", render: (row) => <span className={ui.mono}>{row.biz_id}</span> },
    { key: "amount", title: "金额", render: (row) => row.amount },
    {
      key: "status",
      title: "订单状态",
      render: (row) => (
        <Tag tone={row.status === "PAID" ? "ok" : "accent"} dot>
          {row.status}
        </Tag>
      ),
    },
    {
      key: "created",
      title: "创建时间",
      render: (row) => <span className={ui.mono}>{formatTime(row.created_at)}</span>,
    },
  ];

  const outboxColumns: Column<OutboxRow>[] = [
    { key: "event", title: "event_id", render: (row) => <span className={ui.mono}>{row.event_id}</span> },
    {
      key: "status",
      title: "状态",
      render: (row) => (
        <Tag tone={row.status === "SENT" ? "ok" : "warn"} dot>
          {row.status}
        </Tag>
      ),
    },
    { key: "attempts", title: "尝试次数", render: (row) => row.attempts },
    {
      key: "created",
      title: "创建时间",
      render: (row) => <span className={ui.mono}>{formatTime(row.created_at)}</span>,
    },
    {
      key: "actions",
      title: "操作",
      render: (row) => (
        <Button size="sm" onClick={() => void redeliver(row.id)}>
          重复投递
        </Button>
      ),
    },
  ];

  const eventColumns: Column<EventRow>[] = [
    { key: "event", title: "event_id", render: (row) => <span className={ui.mono}>{row.event_id}</span> },
    { key: "biz", title: "biz_id", render: (row) => <span className={ui.mono}>{row.biz_id}</span> },
    { key: "amount", title: "金额", render: (row) => row.amount },
    { key: "at", title: "处理时间", render: (row) => <span className={ui.mono}>{formatTime(row.processed_at)}</span> },
  ];

  const consumeColumns: Column<ConsumeRow>[] = [
    { key: "event", title: "event_id", render: (row) => <span className={ui.mono}>{row.event_id}</span> },
    { key: "consumer", title: "消费者", render: (row) => <span className={ui.mono}>{row.consumer}</span> },
    {
      key: "status",
      title: "状态",
      render: (row) => <Tag tone="ok">{row.status}</Tag>,
    },
    { key: "at", title: "消费时间", render: (row) => <span className={ui.mono}>{formatTime(row.consumed_at)}</span> },
  ];

  return (
    <div className={styles.panel}>
      <Callout title="原理（本地消息表 / Transactional Outbox）：">
        ① 同一个本地事务里写业务表 <code>lab_order</code> + 写欠条 <code>lab_outbox(PENDING)</code>；②
        事务提交后立即通过 RocketMQ 发送消息（主题 <code>lab-outbox-topic</code>），成功把欠条标 SENT；③ 定时任务扫描
        PENDING 兜底重发（至少一次）；④ 消费端在本地事务里插入 <code>lab_consume_log</code>（唯一键 event_id+topic
        做幂等）+ <code>lab_order_event</code> + 把订单改成 PAID，事务提交成功后正常返回即
        ACK；重复投递被唯一键挡住，不会重复处理。
      </Callout>

      <div className={styles.split}>
        <Card
          title="创建订单：同一本地事务写订单 + 欠条"
          subtitle="bizId 作为接口幂等键（lab_order.uk_order_biz_id 唯一）"
        >
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="outbox-biz">
                bizId
              </label>
              <input id="outbox-biz" className={ui.input} value={bizId} onChange={(e) => setBizId(e.target.value)} />
            </div>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="outbox-amount">
                金额
              </label>
              <input
                id="outbox-amount"
                className={ui.input}
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
              />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>选项</span>
              <label className={ui.check} style={{ height: 34 }}>
                <input type="checkbox" checked={simulateFail} onChange={(e) => setSimulateFail(e.target.checked)} />
                模拟第一次发送失败（留给兜底轮询）
              </label>
            </div>
          </div>
          <div className={ui.row} style={{ marginTop: 12 }}>
            <Button variant="primary" onClick={() => void createOrder()} disabled={busy}>
              创建订单
            </Button>
            <Button onClick={() => void createOrder(false)} disabled={busy}>
              用当前 bizId 再提交一次（幂等）
            </Button>
            <Button variant="ghost" onClick={() => void reset()}>
              清空实验数据
            </Button>
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.grid3}>
            <StatCard label="PENDING 欠条" value={state?.pendingOutboxCount ?? 0} hint="未发送成功的 outbox 条数" />
            <StatCard
              label="幂等拦住的重复投递"
              value={state?.duplicateSkipped ?? 0}
              tone={(state?.duplicateSkipped ?? 0) > 0 ? "accent" : "default"}
            />
            <StatCard label="当前实例" value={state?.instancePort ?? "-"} />
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            lab_order（订单）
          </div>
          <DataTable columns={orderColumns} rows={state?.orders ?? []} rowKey={(row) => row.id} empty="还没有订单" />
        </Card>

        <Card
          title="lab_outbox（本地消息表 / 欠条）"
          subtitle="PENDING → SENT；attempts 记录发送尝试次数，多实例轮询可能各发一次，消费端幂等兜底"
        >
          <DataTable
            columns={outboxColumns}
            rows={state?.outboxes ?? []}
            rowKey={(row) => row.id}
            empty="还没有 outbox 记录"
          />
          <div style={{ height: 12 }} />
          <Callout tone="info" title="怎么玩：">
            勾选「模拟第一次发送失败」再创建订单，会看到 outbox 保持 PENDING、attempts=1，约 1.5
            秒后定时轮询重发成功变为 SENT、attempts=2，随后订单变 PAID。点某条 outbox
            的「重复投递」，会把同一条事件再发一遍到 RocketMQ，但事件表/消费日志条数不变，只有 duplicateSkipped +1。
          </Callout>
        </Card>
      </div>

      <div className={styles.split}>
        <Card title="lab_order_event（消费端成功处理的事件）" subtitle="唯一键 event_id；重复投递不会新增行">
          <DataTable
            columns={eventColumns}
            rows={state?.events ?? []}
            rowKey={(row) => row.id}
            empty="还没有已处理事件"
          />
        </Card>
        <Card
          title="lab_consume_log（消费幂等日志）"
          subtitle="插入日志 + 写事件 + 改订单状态在同一个本地事务里，事务提交成功后正常返回即 ACK（异常则交给 RocketMQ 重投）"
        >
          <DataTable
            columns={consumeColumns}
            rows={state?.consumeLogs ?? []}
            rowKey={(row) => row.id}
            empty="还没有消费日志"
          />
        </Card>
      </div>
    </div>
  );
}
