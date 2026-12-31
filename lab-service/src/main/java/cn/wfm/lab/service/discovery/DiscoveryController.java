package cn.wfm.lab.service.discovery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.InstanceInfo;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryController {

    private final DiscoveryClient discoveryClient;
    private final ProviderClient providerClient;
    private final InstanceInfo instanceInfo;

    public DiscoveryController(DiscoveryClient discoveryClient, ProviderClient providerClient, InstanceInfo instanceInfo) {
        this.discoveryClient = discoveryClient;
        this.providerClient = providerClient;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/instances")
    public Map<String, Object> instances() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("instanceId", instanceInfo.instanceId());
        body.put("services", discoveryClient.getServices());
        body.put("lab-service", toViews(discoveryClient.getInstances("lab-service")));
        body.put("lab-provider", toViews(discoveryClient.getInstances("lab-provider")));
        return body;
    }

    @SuppressWarnings("unchecked")
    @GetMapping("/feign")
    public Map<String, Object> feign(@RequestParam(defaultValue = "6") int times) {
        int n = Math.max(1, Math.min(times, 20));
        List<Map<String, Object>> calls = new ArrayList<>();
        Set<Integer> distinctPorts = new LinkedHashSet<>();
        int fallbackCount = 0;
        for (int i = 0; i < n; i++) {
            Map<String, Object> result = ProviderResponses.unwrap(providerClient.info());
            boolean fallback = Boolean.TRUE.equals(result.get("fallback"));
            if (fallback) {
                fallbackCount++;
            } else if (result.get("port") instanceof Number port) {
                distinctPorts.add(port.intValue());
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("round", i + 1);
            one.put("fallback", fallback);
            one.put("port", result.get("port"));
            one.put("instanceId", result.get("instanceId"));
            one.put("reason", result.get("reason"));
            calls.add(one);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instancePort", instanceInfo.port());
        body.put("times", n);
        body.put("calls", calls);
        body.put("distinctPorts", new ArrayList<>(distinctPorts));
        body.put("fallbackCount", fallbackCount);
        return body;
    }

    /** 直接调用 /api/provider/work，供 Sentinel 降级/耗时实验使用。 */
    @GetMapping("/work")
    public Map<String, Object> work(@RequestParam(defaultValue = "0") long ms,
                                    @RequestParam(defaultValue = "false") boolean fail) {
        Map<String, Object> result = new LinkedHashMap<>(ProviderResponses.unwrap(providerClient.work(ms, fail)));
        result.put("calledByPort", instanceInfo.port());
        return result;
    }

    private List<Map<String, Object>> toViews(List<ServiceInstance> instances) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ServiceInstance instance : instances) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("instanceId", instance.getInstanceId());
            view.put("serviceId", instance.getServiceId());
            view.put("host", instance.getHost());
            view.put("port", instance.getPort());
            view.put("uri", instance.getUri().toString());
            view.put("metadata", instance.getMetadata());
            view.put("healthy", instance.isSecure() ? "https" : "http");
            list.add(view);
        }
        return list;
    }
}
