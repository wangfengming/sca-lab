package cn.wfm.lab.service.configcenter;

import java.util.List;
import lombok.Builder;

/** configcenter 域的请求 DTO 与响应 VO。 */
public final class ConfigDtos {

    private ConfigDtos() {}

    @Builder
    public record ConfigPublishRequest(String greeting, Boolean l1Enabled, Long cacheTtlSeconds) {}

    @Builder
    public record DynamicConfigView(String greeting, boolean l1Enabled, long cacheTtlSeconds) {}

    @Builder
    public record RefreshView(int count, long lastRefreshAt, List<String> lastChangedKeys) {}

    @Builder
    public record ConfigCurrentResponse(
            int instancePort,
            String instanceId,
            String dataId,
            String group,
            DynamicConfigView config,
            RefreshView refresh,
            String rawContent) {}

    @Builder
    public record ConfigPublishResponse(String published, int instancePort, String message) {}
}
