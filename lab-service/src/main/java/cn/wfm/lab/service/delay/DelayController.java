package cn.wfm.lab.service.delay;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.common.OperationResult;
import cn.wfm.lab.service.delay.DelayDtos.DelayEnqueueResponse;
import cn.wfm.lab.service.delay.DelayDtos.DelayJobRequest;
import cn.wfm.lab.service.delay.DelayDtos.DelayStateResponse;

@RestController
@RequestMapping("/api/delay")
public class DelayController {

    private final DelayedQueueService service;

    public DelayController(DelayedQueueService service) {
        this.service = service;
    }

    @PostMapping("/jobs")
    public DelayEnqueueResponse enqueue(@RequestBody DelayJobRequest request) {
        return service.enqueue(request);
    }

    @GetMapping("/state")
    public DelayStateResponse state() {
        return service.state();
    }

    @PostMapping("/reset")
    public OperationResult reset() {
        return service.reset();
    }
}
