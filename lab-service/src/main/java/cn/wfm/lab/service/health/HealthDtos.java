package cn.wfm.lab.service.health;

import lombok.Builder;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** health 域的响应 VO。 */
public final class HealthDtos {

    private HealthDtos() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record ComponentCheck(boolean ok, String error) {
    }

    @Builder
    public record HealthResponse(String status, String service, long timestamp, int instancePort, String instanceId,
                                 Map<String, ComponentCheck> components) {
    }
}
