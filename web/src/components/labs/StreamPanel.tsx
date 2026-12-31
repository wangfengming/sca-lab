import { useState } from 'react';
import { api } from '../../api/http';
import { toast } from '../../stores/toast';
import { formatTime } from '../../utils/format';
import { usePolling } from '../../utils/usePolling';
import { Button } from '../common/Button';
import { Callout } from '../common/Callout';
import { Card } from '../common/Card';
import { DataTable, type Column } from '../common/DataTable';
import { StatCard } from '../common/StatCard';
import { Tag } from '../common/Tag';
import ui from '../common/ui.module.css';
import styles from './labs.module.css';

interface PendingItem {
  id: string;
  consumer: string;
  deliveryCount: number;
  idleMs: number;
}

interface StreamState {
  instancePort: number;
  consumerName: string;
  stream: string;
  group: string;
  doneCount: number;
  pending: PendingItem[];
  pendingError?: string;
  streamInfo: { length: number; lastGeneratedId: string; firstEntryId: string; lastEntryId: string; groupCount: number } | null;
  groups: { name: string; consumers: number; pending: number; lastDeliveredId: string }[];
  consumers: { name: string; pending: number; idleMs: number }[];
  recentMessages: { id: string; fields: Record<string, string> }[];
  done: { id: string; content: string; consumer: string; instancePort: number; processedAt: number }[];
}

export function StreamPanel() {
  const [state, setState] = useState<StreamState | null>(null);
  const [content, setContent] = useState('stream-hello');
  const [failOnce, setFailOnce] = useState(false);
  const [busy, setBusy] = useState(false);

  const refresh = async () => {
    try {
      setState(await api.get<StreamState>('/api/stream/state'));
    } catch {
      // 下一轮重试
    }
  };

  usePolling(refresh, 1500);

  const send = async (fail: boolean) => {
    setBusy(true);
    try {
      const resp = await api.post<{ id: string; content: string }>('/api/stream/messages', { content, failOnce: fail });
      toast.success('已 XADD，消息 id=' + resp.id);
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const retry = async () => {
    setBusy(true);
    try {
      const resp = await api.post<{ attempted: number; succeeded: number; failed: number; instancePort: number }>('/api/stream/retry');
      toast.success('实例 ' + resp.instancePort + ' 重试 pending：处理 ' + resp.attempted + ' 条，成功 ' + resp.succeeded + ' 条');
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const reset = async () => {
    try {
      await api.post('/api/stream/reset');
      toast.info('Stream 与消费组已重置');
      await refresh();
    } catch (e) {
      toast.error((e as Error).message);
    }
  };

  const pendingColumns: Column<PendingItem>[] = [
    { key: 'id', title: '消息 id', render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: 'consumer', title: '投递给消费者', render: (row) => <span className={ui.mono}>{row.consumer}</span> },
    { key: 'deliveryCount', title: '投递次数', render: (row) => row.deliveryCount },
    { key: 'idleMs', title: '空闲时长', render: (row) => Math.round(row.idleMs) + ' ms' },
  ];

  const doneColumns: Column<StreamState['done'][number]>[] = [
    { key: 'id', title: '消息 id', render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: 'content', title: '内容', render: (row) => row.content },
    { key: 'consumer', title: '消费者', render: (row) => <span className={ui.mono}>{row.consumer}</span> },
    { key: 'port', title: '实例', render: (row) => row.instancePort },
    { key: 'processedAt', title: '处理时间', render: (row) => formatTime(row.processedAt) },
  ];

  const recentColumns: Column<StreamState['recentMessages'][number]>[] = [
    { key: 'id', title: '消息 id', render: (row) => <span className={ui.mono}>{row.id}</span> },
    { key: 'content', title: 'content', render: (row) => row.fields.content ?? '-' },
    {
      key: 'fail',
      title: 'failOnce',
      render: (row) => (row.fields.failOnce === 'true' ? <Tag tone="warn">true</Tag> : <Tag>false</Tag>),
    },
  ];

  const group = state?.groups.find((g) => g.name === state.group);

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        Redis Stream 是日志型结构：<code>XADD</code> 追加消息得到自增 id；消费者组通过 <code>XREADGROUP &gt;</code> 拉取未投递消息；处理成功后
        <code> XACK</code>。若不 ACK（例如处理时抛异常），消息留在组内 pending 列表（<code>XPENDING</code> 可查投递次数与空闲时长）。两个
        lab-service 实例的消费者在同一消费组内竞争消费，消息只会投递给其中一个；处理过并 ACK 的消息会记录幂等标记，重复投递时只 ACK 不再处理。
      </Callout>

      <div className={styles.split}>
        <Card title="生产消息 XADD" subtitle="stream = lab:stream:orders · group = lab-stream-group">
          <div className={styles.formGrid}>
            <div className={ui.field}>
              <label className={ui.label} htmlFor="stream-content">
                消息内容
              </label>
              <input id="stream-content" className={ui.input} value={content} onChange={(e) => setContent(e.target.value)} />
            </div>
            <div className={ui.field}>
              <span className={ui.label}>选项</span>
              <label className={ui.check} style={{ height: 34 }}>
                <input type="checkbox" checked={failOnce} onChange={(e) => setFailOnce(e.target.checked)} />
                模拟第一次消费失败（不 ACK，留在 pending）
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
            <Button onClick={() => void retry()} disabled={busy}>
              处理 Pending 中消息
            </Button>
            <Button variant="ghost" onClick={() => void reset()}>
              重置 Stream
            </Button>
          </div>

          <div style={{ height: 14 }} />
          <div className={ui.grid3}>
            <StatCard label="Stream 长度" value={state?.streamInfo?.length ?? '-'} hint={'lastId ' + (state?.streamInfo?.lastGeneratedId ?? '-')} />
            <StatCard label="已 ACK 处理数" value={state?.doneCount ?? 0} tone="accent" />
            <StatCard
              label="消费组 pending"
              value={group?.pending ?? 0}
              tone={(group?.pending ?? 0) > 0 ? 'danger' : 'default'}
              hint={'消费者 ' + (group?.consumers ?? 0) + ' 个'}
            />
          </div>

          <div style={{ height: 12 }} />
          <Callout tone="info" title="怎么玩：">
            点「发送消息」会立刻被某个实例的消费者处理并 ACK（1.5 秒轮询后在下方 done 列表看到）。点「发送会失败一次的消息」后消息第一次消费抛异常不
            ACK，会停在 pending 列表里（deliveryCount=1）；再点「处理 Pending 中消息」会读取 pending 重放，这次成功并 ACK，pending 清零。
          </Callout>

          <div style={{ height: 12 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            消费者 / 消费组信息
          </div>
          <div className={styles.resultList}>
            {(state?.consumers ?? []).map((c) => (
              <div key={c.name} className={styles.resultRow}>
                <span className={ui.mono}>{c.name}</span>
                <span className={ui.small + ' ' + ui.muted}>
                  pending {c.pending} · idle {Math.round(c.idleMs)}ms
                </span>
              </div>
            ))}
            {state && <div className={ui.small + ' ' + ui.muted}>当前响应实例 {state.instancePort} 的消费者名：{state.consumerName}</div>}
          </div>
        </Card>

        <Card title="消费状态（每个 1.5 秒轮询）" subtitle="done 列表按 ACK 顺序展示；pending 是还没确认的消息">
          <div className={ui.label} style={{ marginBottom: 6 }}>
            Pending（XPENDING）
          </div>
          <DataTable columns={pendingColumns} rows={state?.pending ?? []} rowKey={(row) => row.id} empty="没有 pending 消息" />
          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            已处理并 ACK
          </div>
          <div className={styles.history}>
            <DataTable columns={doneColumns} rows={state?.done ?? []} rowKey={(row) => row.id + row.processedAt} empty="还没有处理完成的消息" />
          </div>
          <div style={{ height: 14 }} />
          <div className={ui.label} style={{ marginBottom: 6 }}>
            最近消息（XRANGE 倒序前 20 条）
          </div>
          <div className={styles.history}>
            <DataTable columns={recentColumns} rows={state?.recentMessages ?? []} rowKey={(row) => row.id} empty="Stream 为空" />
          </div>
        </Card>
      </div>
    </div>
  );
}
