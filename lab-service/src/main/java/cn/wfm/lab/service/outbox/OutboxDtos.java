package cn.wfm.lab.service.outbox;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;

/** outbox 域的请求 DTO、事件消息 DTO 与响应 VO。数据库字段沿用 snake_case 的 JSON 属性名。 */
public final class OutboxDtos {

    private OutboxDtos() {}

    @Builder
    public record OutboxOrderRequest(String bizId, BigDecimal amount, Boolean simulateSendFail) {
        public OutboxOrderRequest {
            if (amount == null) {
                amount = new BigDecimal("99.00");
            }
            if (simulateSendFail == null) {
                simulateSendFail = false;
            }
        }
    }

    /** lab_outbox.payload 与 MQ 消息体。 */
    @Builder
    public record OutboxEvent(
            String eventId, String bizId, BigDecimal amount, boolean simulateFail) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record OrderView(
            long id,
            @JsonProperty("biz_id") String bizId,
            BigDecimal amount,
            String status,
            @JsonProperty("created_at") LocalDateTime createdAt,
            @JsonProperty("updated_at") LocalDateTime updatedAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record OutboxView(
            long id,
            @JsonProperty("event_id") String eventId,
            String topic,
            String status,
            int attempts,
            @JsonProperty("created_at") LocalDateTime createdAt,
            @JsonProperty("sent_at") LocalDateTime sentAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record EventView(
            long id,
            @JsonProperty("event_id") String eventId,
            @JsonProperty("biz_id") String bizId,
            BigDecimal amount,
            @JsonProperty("processed_at") LocalDateTime processedAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record ConsumeLogView(
            long id,
            @JsonProperty("event_id") String eventId,
            String consumer,
            String status,
            @JsonProperty("consumed_at") LocalDateTime consumedAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record OutboxCreateResponse(
            boolean duplicateRequest,
            OrderView order,
            String eventId,
            int instancePort,
            String message) {}

    @Builder
    public record OutboxStateResponse(
            int instancePort,
            List<OrderView> orders,
            List<OutboxView> outboxes,
            List<EventView> events,
            List<ConsumeLogView> consumeLogs,
            long duplicateSkipped,
            long pendingOutboxCount) {}

    @Builder
    public record OutboxRedeliverResponse(
            boolean redelivered, String eventId, int instancePort, String message) {}
}
