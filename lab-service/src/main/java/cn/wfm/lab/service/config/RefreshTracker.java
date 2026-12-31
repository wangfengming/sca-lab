package cn.wfm.lab.service.config;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

/** 记录配置刷新事件，供前端观察“配置变了，Bean 被刷新”这件事确实发生了。 */
@Component
public class RefreshTracker implements ApplicationListener<EnvironmentChangeEvent> {

    private final AtomicInteger count = new AtomicInteger();
    private volatile long lastRefreshAt;
    private volatile List<String> lastChangedKeys = List.of();

    @Override
    public void onApplicationEvent(EnvironmentChangeEvent event) {
        count.incrementAndGet();
        lastRefreshAt = Instant.now().toEpochMilli();
        lastChangedKeys = new ArrayList<>(event.getKeys());
    }

    public Map<String, Object> view() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("count", count.get());
        body.put("lastRefreshAt", lastRefreshAt);
        body.put("lastChangedKeys", lastChangedKeys);
        return body;
    }
}
