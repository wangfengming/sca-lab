package cn.wfm.lab.service.mq;

import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.mq.MqDtos.MqMessage;
import cn.wfm.lab.service.mq.MqDtos.MqReceivedLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Spring Cloud Stream + RocketMQ binder 的函数式消费者。 绑定名默认是 {@code <functionName>-in-0}（application.yml
 * 中配置了 labMqIn-in-0）。
 */
@Configuration
public class RocketMqLabConfig {

    private static final Logger log = LoggerFactory.getLogger(RocketMqLabConfig.class);

    @Bean
    public Consumer<String> labMqIn(
            ObjectMapper objectMapper, StringRedisTemplate redis, InstanceInfo instanceInfo) {
        return body -> {
            try {
                MqMessage msg = objectMapper.readValue(body, MqMessage.class);
                String id = msg.id();
                boolean failOnce = msg.failOnce();

                // 模拟消费失败一次：抛异常会触发 RocketMQ 的 RECONSUME_LATER（延迟重投）
                if (failOnce
                        && Boolean.TRUE.equals(
                                redis.opsForValue()
                                        .setIfAbsent(
                                                "lab:mq:fail:" + id,
                                                "1",
                                                Duration.ofMinutes(10)))) {
                    record(
                            redis,
                            objectMapper,
                            MqReceivedLog.builder()
                                    .id(id)
                                    .content(msg.content())
                                    .failOnce(true)
                                    .consumerPort(instanceInfo.port())
                                    .receivedAt(System.currentTimeMillis())
                                    .status("FAILED_ONCE（等待 RocketMQ 重投）")
                                    .build());
                    throw new IllegalStateException("模拟 MQ 消费失败，等待 broker 重投");
                }

                record(
                        redis,
                        objectMapper,
                        MqReceivedLog.builder()
                                .id(id)
                                .content(msg.content())
                                .failOnce(failOnce)
                                .consumerPort(instanceInfo.port())
                                .receivedAt(System.currentTimeMillis())
                                .status("RECEIVED")
                                .build());
                redis.opsForValue().increment("lab:mq:received-count");
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("消费 RocketMQ 消息失败", e);
            }
        };
    }

    private void record(StringRedisTemplate redis, ObjectMapper objectMapper, MqReceivedLog entry) {
        try {
            String listKey = "lab:mq:received";
            redis.opsForList().leftPush(listKey, objectMapper.writeValueAsString(entry));
            redis.opsForList().trim(listKey, 0, 29);
        } catch (Exception e) {
            log.warn("记录 MQ 消费日志失败: {}", e.getMessage());
        }
    }
}
