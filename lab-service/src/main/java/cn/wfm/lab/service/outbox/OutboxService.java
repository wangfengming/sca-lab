package cn.wfm.lab.service.outbox;

import cn.wfm.lab.service.common.OperationResult;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.outbox.OutboxDtos.ConsumeLogView;
import cn.wfm.lab.service.outbox.OutboxDtos.EventView;
import cn.wfm.lab.service.outbox.OutboxDtos.OrderView;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxCreateResponse;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxEvent;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxOrderRequest;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxRedeliverResponse;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxStateResponse;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxView;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 本地消息表（Transactional Outbox）+ 幂等消费，消息通过 RocketMQ 投递：
 *
 * <pre>
 * ① 同一个本地事务里：写业务表 lab_order + 写欠条 lab_outbox(PENDING)
 * ② 事务提交后立即发送 MQ（rocketmq 主题 lab-outbox-topic）；发送成功把欠条标 SENT
 * ③ 定时任务扫描 PENDING 的欠条兜底重发（至少一次）
 * ④ 消费端（OutboxMqConfig.labOutboxIn）：本地事务插入 consume_log（唯一键幂等）+ 业务表，
 *    重复投递会被唯一键挡住，不会重复处理。
 * </pre>
 */
@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);

    public static final String OUTBOX_OUT_BINDING = "labOutboxOut-0";
    public static final String TOPIC = "lab-outbox-topic";
    private static final String DUP_COUNT = "lab:outbox:dup-count";

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;
    private final TransactionTemplate transactionTemplate;
    private final StreamSender streamSender;
    private final String consumerName = "outbox-" + UUID.randomUUID().toString().substring(0, 6);

    public OutboxService(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            InstanceInfo instanceInfo,
            TransactionTemplate transactionTemplate,
            StreamSender streamSender) {
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
        this.transactionTemplate = transactionTemplate;
        this.streamSender = streamSender;
    }

    /** 本地事务返回：新建时带 eventId，重复请求时带已有订单。 */
    private record CreateTxResult(boolean duplicateRequest, OrderView order, String eventId) {}

    /** lab_outbox 中待发送记录的最小视图。 */
    private record OutboxRecord(String eventId, String payload, String status, int attempts) {}

    private record RedeliverRecord(long id, String eventId, String payload) {}

    /** API 幂等：bizId 重复时直接返回已有订单，不重复建单/写欠条。 */
    public OutboxCreateResponse createOrder(OutboxOrderRequest request) {
        String bizId = request.bizId() == null ? "" : request.bizId().trim();
        if (bizId.isEmpty()) {
            bizId = "order-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (bizId.length() > 60) {
            throw new IllegalArgumentException("bizId 长度不能超过 60");
        }
        BigDecimal amount = request.amount();
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount 需大于 0");
        }
        boolean simulateSendFail = request.simulateSendFail();
        String finalBizId = bizId;

        CreateTxResult txResult =
                transactionTemplate.execute(
                        status -> {
                            List<OrderView> existing =
                                    jdbcTemplate.query(
                                            "SELECT id, biz_id, amount, status, created_at, updated_at FROM lab_order WHERE biz_id = ?",
                                            (rs, n) -> mapOrder(rs),
                                            finalBizId);
                            if (!existing.isEmpty()) {
                                return new CreateTxResult(true, existing.get(0), null);
                            }
                            jdbcTemplate.update(
                                    "INSERT INTO lab_order(biz_id, amount, status, created_at, updated_at) VALUES (?, ?, 'CREATED', NOW(3), NOW(3))",
                                    finalBizId,
                                    amount);
                            String eventId = "evt-" + UUID.randomUUID().toString().substring(0, 12);
                            OutboxEvent event =
                                    OutboxEvent.builder()
                                            .eventId(eventId)
                                            .bizId(finalBizId)
                                            .amount(amount)
                                            .simulateFail(simulateSendFail)
                                            .build();
                            jdbcTemplate.update(
                                    """
                    INSERT INTO lab_outbox(event_id, topic, payload, status, attempts, created_at)
                    VALUES (?, ?, ?, 'PENDING', 0, NOW(3))
                    """,
                                    eventId,
                                    TOPIC,
                                    writeJson(event));
                            return new CreateTxResult(false, null, eventId);
                        });
        if (txResult == null) {
            throw new IllegalStateException("创建订单事务未返回结果");
        }

        if (!txResult.duplicateRequest()) {
            // 事务提交后立即尝试发送一次；失败/模拟失败留给定时扫表兜底
            try {
                publishOne(txResult.eventId());
            } catch (Exception e) {
                log.warn("立即发送 outbox 失败（将由定时任务重试）: {}", e.getMessage());
            }
        }

        String message =
                txResult.duplicateRequest()
                        ? "bizId 已存在：幂等返回已有订单（没有新增 outbox）"
                        : "同一本地事务已写入 lab_order + lab_outbox(PENDING)，随后尝试投递 RocketMQ";
        return OutboxCreateResponse.builder()
                .duplicateRequest(txResult.duplicateRequest())
                .order(txResult.order())
                .eventId(txResult.eventId())
                .instancePort(instanceInfo.port())
                .message(message)
                .build();
    }

    /** 定时兜底：扫 PENDING 欠条重发。多实例同时扫也无妨：消费端幂等。 */
    @Scheduled(fixedDelay = 1500)
    public void pollPending() {
        try {
            List<String> eventIds =
                    jdbcTemplate.queryForList(
                            "SELECT event_id FROM lab_outbox WHERE status = 'PENDING' ORDER BY id LIMIT 20",
                            String.class);
            for (String eventId : eventIds) {
                try {
                    publishOne(eventId);
                } catch (Exception e) {
                    log.debug("轮询发送 outbox 失败: {}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.debug("轮询 outbox 失败: {}", e.getMessage());
        }
    }

    private boolean publishOne(String eventId) {
        List<OutboxRecord> rows =
                jdbcTemplate.query(
                        "SELECT event_id, payload, status, attempts FROM lab_outbox WHERE event_id = ?",
                        (rs, n) ->
                                new OutboxRecord(
                                        rs.getString("event_id"),
                                        rs.getString("payload"),
                                        rs.getString("status"),
                                        rs.getInt("attempts")),
                        eventId);
        if (rows.isEmpty()) {
            return false;
        }
        OutboxRecord record = rows.get(0);
        if (!"PENDING".equals(record.status())) {
            return false;
        }
        int attempts = record.attempts() + 1;
        OutboxEvent event = readEvent(record.payload());
        boolean simulateFail = event != null && event.simulateFail();
        if (simulateFail && attempts == 1) {
            // 模拟第一次发送失败：只累计 attempts，状态保持 PENDING，等下一轮兜底重发
            jdbcTemplate.update(
                    "UPDATE lab_outbox SET attempts = ? WHERE event_id = ? AND status = 'PENDING'",
                    attempts,
                    eventId);
            return false;
        }
        try {
            streamSender.send(OUTBOX_OUT_BINDING, record.payload());
            jdbcTemplate.update(
                    """
                    UPDATE lab_outbox SET status = 'SENT', sent_at = NOW(3), attempts = ?
                    WHERE event_id = ? AND status = 'PENDING'
                    """,
                    attempts,
                    eventId);
            return true;
        } catch (Exception e) {
            jdbcTemplate.update(
                    "UPDATE lab_outbox SET attempts = ? WHERE event_id = ? AND status = 'PENDING'",
                    attempts,
                    eventId);
            throw new IllegalStateException("发送到 RocketMQ 失败: " + e.getMessage(), e);
        }
    }

    /**
     * RocketMQ 消费者回调（由 OutboxMqConfig 绑定）：处理事件的业务逻辑。 本地事务成功后正常返回即 ACK；处理失败抛异常让 broker
     * 重投；重复投递被唯一键挡住并计数。
     */
    public void handleEvent(String body) {
        OutboxEvent event = readEvent(body);
        if (event == null) {
            log.warn("忽略无法解析的 outbox 事件消息: {}", body);
            return;
        }
        try {
            // 幂等消费：consume_log 唯一键 (event_id, topic) + order_event 唯一键;
            // 插入日志、写业务结果、更新订单状态在同一个本地事务里
            transactionTemplate.executeWithoutResult(
                    status -> {
                        jdbcTemplate.update(
                                """
                        INSERT INTO lab_consume_log(event_id, topic, consumer, status, consumed_at)
                        VALUES (?, ?, ?, 'PROCESSED', NOW(3))
                        """,
                                event.eventId(),
                                TOPIC,
                                consumerName);
                        jdbcTemplate.update(
                                """
                        INSERT INTO lab_order_event(event_id, biz_id, amount, processed_at)
                        VALUES (?, ?, ?, NOW(3))
                        """,
                                event.eventId(),
                                event.bizId(),
                                event.amount());
                        jdbcTemplate.update(
                                "UPDATE lab_order SET status = 'PAID', updated_at = NOW(3) WHERE biz_id = ?",
                                event.bizId());
                    });
        } catch (DuplicateKeyException e) {
            // 重复投递：唯一键冲突 → 跳过业务，正常返回即 ACK
            redis.opsForValue().increment(DUP_COUNT);
        }
    }

    public OutboxRedeliverResponse redeliver(long outboxId) {
        List<RedeliverRecord> rows =
                jdbcTemplate.query(
                        "SELECT id, event_id, payload FROM lab_outbox WHERE id = ?",
                        (rs, n) ->
                                new RedeliverRecord(
                                        rs.getLong("id"),
                                        rs.getString("event_id"),
                                        rs.getString("payload")),
                        outboxId);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("outbox 记录不存在: " + outboxId);
        }
        RedeliverRecord row = rows.get(0);
        streamSender.send(OUTBOX_OUT_BINDING, row.payload());
        return OutboxRedeliverResponse.builder()
                .redelivered(true)
                .eventId(row.eventId())
                .instancePort(instanceInfo.port())
                .message("已重复投递同一条事件到 RocketMQ，观察 order_event / consume_log 是否重复（应被唯一键幂等拦住）")
                .build();
    }

    public OutboxStateResponse state() {
        List<OrderView> orders =
                jdbcTemplate.query(
                        """
                SELECT id, biz_id, amount, status, created_at, updated_at
                FROM lab_order ORDER BY id DESC LIMIT 20
                """,
                        (rs, n) -> mapOrder(rs));
        List<OutboxView> outboxes =
                jdbcTemplate.query(
                        """
                SELECT id, event_id, topic, status, attempts, created_at, sent_at
                FROM lab_outbox ORDER BY id DESC LIMIT 20
                """,
                        (rs, n) ->
                                OutboxView.builder()
                                        .id(rs.getLong("id"))
                                        .eventId(rs.getString("event_id"))
                                        .topic(rs.getString("topic"))
                                        .status(rs.getString("status"))
                                        .attempts(rs.getInt("attempts"))
                                        .createdAt(toDateTime(rs.getTimestamp("created_at")))
                                        .sentAt(toDateTime(rs.getTimestamp("sent_at")))
                                        .build());
        List<EventView> events =
                jdbcTemplate.query(
                        """
                SELECT id, event_id, biz_id, amount, processed_at
                FROM lab_order_event ORDER BY id DESC LIMIT 20
                """,
                        (rs, n) ->
                                EventView.builder()
                                        .id(rs.getLong("id"))
                                        .eventId(rs.getString("event_id"))
                                        .bizId(rs.getString("biz_id"))
                                        .amount(rs.getBigDecimal("amount"))
                                        .processedAt(toDateTime(rs.getTimestamp("processed_at")))
                                        .build());
        List<ConsumeLogView> consumeLogs =
                jdbcTemplate.query(
                        """
                SELECT id, event_id, consumer, status, consumed_at
                FROM lab_consume_log ORDER BY id DESC LIMIT 20
                """,
                        (rs, n) ->
                                ConsumeLogView.builder()
                                        .id(rs.getLong("id"))
                                        .eventId(rs.getString("event_id"))
                                        .consumer(rs.getString("consumer"))
                                        .status(rs.getString("status"))
                                        .consumedAt(toDateTime(rs.getTimestamp("consumed_at")))
                                        .build());
        String dup = redis.opsForValue().get(DUP_COUNT);
        long duplicateSkipped = dup == null ? 0 : Long.parseLong(dup);
        Long pendingCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM lab_outbox WHERE status = 'PENDING'", Long.class);
        return OutboxStateResponse.builder()
                .instancePort(instanceInfo.port())
                .orders(orders)
                .outboxes(outboxes)
                .events(events)
                .consumeLogs(consumeLogs)
                .duplicateSkipped(duplicateSkipped)
                .pendingOutboxCount(pendingCount == null ? 0 : pendingCount)
                .build();
    }

    public OperationResult reset() {
        jdbcTemplate.update("DELETE FROM lab_order_event");
        jdbcTemplate.update("DELETE FROM lab_consume_log");
        jdbcTemplate.update("DELETE FROM lab_outbox");
        jdbcTemplate.update("DELETE FROM lab_order");
        redis.delete(DUP_COUNT);
        return OperationResult.ok(instanceInfo.port());
    }

    private static OrderView mapOrder(ResultSet rs) throws SQLException {
        return OrderView.builder()
                .id(rs.getLong("id"))
                .bizId(rs.getString("biz_id"))
                .amount(rs.getBigDecimal("amount"))
                .status(rs.getString("status"))
                .createdAt(toDateTime(rs.getTimestamp("created_at")))
                .updatedAt(toDateTime(rs.getTimestamp("updated_at")))
                .build();
    }

    private static LocalDateTime toDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private OutboxEvent readEvent(String json) {
        try {
            return objectMapper.readValue(json, OutboxEvent.class);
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
}
