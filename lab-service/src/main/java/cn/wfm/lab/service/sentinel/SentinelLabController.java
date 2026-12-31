package cn.wfm.lab.service.sentinel;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.sentinel.SentinelDtos.DegradeRuleRequest;
import cn.wfm.lab.service.sentinel.SentinelDtos.FlowRuleRequest;
import cn.wfm.lab.service.sentinel.SentinelDtos.HelloResponse;
import cn.wfm.lab.service.sentinel.SentinelDtos.RulesResponse;
import cn.wfm.lab.service.sentinel.SentinelDtos.SlowResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sentinel")
public class SentinelLabController {

    private final SentinelDemoService demoService;
    private final SentinelRuleService ruleService;
    private final InstanceInfo instanceInfo;

    public SentinelLabController(
            SentinelDemoService demoService,
            SentinelRuleService ruleService,
            InstanceInfo instanceInfo) {
        this.demoService = demoService;
        this.ruleService = ruleService;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/hello")
    public ResponseEntity<ApiResponse<HelloResponse>> hello(
            @RequestParam(defaultValue = "0") long slowMs) {
        HelloResponse result = demoService.hello(slowMs);
        return wrap(result, Boolean.TRUE.equals(result.blocked()), result.message());
    }

    @GetMapping("/slow")
    public ResponseEntity<ApiResponse<SlowResponse>> slow(
            @RequestParam(defaultValue = "300") long slowMs) {
        SlowResponse result = demoService.slow(slowMs);
        return wrap(result, Boolean.TRUE.equals(result.blocked()), result.message());
    }

    @GetMapping("/rules")
    public RulesResponse rules() {
        return ruleService.rules().withInstancePort(instanceInfo.port());
    }

    @PostMapping("/rules/flow")
    public RulesResponse flow(@RequestBody FlowRuleRequest request) {
        return ruleService.applyFlowRule(request.qps()).withInstancePort(instanceInfo.port());
    }

    @DeleteMapping("/rules/flow")
    public RulesResponse clearFlow() {
        return ruleService.clearFlowRule().withInstancePort(instanceInfo.port());
    }

    @PostMapping("/rules/degrade")
    public RulesResponse degrade(@RequestBody DegradeRuleRequest request) {
        return ruleService
                .applyDegradeRule(
                        request.rtMs(), request.timeWindowSeconds(), request.minRequestAmount())
                .withInstancePort(instanceInfo.port());
    }

    @DeleteMapping("/rules/degrade")
    public RulesResponse clearDegrade() {
        return ruleService.clearDegradeRule().withInstancePort(instanceInfo.port());
    }

    private <T> ResponseEntity<ApiResponse<T>> wrap(T result, boolean blocked, String message) {
        if (blocked) {
            String msg = message == null ? "被 Sentinel 拦截" : message;
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(ApiResponse.error(ApiResponse.CODE_TOO_MANY_REQUESTS, msg, result));
        }
        return ResponseEntity.ok(ApiResponse.ok(result));
    }
}
