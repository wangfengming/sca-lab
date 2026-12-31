package cn.wfm.lab.service.delay;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/delay")
public class DelayController {

    private final DelayedQueueService service;

    public DelayController(DelayedQueueService service) {
        this.service = service;
    }

    @PostMapping("/jobs")
    public Map<String, Object> enqueue(@RequestBody Map<String, Object> request) {
        return service.enqueue(request);
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return service.state();
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        return service.reset();
    }
}
