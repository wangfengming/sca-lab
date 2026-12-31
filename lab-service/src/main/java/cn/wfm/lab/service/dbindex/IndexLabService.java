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

/**
 * MySQL 索引实验：预置 12 组 SQL，返回 EXPLAIN 结果、EXPLAIN ANALYZE 文本、实际耗时与样本行。
 * 所有 SQL 都是固定模板 + 参数绑定，不拼接用户输入。
 */
@Service
public class IndexLabService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;
    private final IndexSeedService seedService;

    public IndexLabService(JdbcTemplate jdbcTemplate, IndexSeedService seedService) {
        this.jdbcTemplate = jdbcTemplate;
        this.seedService = seedService;
    }

    public List<Map<String, Object>> cases() {
        Map<String, Object> defaults = defaults();
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(caseMeta("full_composite", "最左前缀（三列全用上）",
                "WHERE user_id = ? AND status = ? AND created_at >= ? 会用到联合索引的几列？",
                "联合索引 idx_user_status_time(user_id, status, created_at)：等值列在最前、范围列在最后，三列都能用上；key_len 可以直接看出用了多少字节。",
                "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("skip_leftmost", "跳过最左列（索引失效）",
                "WHERE 里只有 status 和 created_at，没有 user_id，索引还能用吗？",
                "联合索引必须从最左列开始连续匹配；跳过 user_id 后没有任何索引可用，type=ALL 全表扫描。",
                "SELECT * FROM lab_orders WHERE status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("leftmost_prefix", "最左前缀（跨过中间列）",
                "WHERE user_id = ? AND created_at >= ?，中间隔着 status，索引用到哪一列？",
                "最左匹配到 user_id 后，status 缺失，后面的 created_at 只能作为索引条件下推（Using index condition）过滤，不能用于索引定位范围。",
                "SELECT * FROM lab_orders WHERE user_id = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("covering", "覆盖索引（Using index）",
                "只查索引里已有的列，还需要回表吗？",
                "查询列全部包含在 idx_user_status_time 里，EXPLAIN 的 Extra 出现 Using index；不回表，少一次随机 IO。",
                "SELECT user_id, status, created_at FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("select_star", "回表（SELECT *）",
                "同样条件换成 SELECT *，Extra 有什么变化？",
                "SELECT * 需要 amount、remark 等不在索引里的列，必须按主键回表读取整行；对比覆盖索引实验。",
                "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("prefix_eq", "前缀索引（等值查询）",
                "remark VARCHAR(255) 只对前 12 个字符建了索引 idx_remark_prefix(remark(12))，等值查询能用吗？",
                "能用，但只拿前缀去索引里筛；key_len 是前缀长度，回表后用完整 remark 再过滤（Using where）。前缀太长区分度低，太短回表多。",
                "SELECT id FROM lab_orders WHERE remark = ? LIMIT 10",
                defaults));
        list.add(caseMeta("prefix_right_like", "前缀索引（LIKE '前缀%'）",
                "LIKE 'goods-0123%' 这种右模糊能走前缀索引吗？",
                "可以，前缀匹配可以用索引 range 扫描；这也是前缀索引最常见的用法。",
                "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10",
                defaults));
        list.add(caseMeta("prefix_contains", "前导通配符（LIKE '%...%'）",
                "LIKE '%batch-045%' 能走索引吗？",
                "不能。左侧不确定，B+ 树无法定位起点，type=ALL 全表扫描；这类查询要考虑全文索引或额外结构。",
                "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10",
                defaults));
        list.add(caseMeta("order_index", "排序走索引（避免 filesort）",
                "WHERE user_id = ? ORDER BY status, created_at DESC，排序能用上联合索引的有序性吗？",
                "索引 (user_id, status, created_at) 在 user_id 等值后天然按 status、created_at 有序，无需额外排序，Extra 不出现 Using filesort。",
                "SELECT id, status, created_at FROM lab_orders WHERE user_id = ? ORDER BY status, created_at DESC LIMIT 10",
                defaults));
        list.add(caseMeta("order_filesort", "排序字段不在索引里（Using filesort）",
                "ORDER BY amount DESC，amount 不在索引里，会发生什么？",
                "索引无法提供排序顺序，需要取出所有满足条件的行再排序（Using filesort）。数据量大时可考虑把排序字段放进索引。",
                "SELECT id, amount FROM lab_orders WHERE user_id = ? ORDER BY amount DESC LIMIT 10",
                defaults));
        list.add(caseMeta("deep_offset", "深分页（LIMIT 150000, 10）",
                "翻到很后面时 LIMIT 150000, 10 慢在哪里？",
                "offset 之前的 15 万行都要被扫描并丢弃，rows 估算/EXPLAIN ANALYZE 显示扫描行数远大于返回的 10 行。",
                "SELECT * FROM lab_orders ORDER BY id LIMIT ?, 10",
                defaults));
        list.add(caseMeta("deep_keyset", "keyset 分页（WHERE id > ? LIMIT 10）",
                "改成 WHERE id > 150000 ORDER BY id LIMIT 10 有什么不同？",
                "用主键范围定位起点，type=range、只扫描 10 行；代价是只能顺序翻页、不能随机跳页。",
                "SELECT * FROM lab_orders WHERE id > ? ORDER BY id LIMIT 10",
                defaults));
        return list;
    }

    private Map<String, Object> defaults() {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("userId", 123);
        defaults.put("status", 1);
        defaults.put("from", "2025-01-02 00:00:00");
        defaults.put("remark", "goods-0123-batch-045");
        defaults.put("remarkPrefix", "goods-0123");
        defaults.put("contains", "batch-045");
        defaults.put("offset", 150000);
        return defaults;
    }

    private Map<String, Object> caseMeta(String key, String title, String question, String tip, String sqlTemplate,
                                         Map<String, Object> defaults) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("key", key);
        meta.put("title", title);
        meta.put("question", question);
        meta.put("tip", tip);
        meta.put("sqlTemplate", sqlTemplate);
        meta.put("defaults", defaults);
        return meta;
    }

    private record Built(String key, String title, String question, String tip, String sql, List<Object> args) {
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
        Built built = build(caseKey, req);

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

        long startNanos = System.nanoTime();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(built.sql(), built.args().toArray());
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        List<Map<String, Object>> sample = rows.size() > 10 ? rows.subList(0, 10) : rows;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("caseKey", caseKey);
        body.put("title", built.title());
        body.put("question", built.question());
        body.put("tip", built.tip());
        body.put("sql", built.sql());
        body.put("args", built.args());
        body.put("explain", plan);
        body.put("explainAnalyze", analyzeText);
        body.put("elapsedMs", elapsedMs);
        body.put("rowCount", rows.size());
        body.put("sample", sample);
        body.put("defaults", req);
        return body;
    }

    private Built build(String caseKey, Map<String, Object> req) {
        int userId = intVal(req, "userId", 123);
        int status = intVal(req, "status", 1);
        Timestamp from = parseTimestamp(strVal(req, "from", "2025-01-02 00:00:00"));
        String remark = strVal(req, "remark", "goods-0123-batch-045");
        String remarkPrefix = strVal(req, "remarkPrefix", "goods-0123");
        String contains = strVal(req, "contains", "batch-045");
        int offset = intVal(req, "offset", 150000);
        if (offset < 0) {
            throw new IllegalArgumentException("offset 不能为负数");
        }
        return switch (caseKey) {
            case "full_composite" -> new Built(caseKey, "最左前缀（三列全用上）",
                    "WHERE user_id = ? AND status = ? AND created_at >= ? 会用到联合索引的几列？",
                    "等值列 + 范围列按索引顺序全部命中。",
                    "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                    List.of(userId, status, from));
            case "skip_leftmost" -> new Built(caseKey, "跳过最左列（索引失效）",
                    "WHERE 里只有 status 和 created_at，没有 user_id，索引还能用吗？",
                    "跳过最左列后 type=ALL 全表扫描。",
                    "SELECT * FROM lab_orders WHERE status = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                    List.of(status, from));
            case "leftmost_prefix" -> new Built(caseKey, "最左前缀（跨过中间列）",
                    "WHERE user_id = ? AND created_at >= ?，中间隔着 status，索引用到哪一列？",
                    "user_id 用于索引定位，created_at 只能靠索引条件下推过滤。",
                    "SELECT * FROM lab_orders WHERE user_id = ? AND created_at >= ? ORDER BY created_at DESC LIMIT 10",
                    List.of(userId, from));
            case "covering" -> new Built(caseKey, "覆盖索引（Using index）",
                    "只查索引里已有的列，还需要回表吗？",
                    "Extra = Using index，不需要回表。",
                    "SELECT user_id, status, created_at FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10",
                    List.of(userId, status));
            case "select_star" -> new Built(caseKey, "回表（SELECT *）",
                    "同样条件换成 SELECT *，Extra 有什么变化？",
                    "需要回表读取整行数据。",
                    "SELECT * FROM lab_orders WHERE user_id = ? AND status = ? ORDER BY created_at DESC LIMIT 10",
                    List.of(userId, status));
            case "prefix_eq" -> new Built(caseKey, "前缀索引（等值查询）",
                    "remark 只对前 12 个字符建了索引，等值查询能用吗？",
                    "能用前缀索引定位，回表后按完整值过滤。",
                    "SELECT id FROM lab_orders WHERE remark = ? LIMIT 10",
                    List.of(remark));
            case "prefix_right_like" -> new Built(caseKey, "前缀索引（LIKE '前缀%'）",
                    "LIKE 'goods-0123%' 这种右模糊能走前缀索引吗？",
                    "前缀确定时可以走 range 扫描。",
                    "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10",
                    List.of(remarkPrefix + "%"));
            case "prefix_contains" -> new Built(caseKey, "前导通配符（LIKE '%...%'）",
                    "LIKE '%batch-045%' 能走索引吗？",
                    "前导通配符无法用 B+ 树定位，全表扫描。",
                    "SELECT id FROM lab_orders WHERE remark LIKE ? LIMIT 10",
                    List.of("%" + contains + "%"));
            case "order_index" -> new Built(caseKey, "排序走索引（避免 filesort）",
                    "ORDER BY status, created_at DESC 能用上联合索引的有序性吗？",
                    "索引顺序覆盖排序需求，不出现 Using filesort。",
                    "SELECT id, status, created_at FROM lab_orders WHERE user_id = ? ORDER BY status, created_at DESC LIMIT 10",
                    List.of(userId));
            case "order_filesort" -> new Built(caseKey, "排序字段不在索引里（Using filesort）",
                    "ORDER BY amount DESC，amount 不在索引里，会发生什么？",
                    "需要额外排序（Using filesort）。",
                    "SELECT id, amount FROM lab_orders WHERE user_id = ? ORDER BY amount DESC LIMIT 10",
                    List.of(userId));
            case "deep_offset" -> new Built(caseKey, "深分页（LIMIT ?, 10）",
                    "翻到很后面时 LIMIT 150000, 10 慢在哪里？",
                    "扫描并丢弃前 offset 行。",
                    "SELECT * FROM lab_orders ORDER BY id LIMIT ?, 10",
                    List.of(offset));
            case "deep_keyset" -> new Built(caseKey, "keyset 分页（WHERE id > ? LIMIT 10）",
                    "改成 WHERE id > 150000 ORDER BY id LIMIT 10 有什么不同？",
                    "主键范围定位，只扫描 10 行。",
                    "SELECT * FROM lab_orders WHERE id > ? ORDER BY id LIMIT 10",
                    List.of(offset));
            default -> throw new IllegalArgumentException("未知的实验用例: " + caseKey);
        };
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
