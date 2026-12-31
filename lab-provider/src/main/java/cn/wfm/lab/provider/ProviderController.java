package cn.wfm.lab.provider;

import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/provider")
public class ProviderController {

    private static final String INSTANCE_ID = UUID.randomUUID().toString().substring(0, 8);
    // InetAddress.getLocalHost() 在部分系统（尤其 macOS）会触发反向 DNS，并发请求下会互相阻塞；
    // 主机名在启动时解析一次即可，不要在请求路径里反复调用。
    private static final String HOST_NAME = resolveHostName();

    @Value("${server.port}")
    private int port;

    @GetMapping("/info")
    public ApiResponse<ProviderInfo> info() {
        return ApiResponse.ok(infoData());
    }

    /** 模拟耗时调用，ms 由调用方指定；fail=true 时抛错，用来观察 Feign 熔断/降级。 */
    @GetMapping("/work")
    public ApiResponse<ProviderWork> work(
            @RequestParam(defaultValue = "0") long ms,
            @RequestParam(defaultValue = "false") boolean fail) {
        if (ms > 0) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (fail) {
            throw new IllegalStateException("provider 模拟业务异常");
        }
        ProviderInfo info = infoData();
        return ApiResponse.ok(
                ProviderWork.builder()
                        .instanceId(info.instanceId())
                        .port(info.port())
                        .host(info.host())
                        .timestamp(info.timestamp())
                        .workedMs(ms)
                        .build());
    }

    private ProviderInfo infoData() {
        return ProviderInfo.builder()
                .instanceId(INSTANCE_ID)
                .port(port)
                .host(HOST_NAME)
                .timestamp(Instant.now().toEpochMilli())
                .build();
    }

    private static String resolveHostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
