package cn.wfm.lab.service.mq;

import java.util.List;
import lombok.Builder;

/** mq 域的请求 DTO、消息体与响应 VO。 */
public final class MqDtos {

    private MqDtos() {}

    @Builder
    public record MqSendRequest(String content, Boolean failOnce) {
        public MqSendRequest {
            content = content == null ? "" : content.trim();
            failOnce = failOnce != null && failOnce;
        }
    }

    /** RocketMQ 消息体（生产与消费共用）。 */
    @Builder
    public record MqMessage(
            String id, String content, boolean failOnce, long sentAt, int fromPort) {}

    @Builder
    public record MqSentLog(
            String id,
            String content,
            boolean failOnce,
            long sentAt,
            int fromPort,
            long elapsedMs) {}

    @Builder
    public record MqReceivedLog(
            String id,
            String content,
            boolean failOnce,
            int consumerPort,
            long receivedAt,
            String status) {}

    @Builder
    public record MqSendResponse(
            String id,
            boolean sent,
            long elapsedMs,
            String destination,
            boolean failOnce,
            int instancePort,
            String message) {}

    @Builder
    public record MqStateResponse(
            int instancePort,
            List<MqSentLog> sent,
            List<MqReceivedLog> received,
            long receivedCount) {}
}
