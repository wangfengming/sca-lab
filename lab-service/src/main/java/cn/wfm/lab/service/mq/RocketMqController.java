package cn.wfm.lab.service.mq;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mq")
public class RocketMqController {

    private final RocketMqService service;

    public RocketMqController(RocketMqService service) {
        this.service = service;
    }

    @PostMapping("/send")
    public Map<String, Object> send(@RequestBody Map<String, Object> request) {
        return service.send(request);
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
