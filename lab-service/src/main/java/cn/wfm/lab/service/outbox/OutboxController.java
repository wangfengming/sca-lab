package cn.wfm.lab.service.outbox;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.common.OperationResult;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxCreateResponse;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxOrderRequest;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxRedeliverResponse;
import cn.wfm.lab.service.outbox.OutboxDtos.OutboxStateResponse;

@RestController
@RequestMapping("/api/outbox")
public class OutboxController {

    private final OutboxService service;

    public OutboxController(OutboxService service) {
        this.service = service;
    }

    @PostMapping("/orders")
    public OutboxCreateResponse createOrder(@RequestBody OutboxOrderRequest request) {
        return service.createOrder(request);
    }

    @GetMapping("/state")
    public OutboxStateResponse state() {
        return service.state();
    }

    @PostMapping("/{id}/redeliver")
    public OutboxRedeliverResponse redeliver(@PathVariable long id) {
        return service.redeliver(id);
    }

    @PostMapping("/reset")
    public OperationResult reset() {
        return service.reset();
    }
}
