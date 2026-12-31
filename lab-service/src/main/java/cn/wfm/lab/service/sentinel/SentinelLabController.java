package cn.wfm.lab.service.sentinel;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.config.InstanceInfo;

@RestController
@RequestMapping("/api/sentinel")
public class SentinelLabController {

    private final SentinelDemoService demoService;
    private final SentinelRuleService ruleService;
    private final InstanceInfo instanceInfo;

    public SentinelLabController(SentinelDemoService demoService, SentinelRuleService ruleService, InstanceInfo instanceInfo) {
        this.demoService = demoService;
        this.ruleService = ruleService;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/hello")
    public ResponseEntity<ApiResponse<Map<String, Object>>> hello(@RequestParam(defaultValue = "0") long slowMs) {
        return wrap(demoService.hello(slowMs));
    }

    @GetMapping("/slow")
    public ResponseEntity<ApiResponse<Map<String, Object>>> slow(@RequestParam(defaultValue = "300") long slowMs) {
        return wrap(demoService.slow(slowMs));
    }

    @GetMapping("/rules")
    public Map<String, Object> rules() {
        Map<String, Object> body = new LinkedHashMap<>(ruleService.rules());
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    @PostMapping("/rules/flow")
    public Map<String, Object> flow(@RequestBody Map<String, Object> request) {
        double qps = Double.parseDouble(String.valueOf(request.getOrDefault("qps", 2)));
        Map<String, Object> body = new LinkedHashMap<>(ruleService.applyFlowRule(qps));
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    @DeleteMapping("/rules/flow")
    public Map<String, Object> clearFlow() {
        return ruleService.clearFlowRule();
    }

    @PostMapping("/rules/degrade")
    public Map<String, Object> degrade(@RequestBody Map<String, Object> request) {
        double rtMs = Double.parseDouble(String.valueOf(request.getOrDefault("rtMs", 200)));
        int timeWindow = Integer.parseInt(String.valueOf(request.getOrDefault("timeWindowSeconds", 5)));
        int minReq = Integer.parseInt(String.valueOf(request.getOrDefault("minRequestAmount", 3)));
        Map<String, Object> body = new LinkedHashMap<>(ruleService.applyDegradeRule(rtMs, timeWindow, minReq));
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    @DeleteMapping("/rules/degrade")
    public Map<String, Object> clearDegrade() {
        return ruleService.clearDegradeRule();
    }

    private ResponseEntity<ApiResponse<Map<String, Object>>> wrap(Map<String, Object> result) {
        boolean blocked = Boolean.TRUE.equals(result.get("blocked"));
        if (blocked) {
            String msg = String.valueOf(result.getOrDefault("message", "被 Sentinel 拦截"));
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(ApiResponse.error(ApiResponse.CODE_TOO_MANY_REQUESTS, msg, result));
        }
        return ResponseEntity.ok(ApiResponse.ok(result));
    }
}
