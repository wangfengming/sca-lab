package cn.wfm.lab.service.outbox;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

import cn.wfm.lab.service.config.InstanceInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 本地消息表（Transactional Outbox）+ 幂等消费：
 * <pre>
 * ① 同一个本地事务里：写业务表 lab_order + 写欠条 lab_outbox(PENDING)
 * ② 事务提交后立即发送 MQ（Redis Stream 模拟）；发送成功把欠条标 SENT
 * ③ 定时任务扫描 PENDING 的欠条兜底重发（至少一次）
 * ④ 消费端：本地事务插入 consume_log（唯一键幂等）+ 业务表；成功后才 ACK
 *    重复投递会被唯一键挡住，不会重复处理。
 * </pre>
 */
@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);

    public static final String STREAM = "lab:outbox:stream";
    public static final String GROUP = "lab-outbox-group";
    private static final String DUP_COUNT = "lab:outbox:dup-count";

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;
    private final TransactionTemplate transactionTemplate;
    private final String consumerName = "outbox-" + UUID.randomUUID().toString().substring(0, 6);
    private volatile boolean running = true;
    private Thread consumerThread;

    public OutboxService(JdbcTemplate jdbcTemplate, StringRedisTemplate redis, ObjectMapper objectMapper,
                         InstanceInfo instanceInfo, TransactionTemplate transactionTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
        this.transactionTemplate = transactionTemplate;
    }

    @PostConstruct
    public void start() {
        ensureGroup();
        consumerThread = new Thread(this::consumeLoop, "outbox-consumer-" + instanceInfo.port());
        consumerThread.setDaemon(true);
        consumerThread.start();
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (consumerThread != null) {
            consumerThread.interrupt();
        }
    }

    private void ensureGroup() {
        try {
            redis.execute((RedisCallback<String>) connection -> connection.streamCommands()
                    .xGroupCreate(STREAM.getBytes(StandardCharsets.UTF_8), GROUP, ReadOffset.from("0"), true));
        } catch (Exception e) {
            if (!String.valueOf(e.getMessage()).contains("BUSYGROUP")) {
                log.debug("创建 outbox 消费组失败（可忽略）: {}", e.getMessage());
            }
        }
    }

    /** API 幂等：bizId 重复时直接返回已有订单，不重复建单/写欠条。 */
    public Map<String, Object> createOrder(Map<String, Object> request) {
        String bizId = String.valueOf(request.getOrDefault("bizId", "")).trim();
        if (bizId.isEmpty()) {
            bizId = "order-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (bizId.length() > 60) {
            throw new IllegalArgumentException("bizId 长度不能超过 60");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(String.valueOf(request.getOrDefault("amount", "99.00")));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("amount 需为数字");
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount 需大于 0");
        }
        boolean simulateSendFail = Boolean.parseBoolean(String.valueOf(request.getOrDefault("simulateSendFail", false)));
        String finalBizId = bizId;

        Map<String, Object> txResult = transactionTemplate.execute(status -> {
            List<Map<String, Object>> existing = jdbcTemplate.queryForList(
                    "SELECT id, biz_id, amount, status, created_at, updated_at FROM lab_order WHERE biz_id = ?", finalBizId);
            if (!existing.isEmpty()) {
                Map<String, Object> dup = new LinkedHashMap<>();
                dup.put("duplicateRequest", true);
                dup.put("order", existing.get(0));
                return dup;
            }
            jdbcTemplate.update(
                    "INSERT INTO lab_order(biz_id, amount, status, created_at, updated_at) VALUES (?, ?, 'CREATED', NOW(3), NOW(3))",
                    finalBizId, amount);
            String eventId = "evt-" + UUID.randomUUID().toString().substring(0, 12);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventId", eventId);
            payload.put("bizId", finalBizId);
            payload.put("amount", amount);
            payload.put("simulateFail", simulateSendFail);
            jdbcTemplate.update("""
                    INSERT INTO lab_outbox(event_id, topic, payload, status, attempts, created_at)
                    VALUES (?, 'lab-outbox-topic', ?, 'PENDING', 0, NOW(3))
                    """, eventId, writeJson(payload));
            Map<String, Object> created = new LinkedHashMap<>();
            created.put("duplicateRequest", false);
            created.put("eventId", eventId);
            return created;
        });

        if (!Boolean.TRUE.equals(txResult.get("duplicateRequest"))) {
            // 事务提交后立即尝试发送一次；失败/模拟失败留给定时扫表兜底
            try {
                publishOne((String) txResult.get("eventId"));
            } catch (Exception e) {
                log.warn("立即发送 outbox 失败（将由定时任务重试）: {}", e.getMessage());
            }
        }

        Map<String, Object> body = new LinkedHashMap<>(txResult);
        body.put("instancePort", instanceInfo.port());
        body.put("message", Boolean.TRUE.equals(txResult.get("duplicateRequest"))
                ? "bizId 已存在：幂等返回已有订单（没有新增 outbox）"
                : "同一本地事务已写入 lab_order + lab_outbox(PENDING)，随后尝试投递 MQ");
        return body;
    }

    /** 定时兜底：扫 PENDING 欠条重发。多实例同时扫也无妨：消费端幂等。 */
    @Scheduled(fixedDelay = 1500)
    public void pollPending() {
        if (!running) {
            return;
        }
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT event_id FROM lab_outbox WHERE status = 'PENDING' ORDER BY id LIMIT 20");
            for (Map<String, Object> row : rows) {
                try {
                    publishOne(String.valueOf(row.get("event_id")));
                } catch (Exception e) {
                    log.debug("轮询发送 outbox 失败: {}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.debug("轮询 outbox 失败: {}", e.getMessage());
        }
    }

    private boolean publishOne(String eventId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, event_id, topic, payload, status, attempts FROM lab_outbox WHERE event_id = ?", eventId);
        if (rows.isEmpty()) {
            return false;
        }
        Map<String, Object> row = rows.get(0);
        if (!"PENDING".equals(row.get("status"))) {
            return false;
        }
        int attempts = ((Number) row.get("attempts")).intValue() + 1;
        Map<String, Object> payload = readMap(String.valueOf(row.get("payload")));
        boolean simulateFail = payload != null && Boolean.TRUE.equals(payload.get("simulateFail"));
        if (simulateFail && attempts == 1) {
            // 模拟第一次发送失败：只累计 attempts，状态保持 PENDING，等下一轮兜底重发
            jdbcTemplate.update("UPDATE lab_outbox SET attempts = ? WHERE event_id = ? AND status = 'PENDING'",
                    attempts, eventId);
            return false;
        }
        try {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("eventId", String.valueOf(row.get("event_id")));
            fields.put("topic", String.valueOf(row.get("topic")));
            fields.put("payload", String.valueOf(row.get("payload")));
            redis.opsForStream().add(STREAM, fields);
            jdbcTemplate.update("""
                    UPDATE lab_outbox SET status = 'SENT', sent_at = NOW(3), attempts = ?
                    WHERE event_id = ? AND status = 'PENDING'
                    """, attempts, eventId);
            return true;
        } catch (Exception e) {
            jdbcTemplate.update("UPDATE lab_outbox SET attempts = ? WHERE event_id = ? AND status = 'PENDING'",
                    attempts, eventId);
            throw new IllegalStateException("发送到 MQ 失败: " + e.getMessage(), e);
        }
    }

    private void consumeLoop() {
        while (running) {
            try {
                List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(
                        Consumer.from(GROUP, consumerName),
                        StreamReadOptions.empty().count(10).block(Duration.ofSeconds(1)),
                        StreamOffset.create(STREAM, ReadOffset.lastConsumed()));
                if (records != null) {
                    for (MapRecord<String, Object, Object> record : records) {
                        try {
                            handleRecord(record);
                        } catch (Exception e) {
                            log.debug("outbox 消费失败（不 ACK，留在 pending）: {}", e.getMessage());
                        }
                    }
                }
            } catch (Exception e) {
                if (running) {
                    log.debug("outbox 消费循环异常: {}", e.getMessage());
                    sleep(300);
                    ensureGroup();
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void handleRecord(MapRecord<String, ?, ?> record) {
        Map<Object, Object> fields = (Map<Object, Object>) record.getValue();
        String eventId = String.valueOf(fields.get("eventId"));
        String topic = String.valueOf(fields.get("topic"));
        String payload = String.valueOf(fields.get("payload"));
        Map<String, Object> payloadMap = readMap(payload);
        if (payloadMap == null) {
            redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
            return;
        }
        String bizId = String.valueOf(payloadMap.get("bizId"));
        BigDecimal amount = new BigDecimal(String.valueOf(payloadMap.get("amount")));
        try {
            // 幂等消费：consume_log 唯一键 (event_id, topic) + order_event 唯一键;
            // 插入日志、写业务结果、更新订单状态在同一个本地事务里
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.update("""
                        INSERT INTO lab_consume_log(event_id, topic, consumer, status, consumed_at)
                        VALUES (?, ?, ?, 'PROCESSED', NOW(3))
                        """, eventId, topic, consumerName);
                jdbcTemplate.update("""
                        INSERT INTO lab_order_event(event_id, biz_id, amount, processed_at)
                        VALUES (?, ?, ?, NOW(3))
                        """, eventId, bizId, amount);
                jdbcTemplate.update("UPDATE lab_order SET status = 'PAID', updated_at = NOW(3) WHERE biz_id = ?", bizId);
            });
        } catch (DuplicateKeyException e) {
            // 重复投递：唯一键冲突 → 跳过业务，直接 ACK（消息已“确认”）
            redis.opsForValue().increment(DUP_COUNT);
            redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
            return;
        }
        // 本地事务提交成功后才 ACK；提交前崩溃会重投，由上面的唯一键幂等兜底
        redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
    }

    public Map<String, Object> redeliver(long outboxId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, event_id, topic, payload FROM lab_outbox WHERE id = ?", outboxId);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("outbox 记录不存在: " + outboxId);
        }
        Map<String, Object> row = rows.get(0);
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("eventId", String.valueOf(row.get("event_id")));
        fields.put("topic", String.valueOf(row.get("topic")));
        fields.put("payload", String.valueOf(row.get("payload")));
        redis.opsForStream().add(STREAM, fields);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("redelivered", true);
        body.put("eventId", row.get("event_id"));
        body.put("instancePort", instanceInfo.port());
        body.put("message", "已重复投递同一条事件，观察 order_event / consume_log 是否重复（应被唯一键幂等拦住）");
        return body;
    }

    public Map<String, Object> state() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("orders", jdbcTemplate.queryForList("""
                SELECT id, biz_id, amount, status, created_at, updated_at
                FROM lab_order ORDER BY id DESC LIMIT 20
                """));
        body.put("outboxes", jdbcTemplate.queryForList("""
                SELECT id, event_id, topic, status, attempts, created_at, sent_at
                FROM lab_outbox ORDER BY id DESC LIMIT 20
                """));
        body.put("events", jdbcTemplate.queryForList("""
                SELECT id, event_id, biz_id, amount, processed_at
                FROM lab_order_event ORDER BY id DESC LIMIT 20
                """));
        body.put("consumeLogs", jdbcTemplate.queryForList("""
                SELECT id, event_id, consumer, status, consumed_at
                FROM lab_consume_log ORDER BY id DESC LIMIT 20
                """));
        String dup = redis.opsForValue().get(DUP_COUNT);
        body.put("duplicateSkipped", dup == null ? 0 : Long.parseLong(dup));
        Long pendingCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM lab_outbox WHERE status = 'PENDING'", Long.class);
        body.put("pendingOutboxCount", pendingCount == null ? 0 : pendingCount);
        return body;
    }

    public Map<String, Object> reset() {
        jdbcTemplate.update("DELETE FROM lab_order_event");
        jdbcTemplate.update("DELETE FROM lab_consume_log");
        jdbcTemplate.update("DELETE FROM lab_outbox");
        jdbcTemplate.update("DELETE FROM lab_order");
        redis.delete(List.of(STREAM, DUP_COUNT));
        ensureGroup();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reset", true);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    private Map<String, Object> readMap(String json) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = objectMapper.readValue(json, Map.class);
            return map;
        } catch (Exception e) {
            return null;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public List<Map<String, Object>> ordersView() {
        return new ArrayList<>(jdbcTemplate.queryForList("SELECT * FROM lab_order ORDER BY id DESC LIMIT 20"));
    }
}
