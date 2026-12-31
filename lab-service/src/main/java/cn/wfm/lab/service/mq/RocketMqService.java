package cn.wfm.lab.service.mq;

import cn.wfm.lab.service.common.OperationResult;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.mq.MqDtos.MqMessage;
import cn.wfm.lab.service.mq.MqDtos.MqReceivedLog;
import cn.wfm.lab.service.mq.MqDtos.MqSendRequest;
import cn.wfm.lab.service.mq.MqDtos.MqSendResponse;
import cn.wfm.lab.service.mq.MqDtos.MqSentLog;
import cn.wfm.lab.service.mq.MqDtos.MqStateResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** 通过 StreamBridge 往 RocketMQ 主题 lab-mq-topic 发消息； 展示“生产者等确认 / 消费者 ACK / 消费异常重投 / 幂等”的语义。 */
@Service
public class RocketMqService {

    private static final String SENT_LIST = "lab:mq:sent";
    private static final String RECEIVED_LIST = "lab:mq:received";
    private static final String RECEIVED_COUNT = "lab:mq:received-count";

    private final StreamBridge streamBridge;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final InstanceInfo instanceInfo;

    public RocketMqService(
            StreamBridge streamBridge,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            InstanceInfo instanceInfo) {
        this.streamBridge = streamBridge;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.instanceInfo = instanceInfo;
    }

    public MqSendResponse send(MqSendRequest request) {
        String content = request.content();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("content 不能为空");
        }
        boolean failOnce = request.failOnce();
        String id = "mq-" + UUID.randomUUID().toString().substring(0, 8);
        MqMessage msg =
                MqMessage.builder()
                        .id(id)
                        .content(content)
                        .failOnce(failOnce)
                        .sentAt(System.currentTimeMillis())
                        .fromPort(instanceInfo.port())
                        .build();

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

        MqSentLog log =
                MqSentLog.builder()
                        .id(id)
                        .content(content)
                        .failOnce(failOnce)
                        .sentAt(msg.sentAt())
                        .fromPort(msg.fromPort())
                        .elapsedMs(elapsedMs)
                        .build();
        try {
            redis.opsForList().leftPush(SENT_LIST, objectMapper.writeValueAsString(log));
            redis.opsForList().trim(SENT_LIST, 0, 29);
        } catch (Exception ignored) {
            // 记录日志失败不影响发送结果
        }

        return MqSendResponse.builder()
                .id(id)
                .sent(true)
                .elapsedMs(elapsedMs)
                .destination("lab-mq-topic")
                .failOnce(failOnce)
                .instancePort(instanceInfo.port())
                .message("已通过 StreamBridge 发送到 RocketMQ（同步等待 broker 确认后返回）")
                .build();
    }

    public MqStateResponse state() {
        List<MqSentLog> sent = readList(SENT_LIST, MqSentLog.class);
        List<MqReceivedLog> received = readList(RECEIVED_LIST, MqReceivedLog.class);
        String count = redis.opsForValue().get(RECEIVED_COUNT);
        return MqStateResponse.builder()
                .instancePort(instanceInfo.port())
                .sent(sent)
                .received(received)
                .receivedCount(count == null ? 0 : Long.parseLong(count))
                .build();
    }

    public OperationResult reset() {
        redis.delete(List.of(SENT_LIST, RECEIVED_LIST, RECEIVED_COUNT));
        return OperationResult.ok(instanceInfo.port());
    }

    private <T> List<T> readList(String key, Class<T> type) {
        List<T> list = new java.util.ArrayList<>();
        List<String> raw = redis.opsForList().range(key, 0, 29);
        if (raw != null) {
            for (String s : raw) {
                try {
                    list.add(objectMapper.readValue(s, type));
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        return list;
    }
}
