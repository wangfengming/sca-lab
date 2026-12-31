package cn.wfm.lab.service.discovery;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderInfo;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderWork;

/** OpenFeign 客户端：按服务名 lab-provider 从 Nacos 拉实例，由 LoadBalancer 做轮询。 */
@FeignClient(name = "lab-provider", fallbackFactory = ProviderClientFallbackFactory.class)
public interface ProviderClient {

    @GetMapping("/api/provider/info")
    ApiResponse<ProviderInfo> info();

    @GetMapping("/api/provider/work")
    ApiResponse<ProviderWork> work(@RequestParam("ms") long ms, @RequestParam("fail") boolean fail);
}
