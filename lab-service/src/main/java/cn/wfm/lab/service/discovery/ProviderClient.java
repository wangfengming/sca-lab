package cn.wfm.lab.service.discovery;

import java.util.Map;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** OpenFeign 客户端：按服务名 lab-provider 从 Nacos 拉实例，由 LoadBalancer 做轮询。 */
@FeignClient(name = "lab-provider", fallbackFactory = ProviderClientFallbackFactory.class)
public interface ProviderClient {

    @GetMapping("/api/provider/info")
    Map<String, Object> info();

    @GetMapping("/api/provider/work")
    Map<String, Object> work(@RequestParam("ms") long ms, @RequestParam("fail") boolean fail);
}
