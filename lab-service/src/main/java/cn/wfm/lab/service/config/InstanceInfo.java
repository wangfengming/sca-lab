package cn.wfm.lab.service.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 当前服务实例的身份：端口 + 启动时生成的短 ID，前端用它区分多实例。 */
@Component
public class InstanceInfo {

    private final String instanceId = UUID.randomUUID().toString().substring(0, 8);

    @Value("${server.port}")
    private int port;

    public int port() {
        return port;
    }

    public String instanceId() {
        return instanceId;
    }

    public Map<String, Object> view() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", port);
        body.put("instanceId", instanceId);
        return body;
    }
}
