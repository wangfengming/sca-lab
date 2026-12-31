package cn.wfm.lab.service.lock;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/lock")
public class LockDemoController {

    private final LockDemoService lockDemoService;

    public LockDemoController(LockDemoService lockDemoService) {
        this.lockDemoService = lockDemoService;
    }

    @PostMapping("/demo")
    public Map<String, Object> demo(@RequestBody Map<String, Object> request) {
        return lockDemoService.runDemo(request);
    }
}
