package cn.wfm.lab.service.sentinel;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import lombok.Builder;

/** sentinel 域的请求 DTO 与响应 VO。 */
public final class SentinelDtos {

    private SentinelDtos() {}

    @Builder
    public record FlowRuleRequest(Double qps) {
        public FlowRuleRequest {
            if (qps == null) {
                qps = 2.0;
            }
        }
    }

    @Builder
    public record DegradeRuleRequest(
            Double rtMs, Integer timeWindowSeconds, Integer minRequestAmount) {
        public DegradeRuleRequest {
            if (rtMs == null) {
                rtMs = 200.0;
            }
            if (timeWindowSeconds == null) {
                timeWindowSeconds = 5;
            }
            if (minRequestAmount == null) {
                minRequestAmount = 3;
            }
        }
    }

    @Builder
    public record FlowRuleView(
            String resource, String grade, double count, String controlBehavior) {}

    @Builder
    public record DegradeRuleView(
            String resource,
            String grade,
            double rtMs,
            int timeWindowSeconds,
            int minRequestAmount,
            int statIntervalMs,
            double slowRatioThreshold) {}

    @Builder
    public record RulesResponse(
            List<FlowRuleView> flowRules,
            List<DegradeRuleView> degradeRules,
            Integer instancePort) {
        public RulesResponse withInstancePort(int port) {
            return RulesResponse.builder()
                    .flowRules(flowRules)
                    .degradeRules(degradeRules)
                    .instancePort(port)
                    .build();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record HelloResponse(
            boolean ok,
            Boolean blocked,
            String resource,
            String scene,
            Integer instancePort,
            Long slowMs,
            Long elapsedMs,
            String exception,
            String message) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record SlowResponse(
            boolean ok,
            Boolean blocked,
            Boolean degraded,
            String resource,
            String scene,
            Integer instancePort,
            Integer calledByPort,
            String exception,
            String message,
            String reason,
            String instanceId,
            Integer port,
            String host,
            Long timestamp,
            Long workedMs,
            Long clientElapsedMs) {}
}
