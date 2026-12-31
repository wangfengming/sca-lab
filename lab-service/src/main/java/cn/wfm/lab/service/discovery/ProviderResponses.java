package cn.wfm.lab.service.discovery;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * lab-provider 的成功响应是统一响应体 {code,msg,data}；Feign 降级时 fallbackFactory 返回的是扁平 Map。
 * 调用 provider 的地方统一用这里解包，避免把 provider 的 {code,msg,data} 嵌套进本服务响应。
 */
public final class ProviderResponses {

    private ProviderResponses() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> unwrap(Map<String, Object> raw) {
        if (raw != null && raw.containsKey("code") && raw.get("data") instanceof Map<?, ?> data) {
            Map<String, Object> unwrapped = new LinkedHashMap<>();
            ((Map<Object, Object>) data).forEach((k, v) -> unwrapped.put(String.valueOf(k), v));
            return unwrapped;
        }
        return raw == null ? new LinkedHashMap<>() : raw;
    }
}
