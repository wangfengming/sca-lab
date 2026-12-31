package cn.wfm.lab.service.mq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;

import cn.wfm.lab.service.config.InstanceInfo;

/**
 * 通过 StreamBridge 往 RocketMQ 主题 lab-mq-topic 发消息；
 * 与 Redis Stream 实验对照理解“生产者等确认 / 消费者 ack / 重试 / 幂等”。
 */
@Service
public class RocketMqService {

    private static final String SENT_LIST = "lab:mq:sent";
    private static final String RECEIVED_LIST = "lab:mq:received";
    private static final String RECEIVED_COUNT = "lab:mq:received-count";

    private final StreamBridge streamBridge;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;

    public RocketMqService(StreamBridge streamBridge, StringRedisTemplate redis, ObjectMapper objectMapper,
                           InstanceInfo instanceInfo) {
        this.streamBridge = streamBridge;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
    }

    public Map<String, Object> send(Map<String, Object> request) {
        String content = String.valueOf(request.getOrDefault("content", "")).trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("content 不能为空");
        }
        boolean failOnce = Boolean.parseBoolean(String.valueOf(request.getOrDefault("failOnce", false)));
        String id = "mq-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("id", id);
        msg.put("content", content);
        msg.put("failOnce", failOnce);
        msg.put("sentAt", System.currentTimeMillis());
        msg.put("fromPort", instanceInfo.port());

        long start = System.currentTimeMillis();
        boolean sent;
        try {
            sent = streamBridge.send("labMqOut-0", objectMapper.writeValueAsString(msg));
        } catch (Exception e) {
            throw new IllegalStateException("发送 RocketMQ 失败: " + e.getMessage(), e);
        }
        long elapsedMs = System.currentTimeMillis() - start;
        if (!sent) {
            throw new IllegalStateException("StreamBridge.send 返回 false（消息未发送成功）");
        }

        Map<String, Object> log = new LinkedHashMap<>(msg);
        log.put("elapsedMs", elapsedMs);
        try {
            redis.opsForList().leftPush(SENT_LIST, objectMapper.writeValueAsString(log));
            redis.opsForList().trim(SENT_LIST, 0, 29);
        } catch (Exception ignored) {
            // 记录日志失败不影响发送结果
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("sent", true);
        body.put("elapsedMs", elapsedMs);
        body.put("destination", "lab-mq-topic");
        body.put("failOnce", failOnce);
        body.put("instancePort", instanceInfo.port());
        body.put("message", "已通过 StreamBridge 发送到 RocketMQ（同步等待 broker 确认后返回）");
        return body;
    }

    public Map<String, Object> state() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("sent", readList(SENT_LIST));
        body.put("received", readList(RECEIVED_LIST));
        String count = redis.opsForValue().get(RECEIVED_COUNT);
        body.put("receivedCount", count == null ? 0 : Long.parseLong(count));
        return body;
    }

    public Map<String, Object> reset() {
        redis.delete(List.of(SENT_LIST, RECEIVED_LIST, RECEIVED_COUNT));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reset", true);
        return body;
    }

    private List<Map<String, Object>> readList(String key) {
        List<Map<String, Object>> list = new ArrayList<>();
        List<String> raw = redis.opsForList().range(key, 0, 29);
        if (raw != null) {
            for (String s : raw) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> parsed = objectMapper.readValue(s, Map.class);
                    list.add(parsed);
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        return list;
    }
}
