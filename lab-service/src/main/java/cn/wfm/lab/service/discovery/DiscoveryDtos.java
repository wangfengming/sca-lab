package cn.wfm.lab.service.discovery;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import lombok.Builder;

/** discovery 域的跨服务 DTO 与接口出参。 */
public final class DiscoveryDtos {

    private DiscoveryDtos() {}

    /** 对应 lab-provider /api/provider/info 的 data。 */
    @Builder
    public record ProviderInfo(String instanceId, int port, String host, long timestamp) {}

    /** 对应 lab-provider /api/provider/work 的 data。 */
    @Builder
    public record ProviderWork(
            String instanceId, int port, String host, long timestamp, long workedMs) {}

    @Builder
    public record ServiceInstanceView(
            String instanceId,
            String serviceId,
            String host,
            int port,
            String uri,
            Map<String, String> metadata,
            String healthy) {}

    @Builder
    public record InstancesResponse(
            int instancePort,
            String instanceId,
            List<String> services,
            @JsonProperty("lab-service") List<ServiceInstanceView> labService,
            @JsonProperty("lab-provider") List<ServiceInstanceView> labProvider) {}

    @Builder
    public record FeignCall(
            int round, boolean fallback, Integer port, String instanceId, String reason) {}

    @Builder
    public record FeignResponse(
            int instancePort,
            int times,
            List<FeignCall> calls,
            List<Integer> distinctPorts,
            int fallbackCount) {}

    @Builder
    public record WorkResponse(
            String instanceId,
            int port,
            String host,
            long timestamp,
            long workedMs,
            int calledByPort) {}
}
