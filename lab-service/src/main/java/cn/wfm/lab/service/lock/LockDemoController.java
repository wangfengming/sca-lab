package cn.wfm.lab.service.lock;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.lock.LockDtos.LockDemoRequest;
import cn.wfm.lab.service.lock.LockDtos.LockDemoResponse;

@RestController
@RequestMapping("/api/lock")
public class LockDemoController {

    private final LockDemoService lockDemoService;

    public LockDemoController(LockDemoService lockDemoService) {
        this.lockDemoService = lockDemoService;
    }

    @PostMapping("/demo")
    public LockDemoResponse demo(@RequestBody LockDemoRequest request) {
        return lockDemoService.runDemo(request);
    }
}
