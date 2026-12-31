package cn.wfm.lab.service.sentinel;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;

import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.discovery.ProviderClient;
import cn.wfm.lab.service.discovery.ProviderResponses;

/** 被 Sentinel 保护的资源方法；blockHandler / fallback 必须与被保护方法签名一致（末尾多一个异常参数）。 */
@Service
public class SentinelDemoService {

    private final InstanceInfo instanceInfo;
    private final ProviderClient providerClient;

    public SentinelDemoService(InstanceInfo instanceInfo, ProviderClient providerClient) {
        this.instanceInfo = instanceInfo;
        this.providerClient = providerClient;
    }

    @SentinelResource(value = SentinelRuleService.RES_HELLO, blockHandler = "helloBlocked")
    public Map<String, Object> hello(long slowMs) {
        long start = System.currentTimeMillis();
        sleep(Math.max(0, Math.min(slowMs, 5000)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("resource", SentinelRuleService.RES_HELLO);
        body.put("instancePort", instanceInfo.port());
        body.put("slowMs", slowMs);
        body.put("elapsedMs", System.currentTimeMillis() - start);
        return body;
    }

    public Map<String, Object> helloBlocked(long slowMs, BlockException ex) {
        return blocked(SentinelRuleService.RES_HELLO, "hello", ex);
    }

    @SentinelResource(value = SentinelRuleService.RES_SLOW, blockHandler = "slowBlocked", fallback = "slowFallback")
    public Map<String, Object> slow(long slowMs) {
        Map<String, Object> result = new LinkedHashMap<>(ProviderResponses.unwrap(providerClient.work(slowMs, false)));
        result.put("ok", true);
        result.put("resource", SentinelRuleService.RES_SLOW);
        result.put("calledByPort", instanceInfo.port());
        result.put("clientElapsedMs", slowMs);
        return result;
    }

    public Map<String, Object> slowBlocked(long slowMs, BlockException ex) {
        return blocked(SentinelRuleService.RES_SLOW, "slow", ex);
    }

    public Map<String, Object> slowFallback(long slowMs, Throwable t) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("degraded", true);
        body.put("resource", SentinelRuleService.RES_SLOW);
        body.put("instancePort", instanceInfo.port());
        body.put("reason", t.getClass().getSimpleName() + ": " + t.getMessage());
        return body;
    }

    private Map<String, Object> blocked(String resource, String scene, BlockException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("blocked", true);
        body.put("resource", resource);
        body.put("scene", scene);
        body.put("instancePort", instanceInfo.port());
        body.put("exception", ex.getClass().getSimpleName());
        body.put("message", "被 Sentinel 拦截：" + ex.getClass().getSimpleName());
        return body;
    }

    private void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
