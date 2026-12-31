package cn.wfm.lab.service.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

/**
 * Nacos 配置中心动态配置。
 * <p>
 * {@code @RefreshScope} 的 Bean 是一个代理：Nacos 配置变化后，Spring Cloud 发布 RefreshEvent，
 * 代理会在下一次访问时销毁旧实例、按新 Environment 重新创建。
 * 所以这里不需要重启，也无需手写 @Value 的刷新逻辑。
 */
@Component
@RefreshScope
public class DynamicConfig {

    @Value("${lab.dynamic.greeting:默认问候}")
    private String greeting;

    @Value("${lab.dynamic.l1-enabled:true}")
    private boolean l1Enabled;

    @Value("${lab.dynamic.cache-ttl-seconds:60}")
    private long cacheTtlSeconds;

    public String getGreeting() {
        return greeting;
    }

    public boolean isL1Enabled() {
        return l1Enabled;
    }

    public long getCacheTtlSeconds() {
        return cacheTtlSeconds;
    }
}
