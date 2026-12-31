package cn.wfm.lab.service.mq;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.common.OperationResult;
import cn.wfm.lab.service.mq.MqDtos.MqSendRequest;
import cn.wfm.lab.service.mq.MqDtos.MqSendResponse;
import cn.wfm.lab.service.mq.MqDtos.MqStateResponse;

@RestController
@RequestMapping("/api/mq")
public class RocketMqController {

    private final RocketMqService service;

    public RocketMqController(RocketMqService service) {
        this.service = service;
    }

    @PostMapping("/send")
    public MqSendResponse send(@RequestBody MqSendRequest request) {
        return service.send(request);
    }

    @GetMapping("/state")
    public MqStateResponse state() {
        return service.state();
    }

    @PostMapping("/reset")
    public OperationResult reset() {
        return service.reset();
    }
}
