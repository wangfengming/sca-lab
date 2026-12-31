package cn.wfm.lab.service.health;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;
import lombok.Builder;

/** health 域的响应 VO。 */
public final class HealthDtos {

    private HealthDtos() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record ComponentCheck(boolean ok, String error) {}

    @Builder
    public record HealthResponse(
            String status,
            String service,
            long timestamp,
            int instancePort,
            String instanceId,
            Map<String, ComponentCheck> components) {}
}
