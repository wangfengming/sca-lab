package cn.wfm.lab.service.configcenter;

import cn.wfm.lab.service.config.DynamicConfig;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.config.RefreshTracker;
import cn.wfm.lab.service.configcenter.ConfigDtos.ConfigCurrentResponse;
import cn.wfm.lab.service.configcenter.ConfigDtos.ConfigPublishRequest;
import cn.wfm.lab.service.configcenter.ConfigDtos.ConfigPublishResponse;
import cn.wfm.lab.service.configcenter.ConfigDtos.DynamicConfigView;
import cn.wfm.lab.service.configcenter.ConfigDtos.RefreshView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/config")
public class ConfigCenterController {

    private final ConfigCenterService configCenterService;
    private final DynamicConfig dynamicConfig;
    private final RefreshTracker refreshTracker;
    private final InstanceInfo instanceInfo;

    public ConfigCenterController(
            ConfigCenterService configCenterService,
            DynamicConfig dynamicConfig,
            RefreshTracker refreshTracker,
            InstanceInfo instanceInfo) {
        this.configCenterService = configCenterService;
        this.dynamicConfig = dynamicConfig;
        this.refreshTracker = refreshTracker;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/current")
    public ConfigCurrentResponse current() {
        DynamicConfigView config =
                DynamicConfigView.builder()
                        .greeting(dynamicConfig.getGreeting())
                        .l1Enabled(dynamicConfig.isL1Enabled())
                        .cacheTtlSeconds(dynamicConfig.getCacheTtlSeconds())
                        .build();
        RefreshView refresh =
                RefreshView.builder()
                        .count(refreshTracker.count())
                        .lastRefreshAt(refreshTracker.lastRefreshAt())
                        .lastChangedKeys(refreshTracker.lastChangedKeys())
                        .build();
        return ConfigCurrentResponse.builder()
                .instancePort(instanceInfo.port())
                .instanceId(instanceInfo.instanceId())
                .dataId(ConfigCenterService.DATA_ID)
                .group(ConfigCenterService.GROUP)
                .config(config)
                .refresh(refresh)
                .rawContent(configCenterService.read())
                .build();
    }

    @PostMapping("/publish")
    public ConfigPublishResponse publish(@RequestBody ConfigPublishRequest request) {
        String greeting =
                request.greeting() != null ? request.greeting() : dynamicConfig.getGreeting();
        boolean l1Enabled =
                request.l1Enabled() != null ? request.l1Enabled() : dynamicConfig.isL1Enabled();
        long ttl =
                request.cacheTtlSeconds() != null
                        ? request.cacheTtlSeconds()
                        : dynamicConfig.getCacheTtlSeconds();
        if (ttl < 5 || ttl > 3600) {
            throw new IllegalArgumentException("cacheTtlSeconds 需在 5 ~ 3600 之间");
        }
        StringBuilder content = new StringBuilder();
        content.append("lab.dynamic.greeting=")
                .append(greeting.replace("\r", " ").replace("\n", " "))
                .append('\n');
        content.append("lab.dynamic.l1-enabled=").append(l1Enabled).append('\n');
        content.append("lab.dynamic.cache-ttl-seconds=").append(ttl).append('\n');

        String published = configCenterService.publish(content.toString());

        return ConfigPublishResponse.builder()
                .published(published)
                .instancePort(instanceInfo.port())
                .message("已写入 Nacos，所有 lab-service 实例会在约 1 秒内收到配置变更并刷新 @RefreshScope Bean")
                .build();
    }
}
