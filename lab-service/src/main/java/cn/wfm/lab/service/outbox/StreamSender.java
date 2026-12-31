package cn.wfm.lab.service.outbox;

import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.stereotype.Component;

/** 对 StreamBridge.send 的薄封装：返回 false 时抛异常，调用方无需判空。 */
@Component
public class StreamSender {

    private final StreamBridge streamBridge;

    public StreamSender(StreamBridge streamBridge) {
        this.streamBridge = streamBridge;
    }

    public void send(String bindingName, String payload) {
        boolean sent;
        try {
            sent = streamBridge.send(bindingName, payload);
        } catch (Exception e) {
            throw new IllegalStateException("StreamBridge 发送失败: " + e.getMessage(), e);
        }
        if (!sent) {
            throw new IllegalStateException("StreamBridge.send 返回 false（消息未发送成功）: " + bindingName);
        }
    }
}
