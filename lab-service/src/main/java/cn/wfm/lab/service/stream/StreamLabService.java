package cn.wfm.lab.service.stream;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamInfo;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import cn.wfm.lab.service.config.InstanceInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Redis Stream 消费者组实验：
 * XADD 生产 → XREADGROUP 消费 → 处理成功后 XACK。
 * 不 ACK 的消息留在 pending 列表里（XPENDING），可手动重试；
 * 已处理过的消息有幂等标记，重复投递不会重复处理。
 */
@Service
public class StreamLabService {

    private static final Logger log = LoggerFactory.getLogger(StreamLabService.class);

    public static final String STREAM = "lab:stream:orders";
    public static final String GROUP = "lab-stream-group";
    private static final String DONE_LIST = "lab:stream:done";
    private static final String DONE_COUNT = "lab:stream:done-count";
    private static final String PROCESSED_PREFIX = "lab:stream:processed:";
    private static final String FAIL_PREFIX = "lab:stream:fail:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;
    private final String consumerName = "consumer-" + UUID.randomUUID().toString().substring(0, 6);
    private volatile boolean running = true;
    private Thread consumerThread;

    public StreamLabService(StringRedisTemplate redis, ObjectMapper objectMapper, InstanceInfo instanceInfo) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
    }

    @PostConstruct
    public void start() {
        ensureGroup();
        consumerThread = new Thread(this::consumeLoop, "stream-consumer-" + instanceInfo.port());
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
            // BUSYGROUP：组已存在，忽略
            if (!String.valueOf(e.getMessage()).contains("BUSYGROUP")) {
                log.debug("创建 Redis Stream 消费组失败（可忽略）: {}", e.getMessage());
            }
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
                            handle(record);
                        } catch (Exception e) {
                            log.debug("消费失败，消息留在 pending（不 ack）: {} - {}", record.getId(), e.getMessage());
                        }
                    }
                }
            } catch (Exception e) {
                if (running) {
                    log.debug("Stream 消费循环异常: {}", e.getMessage());
                    sleep(300);
                    ensureGroup();
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void handle(MapRecord<String, ?, ?> record) throws Exception {
        String id = record.getId().getValue();
        Map<Object, Object> value = (Map<Object, Object>) record.getValue();
        String content = String.valueOf(value.getOrDefault("content", ""));
        boolean failOnce = Boolean.parseBoolean(String.valueOf(value.getOrDefault("failOnce", "false")));

        // 幂等：处理过的消息（processed 标记存在）重复投递时只 ACK，不再执行业务
        if (Boolean.TRUE.equals(redis.hasKey(PROCESSED_PREFIX + id))) {
            redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
            return;
        }

        // 模拟“处理到一半进程挂了”：第一次处理抛异常，不 ack，消息留在 pending；
        // 重试（手动或重新投递）时 fail 标记已设置，继续处理成功。
        if (failOnce && Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(FAIL_PREFIX + id, "1", Duration.ofMinutes(10)))) {
            throw new IllegalStateException("模拟消费失败：不 ACK，消息留在 pending");
        }

        // 模拟业务处理
        sleep(20);

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("id", id);
        done.put("content", content);
        done.put("consumer", consumerName);
        done.put("instancePort", instanceInfo.port());
        done.put("processedAt", System.currentTimeMillis());

        redis.opsForList().leftPush(DONE_LIST, objectMapper.writeValueAsString(done));
        redis.opsForList().trim(DONE_LIST, 0, 49);
        redis.opsForValue().increment(DONE_COUNT);
        redis.opsForValue().set(PROCESSED_PREFIX + id, "1", Duration.ofHours(1));

        // 处理成功后再 ACK（类比 Kafka 手动 commitSync / RabbitMQ basicAck）
        redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
    }

    public Map<String, Object> send(Map<String, Object> request) {
        String content = String.valueOf(request.getOrDefault("content", "")).trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("content 不能为空");
        }
        boolean failOnce = Boolean.parseBoolean(String.valueOf(request.getOrDefault("failOnce", false)));
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("content", content);
        fields.put("failOnce", String.valueOf(failOnce));
        RecordId recordId = redis.opsForStream().add(STREAM, fields);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", recordId == null ? null : recordId.getValue());
        body.put("content", content);
        body.put("failOnce", failOnce);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    /** 手动处理 pending 列表里的消息（不自动 claim，仅演示 pending → 重试 → ACK 的流程）。 */
    public Map<String, Object> retryPending() {
        PendingMessages pending = redis.opsForStream().pending(STREAM, GROUP, Range.unbounded(), 50);
        int attempted = 0;
        int succeeded = 0;
        int failed = 0;
        if (pending != null) {
            for (PendingMessage pm : pending) {
                String id = pm.getIdAsString();
                List<MapRecord<String, Object, Object>> records = redis.opsForStream().range(STREAM, Range.closed(id, id));
                if (records == null || records.isEmpty()) {
                    continue;
                }
                attempted++;
                try {
                    handle(records.get(0));
                    succeeded++;
                } catch (Exception e) {
                    failed++;
                }
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("attempted", attempted);
        body.put("succeeded", succeeded);
        body.put("failed", failed);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    public Map<String, Object> state() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("consumerName", consumerName);
        body.put("stream", STREAM);
        body.put("group", GROUP);

        String doneCount = redis.opsForValue().get(DONE_COUNT);
        body.put("doneCount", doneCount == null ? 0 : Long.parseLong(doneCount));

        // XPENDING 详细列表
        List<Map<String, Object>> pending = new ArrayList<>();
        try {
            PendingMessages pendingMessages = redis.opsForStream().pending(STREAM, GROUP, Range.unbounded(), 50);
            if (pendingMessages != null) {
                for (PendingMessage pm : pendingMessages) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("id", pm.getIdAsString());
                    one.put("consumer", pm.getConsumerName());
                    one.put("deliveryCount", pm.getTotalDeliveryCount());
                    one.put("idleMs", pm.getElapsedTimeSinceLastDelivery().toMillis());
                    pending.add(one);
                }
            }
        } catch (Exception e) {
            body.put("pendingError", e.getMessage());
        }
        body.put("pending", pending);

        try {
            StreamInfo.XInfoStream info = redis.opsForStream().info(STREAM);
            Map<String, Object> infoView = new LinkedHashMap<>();
            infoView.put("length", info.streamLength());
            infoView.put("lastGeneratedId", info.lastGeneratedId());
            infoView.put("firstEntryId", info.firstEntryId());
            infoView.put("lastEntryId", info.lastEntryId());
            infoView.put("groupCount", info.groupCount());
            body.put("streamInfo", infoView);
        } catch (Exception e) {
            body.put("streamInfo", null);
        }

        List<Map<String, Object>> groups = new ArrayList<>();
        try {
            StreamInfo.XInfoGroups xInfoGroups = redis.opsForStream().groups(STREAM);
            if (xInfoGroups != null) {
                for (StreamInfo.XInfoGroup g : xInfoGroups) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("name", g.groupName());
                    one.put("consumers", g.consumerCount());
                    one.put("pending", g.pendingCount());
                    one.put("lastDeliveredId", g.lastDeliveredId());
                    groups.add(one);
                }
            }
        } catch (Exception e) {
            // stream 不存在时忽略
        }
        body.put("groups", groups);

        List<Map<String, Object>> consumers = new ArrayList<>();
        try {
            StreamInfo.XInfoConsumers xInfoConsumers = redis.opsForStream().consumers(STREAM, GROUP);
            if (xInfoConsumers != null) {
                for (StreamInfo.XInfoConsumer c : xInfoConsumers) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("name", c.consumerName());
                    one.put("pending", c.pendingCount());
                    one.put("idleMs", c.idleTimeMs());
                    consumers.add(one);
                }
            }
        } catch (Exception e) {
            // ignore
        }
        body.put("consumers", consumers);

        List<Map<String, Object>> recent = new ArrayList<>();
        try {
            List<MapRecord<String, Object, Object>> records = redis.opsForStream()
                    .reverseRange(STREAM, Range.unbounded(), Limit.limit().count(20));
            if (records != null) {
                for (MapRecord<String, Object, Object> r : records) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("id", r.getId().getValue());
                    one.put("fields", r.getValue());
                    recent.add(one);
                }
            }
        } catch (Exception e) {
            // ignore
        }
        body.put("recentMessages", recent);

        List<Map<String, Object>> done = new ArrayList<>();
        List<String> doneList = redis.opsForList().range(DONE_LIST, 0, 49);
        if (doneList != null) {
            for (String s : doneList) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> parsed = objectMapper.readValue(s, Map.class);
                    done.add(parsed);
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        body.put("done", done);
        return body;
    }

    public Map<String, Object> reset() {
        redis.delete(List.of(STREAM, DONE_LIST, DONE_COUNT));
        ensureGroup();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reset", true);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
