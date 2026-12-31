package cn.wfm.lab.service.lock;

import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Redis 分布式锁的“最小正确实现”：
 *
 * <ul>
 *   <li>加锁：SET key token NX PX leaseMs —— 一条命令同时保证互斥和过期时间，避免死锁；
 *   <li>解锁：Lua 比较 token 再 DEL —— 防止自己的锁过期后被别人拿到，自己误删别人的锁；
 *   <li>续期：Lua 比较 token 再 PEXPIRE —— watchdog 的基础。
 * </ul>
 */
@Component
public class RedisLockHelper {

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT =
            new DefaultRedisScript<>(
                    """
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            else
                return 0
            end
            """,
                    Long.class);

    private static final DefaultRedisScript<Long> RENEW_SCRIPT =
            new DefaultRedisScript<>(
                    """
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('pexpire', KEYS[1], ARGV[2])
            else
                return 0
            end
            """,
                    Long.class);

    private final StringRedisTemplate redis;

    public RedisLockHelper(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean tryLock(String key, String token, Duration lease) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, lease));
    }

    public boolean unlock(String key, String token) {
        Long result = redis.execute(UNLOCK_SCRIPT, List.of(key), token);
        return result != null && result > 0;
    }

    public boolean renew(String key, String token, Duration lease) {
        Long result =
                redis.execute(RENEW_SCRIPT, List.of(key), token, String.valueOf(lease.toMillis()));
        return result != null && result > 0;
    }
}
