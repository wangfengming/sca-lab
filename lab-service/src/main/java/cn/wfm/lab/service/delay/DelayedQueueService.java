package cn.wfm.lab.service.delay;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import cn.wfm.lab.service.config.InstanceInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 延迟队列 + 可靠队列（LPUSH/BRPOPLPUSH/LMOVE 思路）的最小实现：
 * <pre>
 * ZSET pending(score=到期时间)
 *   ──(Lua 原子搬运：ZRANGEBYSCORE + ZREM + LPUSH)──▶ LIST ready
 *   ──(RPOPLPUSH/BRPOPLPUSH：弹出并同时放进 processing)──▶ LIST processing
 *   处理成功：LREM processing（确认）
 *   处理失败：留在 processing，不删；靠 ZSET inflight 的“可见性超时”到期后由 Lua 搬回 pending 重试
 *   达到最大重试次数：进入死信 LIST dead
 * </pre>
 * 把 CLIENT list 里的队列全部做成原子操作，多实例并发也不会重复消费。
 */
@Service
public class DelayedQueueService {

    private static final Logger log = LoggerFactory.getLogger(DelayedQueueService.class);

    private static final String PENDING = "lab:delay:pending";
    private static final String READY = "lab:delay:ready";
    private static final String PROCESSING = "lab:delay:processing";
    private static final String INFLIGHT = "lab:delay:inflight";
    private static final String PAYLOAD = "lab:delay:payload";
    private static final String STATUS = "lab:delay:status";
    private static final String DEAD = "lab:delay:dead";

    private static final long VISIBILITY_TIMEOUT_MS = 5000;
    private static final long RETRY_BACKOFF_MS = 1200;
    private static final int MAX_RETRIES = 3;

    private static final DefaultRedisScript<List> PROMOTE_SCRIPT = new DefaultRedisScript<>("""
            local due = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, tonumber(ARGV[2]))
            for _, id in ipairs(due) do
                redis.call('ZREM', KEYS[1], id)
                redis.call('LPUSH', KEYS[2], id)
            end
            return due
            """, List.class);

    private static final DefaultRedisScript<List> REQUEUE_SCRIPT = new DefaultRedisScript<>("""
            local expired = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, 10)
            for _, id in ipairs(expired) do
                redis.call('ZREM', KEYS[1], id)
                redis.call('LREM', KEYS[2], 1, id)
                redis.call('ZADD', KEYS[3], ARGV[1], id)
            end
            return expired
            """, List.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;
    private volatile boolean running = true;
    private Thread workerThread;

    public DelayedQueueService(StringRedisTemplate redis, ObjectMapper objectMapper, InstanceInfo instanceInfo) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
    }

    @PostConstruct
    public void start() {
        workerThread = new Thread(this::workLoop, "delay-worker-" + instanceInfo.port());
        workerThread.setDaemon(true);
        workerThread.start();
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (workerThread != null) {
            workerThread.interrupt();
        }
    }

    public Map<String, Object> enqueue(Map<String, Object> request) {
        String payload = String.valueOf(request.getOrDefault("payload", "hello"));
        long delayMs = longVal(request, "delayMs", 1000);
        if (delayMs < 0 || delayMs > 600_000) {
            throw new IllegalArgumentException("delayMs 需在 0 ~ 600000 之间");
        }
        boolean fail = Boolean.parseBoolean(String.valueOf(request.getOrDefault("fail", false)));
        long now = System.currentTimeMillis();
        String jobId = "job-" + UUID.randomUUID().toString().substring(0, 8);
        long dueAt = now + delayMs;

        Map<String, Object> payloadDoc = new LinkedHashMap<>();
        payloadDoc.put("jobId", jobId);
        payloadDoc.put("payload", payload);
        payloadDoc.put("fail", fail);
        payloadDoc.put("delayMs", delayMs);
        payloadDoc.put("createdAt", now);

        Map<String, Object> status = new LinkedHashMap<>();
        status.put("jobId", jobId);
        status.put("payload", payload);
        status.put("fail", fail);
        status.put("delayMs", delayMs);
        status.put("state", "PENDING");
        status.put("retries", 0);
        status.put("createdAt", now);
        status.put("dueAt", dueAt);
        status.put("updatedAt", now);
        status.put("instancePort", instanceInfo.port());

        redis.opsForHash().put(PAYLOAD, jobId, writeJson(payloadDoc));
        redis.opsForHash().put(STATUS, jobId, writeJson(status));
        redis.opsForZSet().add(PENDING, jobId, dueAt);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobId", jobId);
        body.put("dueAt", dueAt);
        body.put("delayMs", delayMs);
        body.put("fail", fail);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    /** 定时搬运：到期 pending → ready；处理超时/失败待重试的 inflight → 搬回 pending。 */
    @Scheduled(fixedDelay = 150)
    public void tick() {
        if (!running) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            redis.execute(PROMOTE_SCRIPT, List.of(PENDING, READY), String.valueOf(now), "20");
            List<String> expired = redis.execute(REQUEUE_SCRIPT, List.of(INFLIGHT, PROCESSING, PENDING),
                    String.valueOf(now));
            if (expired != null) {
                for (String jobId : expired) {
                    Map<String, Object> status = readStatus(jobId);
                    if (status != null && !"DEAD".equals(status.get("state"))) {
                        status.put("state", "PENDING");
                        status.put("updatedAt", now);
                        status.put("note", "可见性超时，重新入队（至少一次投递）");
                        writeStatus(jobId, status);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("延迟队列 tick 失败: {}", e.getMessage());
        }
    }

    /** 消费者循环：rightPopAndLeftPush = BRPOPLPUSH，原子地从 ready 弹出并登记到 processing。 */
    private void workLoop() {
        while (running) {
            try {
                String jobId = redis.opsForList().rightPopAndLeftPush(READY, PROCESSING, Duration.ofSeconds(1));
                if (jobId != null) {
                    handle(jobId);
                }
            } catch (Exception e) {
                if (running) {
                    log.debug("延迟队列 worker 异常: {}", e.getMessage());
                    sleep(300);
                }
            }
        }
    }

    private void handle(String jobId) throws Exception {
        String payloadJson = (String) redis.opsForHash().get(PAYLOAD, jobId);
        if (payloadJson == null) {
            redis.opsForList().remove(PROCESSING, 1, jobId);
            return;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = objectMapper.readValue(payloadJson, Map.class);
        long now = System.currentTimeMillis();
        // 登记“处理中”的可见性截止时间；若进程崩溃，到期后由 tick 的 REQUEUE 搬回 pending
        redis.opsForZSet().add(INFLIGHT, jobId, now + VISIBILITY_TIMEOUT_MS);

        Map<String, Object> status = readStatus(jobId);
        if (status == null) {
            status = new LinkedHashMap<>();
            status.put("jobId", jobId);
        }
        status.put("state", "PROCESSING");
        status.put("workerPort", instanceInfo.port());
        status.put("updatedAt", now);
        writeStatus(jobId, status);

        boolean fail = Boolean.TRUE.equals(payload.get("fail"));
        if (fail) {
            int retries = ((Number) status.getOrDefault("retries", 0)).intValue() + 1;
            status.put("retries", retries);
            if (retries >= MAX_RETRIES) {
                redis.opsForList().remove(PROCESSING, 1, jobId);
                redis.opsForZSet().remove(INFLIGHT, jobId);
                redis.opsForList().leftPush(DEAD, jobId);
                redis.opsForList().trim(DEAD, 0, 49);
                status.put("state", "DEAD");
                status.put("reason", "超过最大重试次数 " + MAX_RETRIES + "，进入死信队列");
                status.put("updatedAt", System.currentTimeMillis());
                writeStatus(jobId, status);
            } else {
                // 不确认（不移出 processing）：等重试退避时间到达后由 tick 搬回 pending
                redis.opsForZSet().add(INFLIGHT, jobId, System.currentTimeMillis() + RETRY_BACKOFF_MS);
                status.put("state", "RETRY_WAIT");
                status.put("lastError", "模拟处理失败（第 " + retries + " 次）");
                status.put("updatedAt", System.currentTimeMillis());
                writeStatus(jobId, status);
            }
            return;
        }

        // 处理成功：确认 = 从 processing 移除
        redis.opsForList().remove(PROCESSING, 1, jobId);
        redis.opsForZSet().remove(INFLIGHT, jobId);
        status.put("state", "DONE");
        status.put("result", "processed: " + payload.get("payload") + " by port " + instanceInfo.port());
        status.put("finishedAt", System.currentTimeMillis());
        status.put("updatedAt", System.currentTimeMillis());
        writeStatus(jobId, status);
    }

    public Map<String, Object> state() {
        long now = System.currentTimeMillis();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());

        List<Map<String, Object>> pending = new ArrayList<>();
        var pendingRange = redis.opsForZSet().rangeWithScores(PENDING, 0, 49);
        if (pendingRange != null) {
            pendingRange.forEach(t -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("jobId", t.getValue());
                long dueAt = t.getScore() == null ? 0 : t.getScore().longValue();
                item.put("dueAt", dueAt);
                item.put("waitMs", Math.max(0, dueAt - now));
                pending.add(item);
            });
        }
        body.put("pending", pending);
        body.put("ready", nullSafe(redis.opsForList().range(READY, 0, 49)));
        body.put("processing", nullSafe(redis.opsForList().range(PROCESSING, 0, 49)));
        body.put("dead", nullSafe(redis.opsForList().range(DEAD, 0, 49)));

        List<Map<String, Object>> inflight = new ArrayList<>();
        var inflightRange = redis.opsForZSet().rangeWithScores(INFLIGHT, 0, 49);
        if (inflightRange != null) {
            inflightRange.forEach(t -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("jobId", t.getValue());
                long at = t.getScore() == null ? 0 : t.getScore().longValue();
                item.put("at", at);
                item.put("inMs", at - now);
                inflight.add(item);
            });
        }
        body.put("inflight", inflight);

        List<Map<String, Object>> jobs = new ArrayList<>();
        Map<Object, Object> statusEntries = redis.opsForHash().entries(STATUS);
        for (Object value : statusEntries.values()) {
            Map<String, Object> parsed = readMap(String.valueOf(value));
            if (parsed != null) {
                jobs.add(parsed);
            }
        }
        jobs.sort(Comparator.comparingLong(m -> -((Number) m.getOrDefault("createdAt", 0L)).longValue()));
        if (jobs.size() > 60) {
            jobs = new ArrayList<>(jobs.subList(0, 60));
        }
        body.put("jobs", jobs);

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("pending", nullSafeLong(redis.opsForZSet().zCard(PENDING)));
        counts.put("ready", nullSafeLong(redis.opsForList().size(READY)));
        counts.put("processing", nullSafeLong(redis.opsForList().size(PROCESSING)));
        counts.put("dead", nullSafeLong(redis.opsForList().size(DEAD)));
        body.put("counts", counts);
        return body;
    }

    public Map<String, Object> reset() {
        redis.delete(List.of(PENDING, READY, PROCESSING, INFLIGHT, PAYLOAD, STATUS, DEAD));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reset", true);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    private Map<String, Object> readStatus(String jobId) {
        Object raw = redis.opsForHash().get(STATUS, jobId);
        return raw == null ? null : readMap(String.valueOf(raw));
    }

    private void writeStatus(String jobId, Map<String, Object> status) {
        redis.opsForHash().put(STATUS, jobId, writeJson(status));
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

    private static List<String> nullSafe(List<String> list) {
        return list == null ? List.of() : list;
    }

    private static long nullSafeLong(Long value) {
        return value == null ? 0 : value;
    }

    private static long longVal(Map<String, Object> request, String key, long defaultValue) {
        Object v = request.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " 需为数字");
        }
    }
}
