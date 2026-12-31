package cn.wfm.lab.service.delay;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import lombok.Builder;

/** delay 域的请求 DTO 与响应 VO。 */
public final class DelayDtos {

    private DelayDtos() {}

    @Builder
    public record DelayJobRequest(Long delayMs, String payload, Boolean fail) {
        public DelayJobRequest {
            if (delayMs == null) {
                delayMs = 1000L;
            }
            if (payload == null) {
                payload = "hello";
            }
            if (fail == null) {
                fail = false;
            }
        }
    }

    @Builder
    public record DelayEnqueueResponse(
            String jobId, long dueAt, long delayMs, boolean fail, int instancePort) {}

    @Builder
    public record PendingJobView(String jobId, long dueAt, long waitMs) {}

    @Builder
    public record InflightJobView(String jobId, long at, long inMs) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record DelayJobView(
            String jobId,
            String payload,
            Boolean fail,
            Long delayMs,
            String state,
            Integer retries,
            Long createdAt,
            Long dueAt,
            Long updatedAt,
            Integer instancePort,
            Integer workerPort,
            String result,
            String reason,
            String lastError,
            String note,
            Long finishedAt) {}

    @Builder
    public record DelayCounts(long pending, long ready, long processing, long dead) {}

    @Builder
    public record DelayStateResponse(
            int instancePort,
            List<PendingJobView> pending,
            List<String> ready,
            List<String> processing,
            List<String> dead,
            List<InflightJobView> inflight,
            List<DelayJobView> jobs,
            DelayCounts counts) {}
}
