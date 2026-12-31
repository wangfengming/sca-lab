package cn.wfm.lab.service.outbox;

import java.util.function.Consumer;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Outbox 事件的 RocketMQ 消费者（Spring Cloud Stream 函数式绑定）。
 * 绑定名默认 {@code <functionName>-in-0}，见 application.yml 的 labOutboxIn-in-0。
 */
@Configuration
public class OutboxMqConfig {

    @Bean
    public Consumer<String> labOutboxIn(OutboxService outboxService) {
        return outboxService::handleEvent;
    }
}
