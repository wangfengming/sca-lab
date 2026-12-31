package cn.wfm.lab.service.stream;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stream")
public class StreamLabController {

    private final StreamLabService service;

    public StreamLabController(StreamLabService service) {
        this.service = service;
    }

    @PostMapping("/messages")
    public Map<String, Object> send(@RequestBody Map<String, Object> request) {
        return service.send(request);
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return service.state();
    }

    @PostMapping("/retry")
    public Map<String, Object> retry() {
        return service.retryPending();
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        return service.reset();
    }
}
