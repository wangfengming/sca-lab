package cn.wfm.lab.service.discovery;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.discovery.DiscoveryDtos.FeignCall;
import cn.wfm.lab.service.discovery.DiscoveryDtos.FeignResponse;
import cn.wfm.lab.service.discovery.DiscoveryDtos.InstancesResponse;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderInfo;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderWork;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ServiceInstanceView;
import cn.wfm.lab.service.discovery.DiscoveryDtos.WorkResponse;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryController {

    private final DiscoveryClient discoveryClient;
    private final ProviderClient providerClient;
    private final InstanceInfo instanceInfo;

    public DiscoveryController(
            DiscoveryClient discoveryClient,
            ProviderClient providerClient,
            InstanceInfo instanceInfo) {
        this.discoveryClient = discoveryClient;
        this.providerClient = providerClient;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/instances")
    public InstancesResponse instances() {
        return InstancesResponse.builder()
                .instancePort(instanceInfo.port())
                .instanceId(instanceInfo.instanceId())
                .services(discoveryClient.getServices())
                .labService(toViews(discoveryClient.getInstances("lab-service")))
                .labProvider(toViews(discoveryClient.getInstances("lab-provider")))
                .build();
    }

    @GetMapping("/feign")
    public FeignResponse feign(@RequestParam(defaultValue = "6") int times) {
        int n = Math.max(1, Math.min(times, 20));
        List<FeignCall> calls = new ArrayList<>();
        Set<Integer> distinctPorts = new LinkedHashSet<>();
        int fallbackCount = 0;
        for (int i = 0; i < n; i++) {
            ApiResponse<ProviderInfo> resp = providerClient.info();
            boolean fallback =
                    resp == null || resp.code() != ApiResponse.CODE_OK || resp.data() == null;
            ProviderInfo data = fallback ? null : resp.data();
            if (fallback) {
                fallbackCount++;
            } else {
                distinctPorts.add(data.port());
            }
            String reason = fallback ? (resp == null ? "空响应" : resp.msg()) : null;
            FeignCall call =
                    FeignCall.builder()
                            .round(i + 1)
                            .fallback(fallback)
                            .port(fallback ? null : data.port())
                            .instanceId(fallback ? null : data.instanceId())
                            .reason(reason)
                            .build();
            calls.add(call);
        }
        return FeignResponse.builder()
                .instancePort(instanceInfo.port())
                .times(n)
                .calls(calls)
                .distinctPorts(new ArrayList<>(distinctPorts))
                .fallbackCount(fallbackCount)
                .build();
    }

    /** 直接调用 /api/provider/work，供 Sentinel 降级/耗时实验使用。 */
    @GetMapping("/work")
    public WorkResponse work(
            @RequestParam(defaultValue = "0") long ms,
            @RequestParam(defaultValue = "false") boolean fail) {
        ApiResponse<ProviderWork> resp = providerClient.work(ms, fail);
        if (resp == null || resp.code() != ApiResponse.CODE_OK || resp.data() == null) {
            throw new IllegalStateException(
                    "provider 调用失败: " + (resp == null ? "空响应" : resp.msg()));
        }
        ProviderWork data = resp.data();
        return WorkResponse.builder()
                .instanceId(data.instanceId())
                .port(data.port())
                .host(data.host())
                .timestamp(data.timestamp())
                .workedMs(data.workedMs())
                .calledByPort(instanceInfo.port())
                .build();
    }

    private List<ServiceInstanceView> toViews(List<ServiceInstance> instances) {
        List<ServiceInstanceView> list = new ArrayList<>();
        for (ServiceInstance instance : instances) {
            list.add(
                    ServiceInstanceView.builder()
                            .instanceId(instance.getInstanceId())
                            .serviceId(instance.getServiceId())
                            .host(instance.getHost())
                            .port(instance.getPort())
                            .uri(instance.getUri().toString())
                            .metadata(instance.getMetadata())
                            .healthy(instance.isSecure() ? "https" : "http")
                            .build());
        }
        return list;
    }
}
