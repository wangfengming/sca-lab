package cn.wfm.lab.service.lock;

import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.lock.LockDtos.LockDemoRequest;
import cn.wfm.lab.service.lock.LockDtos.LockDemoResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 并发自增实验：同一份「读-改-写」代码，不加锁会丢更新；加 Redis 分布式锁后结果准确。
 *
 * <ul>
 *   <li>none：读 value → sleep → 写回，多线程交错导致丢失更新；
 *   <li>redis：SET NX PX 抢锁 → 读改写 → Lua 比较 token 后释放。
 * </ul>
 */
@Service
public class LockDemoService {

    private static final String LOCK_KEY = "lab:lock:counter";
    private static final String COUNTER_NAME = "lock-demo";

    private final JdbcTemplate jdbcTemplate;
    private final RedisLockHelper lockHelper;
    private final InstanceInfo instanceInfo;

    public LockDemoService(
            JdbcTemplate jdbcTemplate, RedisLockHelper lockHelper, InstanceInfo instanceInfo) {
        this.jdbcTemplate = jdbcTemplate;
        this.lockHelper = lockHelper;
        this.instanceInfo = instanceInfo;
    }

    public LockDemoResponse runDemo(LockDemoRequest request) {
        String mode = request.mode();
        if (!"none".equals(mode) && !"redis".equals(mode)) {
            throw new IllegalArgumentException("mode 只能是 none 或 redis");
        }
        int threads = (int) clamp(request.threads(), 1, 32);
        int incrementsPerThread = (int) clamp(request.incrementsPerThread(), 1, 50);
        long workMs = clamp(request.workMs(), 0, 200);
        long leaseMs = clamp(request.leaseMs(), 300, 30000);
        if (leaseMs < workMs * 2) {
            throw new IllegalArgumentException("leaseMs 至少应为 workMs 的 2 倍，否则锁会在业务执行期间过期（可自行体会）");
        }
        long expected = (long) threads * incrementsPerThread;
        if ("redis".equals(mode) && expected * workMs > 30_000) {
            throw new IllegalArgumentException(
                    "Redis 锁模式是串行执行，预计总耗时约 "
                            + (expected * workMs)
                            + "ms，超过 30s 上限；请减小线程数 / 每线程次数 / workMs");
        }

        jdbcTemplate.update(
                "INSERT IGNORE INTO lab_counter(name, value) VALUES (?, 0)", COUNTER_NAME);
        jdbcTemplate.update("UPDATE lab_counter SET value = 0 WHERE name = ?", COUNTER_NAME);

        ExecutorService pool =
                Executors.newFixedThreadPool(
                        threads,
                        r -> {
                            Thread t = new Thread(r, "lock-demo-worker");
                            t.setDaemon(true);
                            return t;
                        });
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger errors = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        long start = System.currentTimeMillis();
        try {
            for (int t = 0; t < threads; t++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    try {
                                        ready.countDown();
                                        go.await();
                                        for (int i = 0; i < incrementsPerThread; i++) {
                                            if ("none".equals(mode)) {
                                                incrementWithoutLock(workMs);
                                            } else {
                                                incrementWithRedisLock(workMs, leaseMs);
                                            }
                                        }
                                    } catch (Exception e) {
                                        errors.incrementAndGet();
                                    }
                                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            throw new IllegalStateException("并发实验执行失败: " + e.getMessage(), e);
        } finally {
            pool.shutdownNow();
        }

        Long actual =
                jdbcTemplate.queryForObject(
                        "SELECT value FROM lab_counter WHERE name = ?", Long.class, COUNTER_NAME);
        long actualValue = actual == null ? 0 : actual;
        return LockDemoResponse.builder()
                .mode(mode)
                .threads(threads)
                .incrementsPerThread(incrementsPerThread)
                .expected(expected)
                .actual(actualValue)
                .lostUpdates(expected - actualValue)
                .workMs(workMs)
                .leaseMs(leaseMs)
                .elapsedMs(System.currentTimeMillis() - start)
                .errors(errors.get())
                .instancePort(instanceInfo.port())
                .build();
    }

    private void incrementWithoutLock(long workMs) throws InterruptedException {
        Long value =
                jdbcTemplate.queryForObject(
                        "SELECT value FROM lab_counter WHERE name = ?", Long.class, COUNTER_NAME);
        sleep(workMs);
        jdbcTemplate.update(
                "UPDATE lab_counter SET value = ? WHERE name = ?",
                (value == null ? 0 : value) + 1,
                COUNTER_NAME);
    }

    private void incrementWithRedisLock(long workMs, long leaseMs) throws InterruptedException {
        String token = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + 15000;
        while (!lockHelper.tryLock(LOCK_KEY, token, Duration.ofMillis(leaseMs))) {
            if (System.currentTimeMillis() > deadline) {
                throw new IllegalStateException("获取分布式锁超时: " + LOCK_KEY);
            }
            sleep(5);
        }
        try {
            Long value =
                    jdbcTemplate.queryForObject(
                            "SELECT value FROM lab_counter WHERE name = ?",
                            Long.class,
                            COUNTER_NAME);
            sleep(workMs);
            jdbcTemplate.update(
                    "UPDATE lab_counter SET value = ? WHERE name = ?",
                    (value == null ? 0 : value) + 1,
                    COUNTER_NAME);
        } finally {
            // 只删自己的锁：Lua 比较 token，防止锁过期后误删别人的
            lockHelper.unlock(LOCK_KEY, token);
        }
    }

    private void sleep(long ms) throws InterruptedException {
        if (ms > 0) {
            Thread.sleep(ms);
        }
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }
}
