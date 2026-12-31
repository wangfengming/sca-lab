package cn.wfm.lab.service.sentinel;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderWork;
import cn.wfm.lab.service.discovery.ProviderClient;
import cn.wfm.lab.service.sentinel.SentinelDtos.HelloResponse;
import cn.wfm.lab.service.sentinel.SentinelDtos.SlowResponse;
import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import org.springframework.stereotype.Service;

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
    public HelloResponse hello(long slowMs) {
        long start = System.currentTimeMillis();
        sleep(Math.max(0, Math.min(slowMs, 5000)));
        return HelloResponse.builder()
                .ok(true)
                .resource(SentinelRuleService.RES_HELLO)
                .instancePort(instanceInfo.port())
                .slowMs(slowMs)
                .elapsedMs(System.currentTimeMillis() - start)
                .build();
    }

    public HelloResponse helloBlocked(long slowMs, BlockException ex) {
        return blockedHello(ex);
    }

    @SentinelResource(
            value = SentinelRuleService.RES_SLOW,
            blockHandler = "slowBlocked",
            fallback = "slowFallback")
    public SlowResponse slow(long slowMs) {
        ApiResponse<ProviderWork> resp = providerClient.work(slowMs, false);
        if (resp == null || resp.code() != ApiResponse.CODE_OK || resp.data() == null) {
            throw new IllegalStateException(
                    "provider 调用失败: " + (resp == null ? "空响应" : resp.msg()));
        }
        ProviderWork data = resp.data();
        return SlowResponse.builder()
                .ok(true)
                .resource(SentinelRuleService.RES_SLOW)
                .calledByPort(instanceInfo.port())
                .instanceId(data.instanceId())
                .port(data.port())
                .host(data.host())
                .timestamp(data.timestamp())
                .workedMs(data.workedMs())
                .clientElapsedMs(slowMs)
                .build();
    }

    public SlowResponse slowBlocked(long slowMs, BlockException ex) {
        return blockedSlow(ex);
    }

    public SlowResponse slowFallback(long slowMs, Throwable t) {
        return SlowResponse.builder()
                .ok(false)
                .degraded(true)
                .resource(SentinelRuleService.RES_SLOW)
                .instancePort(instanceInfo.port())
                .reason(t.getClass().getSimpleName() + ": " + t.getMessage())
                .build();
    }

    private HelloResponse blockedHello(BlockException ex) {
        return HelloResponse.builder()
                .ok(false)
                .blocked(true)
                .resource(SentinelRuleService.RES_HELLO)
                .scene("hello")
                .instancePort(instanceInfo.port())
                .exception(ex.getClass().getSimpleName())
                .message("被 Sentinel 拦截：" + ex.getClass().getSimpleName())
                .build();
    }

    private SlowResponse blockedSlow(BlockException ex) {
        return SlowResponse.builder()
                .ok(false)
                .blocked(true)
                .resource(SentinelRuleService.RES_SLOW)
                .scene("slow")
                .instancePort(instanceInfo.port())
                .exception(ex.getClass().getSimpleName())
                .message("被 Sentinel 拦截：" + ex.getClass().getSimpleName())
                .build();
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
