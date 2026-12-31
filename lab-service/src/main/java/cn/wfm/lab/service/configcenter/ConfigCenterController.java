package cn.wfm.lab.service.configcenter;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.DynamicConfig;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.config.RefreshTracker;

@RestController
@RequestMapping("/api/config")
public class ConfigCenterController {

    private final ConfigCenterService configCenterService;
    private final DynamicConfig dynamicConfig;
    private final RefreshTracker refreshTracker;
    private final InstanceInfo instanceInfo;

    public ConfigCenterController(ConfigCenterService configCenterService, DynamicConfig dynamicConfig,
                                  RefreshTracker refreshTracker, InstanceInfo instanceInfo) {
        this.configCenterService = configCenterService;
        this.dynamicConfig = dynamicConfig;
        this.refreshTracker = refreshTracker;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/current")
    public Map<String, Object> current() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("instanceId", instanceInfo.instanceId());
        body.put("dataId", ConfigCenterService.DATA_ID);
        body.put("group", ConfigCenterService.GROUP);

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("greeting", dynamicConfig.getGreeting());
        config.put("l1Enabled", dynamicConfig.isL1Enabled());
        config.put("cacheTtlSeconds", dynamicConfig.getCacheTtlSeconds());
        body.put("config", config);

        body.put("refresh", refreshTracker.view());
        body.put("rawContent", configCenterService.read());
        return body;
    }

    @PostMapping("/publish")
    public Map<String, Object> publish(@RequestBody Map<String, Object> request) {
        String greeting = String.valueOf(request.getOrDefault("greeting", dynamicConfig.getGreeting()));
        boolean l1Enabled = Boolean.parseBoolean(String.valueOf(request.getOrDefault("l1Enabled", dynamicConfig.isL1Enabled())));
        long ttl = Long.parseLong(String.valueOf(request.getOrDefault("cacheTtlSeconds", dynamicConfig.getCacheTtlSeconds())));
        if (ttl < 5 || ttl > 3600) {
            throw new IllegalArgumentException("cacheTtlSeconds 需在 5 ~ 3600 之间");
        }
        StringBuilder content = new StringBuilder();
        content.append("lab.dynamic.greeting=").append(greeting.replace("\r", " ").replace("\n", " ")).append('\n');
        content.append("lab.dynamic.l1-enabled=").append(l1Enabled).append('\n');
        content.append("lab.dynamic.cache-ttl-seconds=").append(ttl).append('\n');

        String published = configCenterService.publish(content.toString());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("published", published);
        body.put("instancePort", instanceInfo.port());
        body.put("message", "已写入 Nacos，所有 lab-service 实例会在约 1 秒内收到配置变更并刷新 @RefreshScope Bean");
        return body;
    }
}
