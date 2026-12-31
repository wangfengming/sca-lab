package cn.wfm.lab.service.discovery;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import org.springframework.cloud.openfeign.FallbackFactory;

import cn.wfm.lab.service.config.InstanceInfo;

/** Feign 降级：provider 不可用 / 调用异常时由 SentinelFeign 创建这个兜底实现。 */
@Component
public class ProviderClientFallbackFactory implements FallbackFactory<ProviderClient> {

    private final InstanceInfo instanceInfo;

    public ProviderClientFallbackFactory(InstanceInfo instanceInfo) {
        this.instanceInfo = instanceInfo;
    }

    @Override
    public ProviderClient create(Throwable cause) {
        return new ProviderClient() {
            @Override
            public Map<String, Object> info() {
                return fallback(cause);
            }

            @Override
            public Map<String, Object> work(long ms, boolean fail) {
                Map<String, Object> body = fallback(cause);
                body.put("workedMs", ms);
                return body;
            }
        };
    }

    private Map<String, Object> fallback(Throwable cause) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fallback", true);
        body.put("reason", cause == null ? "unknown" : cause.getClass().getSimpleName() + ": " + cause.getMessage());
        body.put("servedByPort", instanceInfo.port());
        return body;
    }
}
