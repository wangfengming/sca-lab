import { useEffect, useState } from "react";
import { api } from "../../api/http";
import { toast } from "../../stores/toast";
import { formatMs, formatNumber } from "../../utils/format";
import { Button } from "../common/Button";
import { Callout } from "../common/Callout";
import { Card } from "../common/Card";
import { DataTable, type Column } from "../common/DataTable";
import { StatCard } from "../common/StatCard";
import { Tag } from "../common/Tag";
import ui from "../common/ui.module.css";
import styles from "./labs.module.css";

interface CaseMeta {
  key: string;
  title: string;
  question: string;
  tip: string;
  expected: string;
  sqlTemplate: string;
  defaults: Record<string, string | number>;
}

interface CasesResp {
  cases: CaseMeta[];
  totalRows: number;
  instancePort: number;
}

type ExplainRow = Record<string, unknown>;

interface ExplainResp {
  caseKey: string;
  title: string;
  question: string;
  tip: string;
  expected: string;
  sql: string;
  args: unknown[];
  explain: ExplainRow[];
  explainAnalyze: string | null;
  elapsedMs: number;
  rowCount: number;
  sample: Record<string, unknown>[];
  defaults: Record<string, unknown>;
  totalRows: number;
}

const DEFAULT_PARAMS: Record<string, string> = {
  userId: "123",
  status: "1",
  from: "2025-01-02 00:00:00",
  remark: "goods-0123-batch-023",
  remarkPrefix: "goods-0123",
  contains: "batch-045",
  offset: "900000",
};

const PARAM_FIELDS: { key: keyof typeof DEFAULT_PARAMS; label: string }[] = [
  { key: "userId", label: "userId" },
  { key: "status", label: "status" },
  { key: "from", label: "created_at ≥ from" },
  { key: "remark", label: "remark 值" },
  { key: "remarkPrefix", label: "remark 前缀" },
  { key: "contains", label: "remark 包含词" },
  { key: "offset", label: "分页起点 offset/id" },
];

const EXPLAIN_KEYS: { key: string; title: string }[] = [
  { key: "id", title: "id" },
  { key: "select_type", title: "select_type" },
  { key: "table", title: "table" },
  { key: "type", title: "type" },
  { key: "possible_keys", title: "possible_keys" },
  { key: "key", title: "key" },
  { key: "key_len", title: "key_len" },
  { key: "ref", title: "ref" },
  { key: "rows", title: "rows（估算）" },
  { key: "filtered", title: "filtered" },
  { key: "Extra", title: "Extra" },
];

function renderType(value: unknown) {
  const text = value === null || value === undefined ? "NULL" : String(value);
  const tone = text === "ALL" ? "danger" : text === "index" ? "warn" : "accent";
  return <Tag tone={tone}>{text}</Tag>;
}

function renderExtra(value: unknown) {
  if (value === null || value === undefined || value === "") return <span className={ui.muted}>无</span>;
  const parts = String(value)
    .split(";")
    .map((p) => p.trim())
    .filter(Boolean);
  return (
    <span className={styles.chips}>
      {parts.map((part, index) => {
        let tone: "ok" | "warn" | "accent" | "neutral" = "neutral";
        if (part === "Using index") tone = "ok";
        else if (part === "Using index condition") tone = "accent";
        else if (part.includes("filesort") || part.includes("temporary")) tone = "warn";
        return (
          <Tag key={part + index} tone={tone}>
            {part}
          </Tag>
        );
      })}
    </span>
  );
}

export function IndexPanel() {
  const [cases, setCases] = useState<CaseMeta[]>([]);
  const [totalRows, setTotalRows] = useState(1000000);
  const [selected, setSelected] = useState("full_composite");
  const [params, setParams] = useState<Record<string, string>>(DEFAULT_PARAMS);
  const [result, setResult] = useState<ExplainResp | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  const runExplain = async (caseKey: string, currentParams: Record<string, string>) => {
    setLoading(true);
    try {
      const resp = await api.post<ExplainResp>("/api/db/index/explain", { caseKey, ...currentParams });
      setResult(resp);
      setError("");
      setTotalRows(resp.totalRows);
    } catch (e) {
      setError((e as Error).message);
      toast.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const resp = await api.get<CasesResp>("/api/db/index/cases");
        if (cancelled) return;
        setCases(resp.cases);
        setTotalRows(resp.totalRows);
        const firstKey = resp.cases[0]?.key ?? "full_composite";
        setSelected(firstKey);
        await runExplain(firstKey, DEFAULT_PARAMS);
      } catch (e) {
        if (!cancelled) setError((e as Error).message);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  const pickCase = (key: string) => {
    setSelected(key);
    void runExplain(key, params);
  };

  const resetParams = () => {
    setParams(DEFAULT_PARAMS);
    void runExplain(selected, DEFAULT_PARAMS);
  };

  const explainColumns: Column<ExplainRow>[] = EXPLAIN_KEYS.map((col) => ({
    key: col.key,
    title: col.title,
    render: (row: ExplainRow) => {
      const value = row[col.key];
      if (col.key === "type") return renderType(value);
      if (col.key === "Extra") return renderExtra(value);
      if (value === null || value === undefined) return <span className={ui.muted}>NULL</span>;
      if (col.key === "key" || col.key === "possible_keys") return <span className={ui.mono}>{String(value)}</span>;
      return <span className={ui.mono}>{String(value)}</span>;
    },
  }));

  const sampleKeys = result?.sample && result.sample.length > 0 ? Object.keys(result.sample[0]) : [];
  const sampleColumns: Column<Record<string, unknown>>[] = sampleKeys.map((key) => ({
    key,
    title: key,
    render: (row: Record<string, unknown>) => (
      <span className={ui.mono}>{row[key] === null || row[key] === undefined ? "NULL" : String(row[key])}</span>
    ),
  }));

  const firstExplain = result?.explain?.[0];
  const estimatedRows = firstExplain ? firstExplain.rows : null;

  return (
    <div className={styles.panel}>
      <Callout title="表结构（MySQL lab_orders，100 万行）：">
        <code>id BIGINT PK</code> · <code>user_id BIGINT</code> · <code>status TINYINT</code> ·{" "}
        <code>created_at DATETIME</code> · <code>amount DECIMAL</code> · <code>remark VARCHAR(255)</code>。索引：
        <code>idx_user_status_time(user_id, status, created_at)</code> 联合索引 +{" "}
        <code>idx_remark_prefix(remark(12))</code> 前缀索引。选一个用例，点「执行 EXPLAIN」看执行计划（会同时返回
        EXPLAIN ANALYZE 实际执行信息）。
      </Callout>

      {error && (
        <Callout tone="warn" title="请求失败：">
          {error}
        </Callout>
      )}

      <Card title="查询参数" subtitle="用例 SQL 里的 ? 由这些参数绑定（所有用例共用同一组参数，用不到的会忽略）">
        <div className={styles.formGridWide}>
          {PARAM_FIELDS.map((field) => (
            <div key={field.key} className={ui.field}>
              <label className={ui.label} htmlFor={"idx-" + field.key}>
                {field.label}
              </label>
              <input
                id={"idx-" + field.key}
                className={ui.input + " " + ui.inputSm}
                value={params[field.key]}
                onChange={(e) => setParams((prev) => ({ ...prev, [field.key]: e.target.value }))}
              />
            </div>
          ))}
        </div>
        <div className={ui.row} style={{ marginTop: 12 }}>
          <Button variant="primary" onClick={() => void runExplain(selected, params)} disabled={loading}>
            {loading ? "执行中…" : "对当前用例执行 EXPLAIN"}
          </Button>
          <Button onClick={resetParams} disabled={loading}>
            重置默认参数
          </Button>
          <span className={ui.small + " " + ui.muted}>
            数据量 {formatNumber(totalRows)} 行 · 首次启动后台灌数约 15~20 秒
          </span>
        </div>
      </Card>

      <div className={styles.explainGrid}>
        <Card title="12 个索引实验用例" subtitle="点击切换并立即执行">
          <div className={styles.caseList}>
            {cases.map((meta) => (
              <button
                key={meta.key}
                type="button"
                className={styles.caseItem + (meta.key === selected ? " " + styles.caseItemActive : "")}
                onClick={() => pickCase(meta.key)}
              >
                <div className={styles.caseTitle}>{meta.title}</div>
                <div className={styles.caseQuestion}>{meta.question}</div>
              </button>
            ))}
            {cases.length === 0 && <div className={ui.empty}>加载中…</div>}
          </div>
        </Card>

        <div className={ui.stack}>
          {result ? (
            <Card title={result.title} subtitle={result.question} actions={<Tag tone="accent">{result.caseKey}</Tag>}>
              <Callout tone="ok" title="预期结果：">
                {result.expected}
              </Callout>
              <div style={{ height: 10 }} />
              <Callout title="原理提示：">{result.tip}</Callout>
              <div style={{ height: 12 }} />
              <div className={ui.label} style={{ marginBottom: 4 }}>
                执行的 SQL 与绑定参数
              </div>
              <pre className={ui.codeBlock}>{result.sql + "\n-- args: " + JSON.stringify(result.args)}</pre>

              <div style={{ height: 14 }} />
              <div className={ui.grid4}>
                <StatCard label="实际耗时（3 次取最小）" value={formatMs(result.elapsedMs)} />
                <StatCard label="返回行数" value={result.rowCount} />
                <StatCard label="优化器估算 rows" value={estimatedRows === null ? "-" : String(estimatedRows)} />
                <StatCard label="表总行数" value={formatNumber(totalRows)} />
              </div>

              <div style={{ height: 14 }} />
              <div className={ui.label} style={{ marginBottom: 6 }}>
                EXPLAIN 执行计划
              </div>
              <DataTable columns={explainColumns} rows={result.explain} rowKey={(_, index) => index} empty="无结果" />

              {result.explainAnalyze && (
                <>
                  <div style={{ height: 14 }} />
                  <div className={ui.label} style={{ marginBottom: 6 }}>
                    EXPLAIN ANALYZE（实际执行，关注 actual rows 与 loops）
                  </div>
                  <pre className={ui.codeBlock} style={{ maxHeight: 260, overflow: "auto" }}>
                    {result.explainAnalyze}
                  </pre>
                </>
              )}

              {sampleColumns.length > 0 && (
                <>
                  <div style={{ height: 14 }} />
                  <div className={ui.label} style={{ marginBottom: 6 }}>
                    返回样本（最多 10 行）
                  </div>
                  <DataTable columns={sampleColumns} rows={result.sample} rowKey={(_, index) => index} />
                </>
              )}
            </Card>
          ) : (
            <Card title="等待结果">{loading ? "正在执行 EXPLAIN…" : "选择一个用例开始"}</Card>
          )}
        </div>
      </div>
    </div>
  );
}
