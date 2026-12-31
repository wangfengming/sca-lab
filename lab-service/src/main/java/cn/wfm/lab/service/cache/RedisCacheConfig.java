package cn.wfm.lab.service.cache;

import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisCacheConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisCacheConfig.class);

    @Bean
    public RedisMessageListenerContainer cacheInvalidationListenerContainer(
            RedisConnectionFactory connectionFactory,
            ItemCacheService itemCacheService,
            @Value("${lab.cache.channel}") String channel) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> {
                    String body = new String(message.getBody(), StandardCharsets.UTF_8).trim();
                    try {
                        itemCacheService.invalidateLocal(Long.parseLong(body));
                    } catch (NumberFormatException e) {
                        log.warn("忽略无法解析的失效消息: {}", body);
                    }
                },
                new ChannelTopic(channel));
        return container;
    }
}
