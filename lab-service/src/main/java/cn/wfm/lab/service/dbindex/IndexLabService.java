package cn.wfm.lab.service.dbindex;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

/**
 * MySQL 索引实验：预置 12 组 SQL，返回 EXPLAIN 结果、EXPLAIN ANALYZE 文本、实际耗时与样本行。
 * 每个用例自带“预期结果”说明，前端同时展示预期与实际执行计划，便于对照。
 * 所有 SQL 都是固定模板 + 参数绑定，不拼接用户输入。
 */
@Service
public class IndexLabService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int DEFAULT_OFFSET = 900_000;
    private static final String DEFAULT_REMARK = "goods-0123-batch-023";

    private final JdbcTemplate jdbcTemplate;
    private final IndexSeedService seedService;
    private List<CaseDef> caseDefs = List.of();

    public IndexLabService(JdbcTemplate jdbcTemplate, IndexSeedService seedService) {
        this.jdbcTemplate = jdbcTemplate;
        this.seedService = seedService;
    }

    @PostConstruct
    void init() {
        caseDefs = buildCaseDefs();
    }

    private record CaseDef(String key, String title, String question, String tip, String expected, String sqlTemplate) {
    }

    private record Built(CaseDef def, String sql, List<Object> args) {
    }

    private List<CaseDef> buildCaseDefs() {
        return List.of(
                new CaseDef("full_composite", "最左前缀（三列全用上）",
                        "WHERE user_id = ? AND status = ? AND created_at >= ? 会用到联合索引的几列？",
                        "联合索引 idx_user_status_time(user_id, status, created_at)：等值列在前、范围列在后，三列按顺序连续匹配才能全部用上；key_len 可以直接看出用了几列、各占多少字节。",
                        "type=range，key=idx_user_status_time，key_len=14（user_id 8 字节 + status 1 字节 + created_at 5 字节），Extra 含 Using index condition 与 Backward index scan；rows 估算远小于表总行数。",
                        "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10"),
                new CaseDef("skip_leftmost", "跳过最左列（索引失效）",
                        "WHERE 里只有 status 和 created_at，没有 user_id，索引还能用吗？",
                        "联合索引必须从最左列开始连续匹配；跳过 user_id 后没有任何索引可用，只能全表扫描。",
                        "type=ALL，possible_keys 与 key 都是 NULL，Extra 出现 Using where; Using filesort，rows 估算接近表总行数（约 100 万）。",
                        "SELECT * FROM lab_orders WHERE status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10"),
                new CaseDef("leftmost_prefix", "最左前缀（跨过中间列）",
                        "WHERE user_id = ? AND created_at >= ?，中间隔着 status，索引用到哪一列？",
                        "最左匹配到 user_id 后 status 缺失：created_at 不能用于索引范围定位，也不能利用索引有序性，只能在索引条目上做条件下推（Using index condition）过滤；ORDER BY created_at 因此需要额外排序（Using filesort）。",
                        "type=ref，key=idx_user_status_time，key_len=8（只用了 user_id），Extra=Using index condition; Using filesort，rows 估算为该 user_id 的记录数。",
                        "SELECT * FROM lab_orders WHERE user_id = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10"),
                new CaseDef("covering", "覆盖索引（Using index）",
                        "只查索引里已有的列，还需要回表吗？",
                        "查询列全部包含在 idx_user_status_time（含主键 id）里，EXPLAIN 的 Extra 出现 Using index；不回表，少一次随机 IO。",
                        "type=ref，key=idx_user_status_time，key_len=9（user_id + status），Extra 出现 Using index（覆盖索引，不回表），EXPLAIN ANALYZE 的 actual time 是亚毫秒级。",
                        "SELECT user_id, status, created_at FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10"),
                new CaseDef("select_star", "回表（SELECT *）",
                        "同样条件换成 SELECT *，Extra 有什么变化？",
                        "SELECT * 需要 amount、remark 等不在索引里的列，必须按主键回表读取整行；对比覆盖索引实验。",
                        "type=ref、key=idx_user_status_time、key_len=9、ref=const,const 与覆盖索引相同，但 Extra 只有 Backward index scan，没有 Using index —— 说明需要回表；EXPLAIN ANALYZE 里是 Index lookup（覆盖索引是 Covering index lookup），cost 明显更高。",
                        "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10"),
                new CaseDef("prefix_eq", "前缀索引（等值查询）",
                        "remark VARCHAR(255) 只对前 12 个字符建了索引 idx_remark_prefix(remark(12))，等值查询能用吗？",
                        "能用，但索引里只存前 12 个字符：先按前缀定位，再回表读完整 remark 过滤（Using where）。前缀太长区分度低，太短回表多。",
                        "type=ref，key=idx_remark_prefix，key_len=50（VARCHAR(255) utf8mb4 前缀 12 字符：12×4+2），rows 估算为同前缀记录数，Extra=Using where（回表后按完整 remark 再判断）。",
                        "SELECT id FROM lab_orders WHERE remark = ? LIMIT 10"),
                new CaseDef("prefix_right_like", "前缀索引（LIKE '前缀%'）",
                        "LIKE 'goods-0123%' 这种右模糊能走前缀索引吗？",
                        "可以，前缀确定时 B+ 树能定位起点，走 range 扫描；这也是前缀索引最常见的用法。",
                        "type=range，key=idx_remark_prefix，key_len=50，Extra=Using where; Using index（只查 id，走覆盖索引），rows 估算为该前缀命中的行数。",
                        "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10"),
                new CaseDef("prefix_contains", "前导通配符（LIKE '%...%'）",
                        "LIKE '%batch-045%' 能走索引吗？",
                        "不能。左侧不确定，B+ 树无法定位起点，type=ALL 全表扫描；这类查询要考虑全文索引或额外结构。",
                        "type=ALL，possible_keys 与 key 都是 NULL，Extra=Using where，rows 估算接近表总行数（约 100 万）。",
                        "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10"),
                new CaseDef("order_index", "排序走索引（避免 filesort）",
                        "WHERE user_id = ? ORDER BY status, created_at，排序能用上联合索引的有序性吗？",
                        "联合索引在 user_id 等值后天然按 (status, created_at) 升序排列，排序方向与索引一致时不需要额外排序，Extra 不出现 Using filesort。若升降序混用（如 status 升序、created_at 降序），索引无法同时满足，会退化为 Using filesort。",
                        "type=ref，key=idx_user_status_time，key_len=8，Extra 只有 Using index，不出现 Using filesort（同时因只查索引内列而覆盖）。",
                        "SELECT id, status, created_at FROM lab_orders WHERE user_id = ? ORDER BY status, created_at LIMIT 10"),
                new CaseDef("order_filesort", "排序字段不在索引里（Using filesort）",
                        "ORDER BY amount DESC，amount 不在索引里，会发生什么？",
                        "索引无法提供排序顺序，需要取出 user_id 匹配的行再排序（Using filesort）。数据量大时可以考虑把排序字段放进索引。",
                        "type=ref，key=idx_user_status_time，key_len=8，Extra 出现 Using filesort；rows 估算为该 user_id 的记录数。",
                        "SELECT id, amount FROM lab_orders WHERE user_id = ? ORDER BY amount DESC LIMIT 10"),
                new CaseDef("deep_offset", "深分页（LIMIT 900000, 10）",
                        "翻到很后面时 LIMIT 900000, 10 慢在哪里？",
                        "offset 之前的 90 万行都要被扫描并丢弃，rows 估算 / EXPLAIN ANALYZE 的 actual rows 都远大于返回的 10 行；数据量越大越慢。",
                        "type=index（扫描 PRIMARY），key=PRIMARY，rows≈offset+10（约 90 万），EXPLAIN ANALYZE 的 actual rows 同样≈90 万；实际耗时明显高于 keyset 分页（几十至百毫秒级 vs 亚毫秒）。",
                        "SELECT * FROM lab_orders ORDER BY id LIMIT ?, 10"),
                new CaseDef("deep_keyset", "keyset 分页（WHERE id > 900000 LIMIT 10）",
                        "改成 WHERE id > 900000 ORDER BY id LIMIT 10 有什么不同？",
                        "用主键范围定位起点：只扫描 10 行；代价是只能顺序翻页、不能随机跳页。",
                        "type=range，key=PRIMARY，rows 估算可能仍偏大（优化器按范围占比估算），但 EXPLAIN ANALYZE 的 actual rows 只有 10 行、actual time 亚毫秒，返回的 10 行与深分页相同。",
                        "SELECT * FROM lab_orders WHERE id > ? ORDER BY id LIMIT 10"));
    }

    public List<Map<String, Object>> cases() {
        Map<String, Object> defaults = defaults();
        List<Map<String, Object>> list = new ArrayList<>();
        for (CaseDef def : caseDefs) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("key", def.key());
            meta.put("title", def.title());
            meta.put("question", def.question());
            meta.put("tip", def.tip());
            meta.put("expected", def.expected());
            meta.put("sqlTemplate", def.sqlTemplate());
            meta.put("defaults", defaults);
            list.add(meta);
        }
        return list;
    }

    private Map<String, Object> defaults() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("userId", 123);
        defaults.put("status", 1);
        defaults.put("from", "2025-01-02 00:00:00");
        defaults.put("remark", DEFAULT_REMARK);
        defaults.put("remarkPrefix", "goods-0123");
        defaults.put("contains", "batch-045");
        defaults.put("offset", DEFAULT_OFFSET);
        return defaults;
    }

    public Map<String, Object> explain(String caseKey, Map<String, Object> request) {
        if (caseKey == null || caseKey.isBlank()) {
            throw new IllegalArgumentException("caseKey 不能为空");
        }
        seedService.awaitReady();
        Map<String, Object> req = new LinkedHashMap<>(defaults());
        if (request != null) {
            req.putAll(request);
        }
        CaseDef def = caseDefs.stream().filter(d -> d.key().equals(caseKey)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知的实验用例: " + caseKey));
        Built built = build(def, req);

        List<Map<String, Object>> plan = jdbcTemplate.queryForList("EXPLAIN " + built.sql(), built.args().toArray());

        String analyzeText = null;
        try {
            List<Map<String, Object>> analyzeRows = jdbcTemplate.queryForList("EXPLAIN ANALYZE " + built.sql(),
                    built.args().toArray());
            if (!analyzeRows.isEmpty()) {
                analyzeText = String.valueOf(analyzeRows.get(0).values().iterator().next());
            }
        } catch (Exception e) {
            analyzeText = "EXPLAIN ANALYZE 不可用: " + e.getMessage();
        }

        // 多次执行取最小值，降低宿主机抖动对耗时对比的干扰
        List<Map<String, Object>> rows = null;
        long elapsedMs = Long.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            long startNanos = System.nanoTime();
            rows = jdbcTemplate.queryForList(built.sql(), built.args().toArray());
            elapsedMs = Math.min(elapsedMs, (System.nanoTime() - startNanos) / 1_000_000);
        }
        List<Map<String, Object>> sample = rows.size() > 10 ? rows.subList(0, 10) : rows;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("caseKey", def.key());
        body.put("title", def.title());
        body.put("question", def.question());
        body.put("tip", def.tip());
        body.put("expected", def.expected());
        body.put("sql", built.sql());
        body.put("args", built.args());
        body.put("explain", plan);
        body.put("explainAnalyze", analyzeText);
        body.put("elapsedMs", elapsedMs);
        body.put("rowCount", rows.size());
        body.put("sample", sample);
        body.put("defaults", req);
        body.put("totalRows", IndexSeedService.TOTAL_ROWS);
        return body;
    }

    private Built build(CaseDef def, Map<String, Object> req) {
        String caseKey = def.key();
        int userId = intVal(req, "userId", 123);
        int status = intVal(req, "status", 1);
        Timestamp from = parseTimestamp(strVal(req, "from", "2025-01-02 00:00:00"));
        String remark = strVal(req, "remark", DEFAULT_REMARK);
        String remarkPrefix = strVal(req, "remarkPrefix", "goods-0123");
        String contains = strVal(req, "contains", "batch-045");
        int offset = intVal(req, "offset", DEFAULT_OFFSET);
        if (offset < 0) {
            throw new IllegalArgumentException("offset 不能为负数");
        }
        List<Object> args = switch (caseKey) {
            case "full_composite" -> List.of(userId, status, from);
            case "skip_leftmost" -> List.of(status, from);
            case "leftmost_prefix" -> List.of(userId, from);
            case "covering", "select_star" -> List.of(userId, status);
            case "prefix_eq" -> List.of(remark);
            case "prefix_right_like" -> List.of(remarkPrefix + "%");
            case "prefix_contains" -> List.of("%" + contains + "%");
            case "order_index", "order_filesort" -> List.of(userId);
            case "deep_offset", "deep_keyset" -> List.of(offset);
            default -> throw new IllegalArgumentException("未知的实验用例: " + caseKey);
        };
        return new Built(def, def.sqlTemplate(), args);
    }

    private Timestamp parseTimestamp(String text) {
        try {
            return Timestamp.valueOf(LocalDateTime.parse(text.trim(), FORMATTER));
        } catch (Exception e) {
            throw new IllegalArgumentException("时间格式应为 yyyy-MM-dd HH:mm:ss");
        }
    }

    private static String strVal(Map<String, Object> req, String key, String defaultValue) {
        Object v = req.get(key);
        if (v == null) {
            return defaultValue;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? defaultValue : s;
    }

    private static int intVal(Map<String, Object> req, String key, int defaultValue) {
        Object v = req.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " 需为整数");
        }
    }
}
