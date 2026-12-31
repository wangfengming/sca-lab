package cn.wfm.lab.provider;

import java.net.InetAddress;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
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

    @Value("${server.port}")
    private int port;

    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", INSTANCE_ID);
        body.put("port", port);
        body.put("host", hostName());
        body.put("timestamp", Instant.now().toEpochMilli());
        return body;
    }

    /** 模拟耗时调用，ms 由调用方指定；fail=true 时抛错，用来观察 Feign 熔断/降级。 */
    @GetMapping("/work")
    public Map<String, Object> work(@RequestParam(defaultValue = "0") long ms,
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
        Map<String, Object> body = info();
        body.put("workedMs", ms);
        return body;
    }

    private String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
