package cn.wfm.lab.service.cache;

import cn.wfm.lab.service.cache.CacheDtos.HotKeyRequest;
import cn.wfm.lab.service.cache.CacheDtos.HotKeyResponse;
import cn.wfm.lab.service.cache.CacheDtos.HotKeyResultItem;
import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.lock.RedisLockHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 缓存击穿（热点 key 失效瞬间大量请求打到 DB）的三种处理对比：
 *
 * <ul>
 *   <li>naive：普通 cache-aside，没有互斥——N 个线程全部回源；
 *   <li>mutex：SET NX 互斥重建——1 个线程查库，其余线程等锁后读缓存；
 *   <li>logical：逻辑过期 + 异步重建——所有请求先拿旧值，后台只有 1 个线程重建。
 * </ul>
 */
@Service
public class HotKeyService {

    private static final String HOT_PREFIX = "lab:hot:item:";
    private static final String LOGICAL_PREFIX = "lab:hot:logical:";

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final RedisLockHelper lockHelper;
    private final InstanceInfo instanceInfo;
    private final ExecutorService rebuildPool =
            Executors.newCachedThreadPool(
                    r -> {
                        Thread t = new Thread(r, "hot-key-rebuild");
                        t.setDaemon(true);
                        return t;
                    });

    public HotKeyService(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            RedisLockHelper lockHelper,
            InstanceInfo instanceInfo) {
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.lockHelper = lockHelper;
        this.instanceInfo = instanceInfo;
    }

    public HotKeyResponse hotDemo(HotKeyRequest request) {
        long itemId = request.itemId();
        String strategy = request.strategy();
        int threads = (int) clamp(request.threads(), 1, 64);
        long dbDelayMs = clamp(request.dbDelayMs(), 0, 5000);
        long logicalTtlMs = clamp(request.logicalTtlMs(), 200, 60000);

        Item exists = findItem(itemId);
        if (exists == null) {
            throw new IllegalArgumentException("商品不存在: " + itemId);
        }
        String hotKey = HOT_PREFIX + itemId;
        String logicalKey = LOGICAL_PREFIX + itemId;
        redis.delete(hotKey);
        redis.delete(logicalKey);

        if ("logical".equals(strategy)) {
            // 预热成“已逻辑过期”的旧值：模拟刚好在过期瞬间涌入大量请求
            String stale =
                    writeJson(
                            LogicalValue.builder()
                                    .item(exists)
                                    .expireAt(System.currentTimeMillis() - 1000)
                                    .build());
            redis.opsForValue().set(logicalKey, stale, Duration.ofSeconds(300));
        }

        AtomicInteger rebuilds = new AtomicInteger();
        AtomicInteger staleReturns = new AtomicInteger();
        ExecutorService pool =
                Executors.newFixedThreadPool(
                        threads,
                        r -> {
                            Thread t = new Thread(r, "hot-demo-worker");
                            t.setDaemon(true);
                            return t;
                        });
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HotKeyResultItem>> futures = new ArrayList<>();
        long start = System.currentTimeMillis();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    long t0 = System.currentTimeMillis();
                                    String source =
                                            switch (strategy) {
                                                case "naive" ->
                                                        naiveGet(itemId, dbDelayMs, rebuilds);
                                                case "logical" ->
                                                        logicalGet(
                                                                itemId,
                                                                dbDelayMs,
                                                                logicalTtlMs,
                                                                rebuilds,
                                                                staleReturns);
                                                default -> mutexGet(itemId, dbDelayMs, rebuilds);
                                            };
                                    return HotKeyResultItem.builder()
                                            .source(source)
                                            .elapsedMs(System.currentTimeMillis() - t0)
                                            .build();
                                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            List<HotKeyResultItem> results = new ArrayList<>();
            Map<String, Integer> sourceCounts = new LinkedHashMap<>();
            long maxElapsed = 0;
            for (Future<HotKeyResultItem> future : futures) {
                HotKeyResultItem one = future.get(15, TimeUnit.SECONDS);
                results.add(one);
                sourceCounts.merge(one.source(), 1, Integer::sum);
                maxElapsed = Math.max(maxElapsed, one.elapsedMs());
            }

            boolean freshAfterWait = false;
            long waitPollMs = 0;
            if ("logical".equals(strategy)) {
                long deadline = System.currentTimeMillis() + dbDelayMs + 3000;
                while (System.currentTimeMillis() < deadline) {
                    LogicalValue lv = readLogical(logicalKey);
                    if (lv != null && lv.expireAt() > System.currentTimeMillis()) {
                        freshAfterWait = true;
                        break;
                    }
                    Thread.sleep(30);
                    waitPollMs += 30;
                }
            }

            return HotKeyResponse.builder()
                    .strategy(strategy)
                    .threads(threads)
                    .dbDelayMs(dbDelayMs)
                    .logicalTtlMs(logicalTtlMs)
                    .itemId(itemId)
                    .dbRebuildCount(rebuilds.get())
                    .staleReturns(staleReturns.get())
                    .sourceCounts(sourceCounts)
                    .maxRequestElapsedMs(maxElapsed)
                    .wallElapsedMs(System.currentTimeMillis() - start)
                    .freshAfterWait("logical".equals(strategy) ? freshAfterWait : true)
                    .waitPollMs(waitPollMs)
                    .results(results)
                    .instancePort(instanceInfo.port())
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("热点 key 实验失败: " + e.getMessage(), e);
        } finally {
            pool.shutdownNow();
        }
    }

    /** 无互斥的普通 cache-aside：N 个线程同时未命中 → N 次查库。 */
    private String naiveGet(long id, long dbDelayMs, AtomicInteger rebuilds) {
        String key = HOT_PREFIX + id;
        String json = redis.opsForValue().get(key);
        if (json != null) {
            return "CACHE_HIT";
        }
        rebuilds.incrementAndGet();
        sleep(dbDelayMs);
        Item item = findItem(id);
        redis.opsForValue().set(key, writeJson(item), Duration.ofSeconds(120));
        return "DB_REBUILD";
    }

    /** SET NX 互斥重建：抢到锁的查库并回填，没抢到的等待后读缓存。 */
    private String mutexGet(long id, long dbDelayMs, AtomicInteger rebuilds) {
        String key = HOT_PREFIX + id;
        String lockKey = "lab:hot:lock:" + id;
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            String json = redis.opsForValue().get(key);
            if (json != null) {
                return "CACHE_HIT";
            }
            String token = UUID.randomUUID().toString();
            if (lockHelper.tryLock(
                    lockKey, token, Duration.ofMillis(Math.max(3000, dbDelayMs * 3)))) {
                try {
                    json = redis.opsForValue().get(key);
                    if (json != null) {
                        return "CACHE_HIT";
                    }
                    rebuilds.incrementAndGet();
                    sleep(dbDelayMs);
                    Item item = findItem(id);
                    redis.opsForValue().set(key, writeJson(item), Duration.ofSeconds(120));
                    return "DB_REBUILD";
                } finally {
                    lockHelper.unlock(lockKey, token);
                }
            }
            sleep(15);
        }
        return "WAIT_TIMEOUT";
    }

    /** 逻辑过期：返回旧值（可能过期）不阻塞；抢到重建锁的唯一线程异步刷新缓存。 */
    private String logicalGet(
            long id,
            long dbDelayMs,
            long logicalTtlMs,
            AtomicInteger rebuilds,
            AtomicInteger staleReturns) {
        String key = LOGICAL_PREFIX + id;
        String lockKey = "lab:hot:logical:lock:" + id;
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                // 冷启动：缓存还没有值，只能抢锁同步加载
                String token = UUID.randomUUID().toString();
                if (lockHelper.tryLock(lockKey, token, Duration.ofSeconds(3))) {
                    try {
                        if (redis.opsForValue().get(key) == null) {
                            rebuilds.incrementAndGet();
                            sleep(dbDelayMs);
                            Item fresh = findItem(id);
                            if (fresh != null) {
                                redis.opsForValue()
                                        .set(
                                                key,
                                                writeJson(
                                                        LogicalValue.builder()
                                                                .item(fresh)
                                                                .expireAt(
                                                                        System.currentTimeMillis()
                                                                                + logicalTtlMs)
                                                                .build()),
                                                Duration.ofSeconds(300));
                            }
                        }
                        return "COLD_REBUILD";
                    } finally {
                        lockHelper.unlock(lockKey, token);
                    }
                }
                sleep(15);
                continue;
            }
            LogicalValue value = readJson(json);
            if (value != null && value.expireAt() > System.currentTimeMillis()) {
                return "CACHE_FRESH";
            }
            staleReturns.incrementAndGet();
            String token = UUID.randomUUID().toString();
            if (lockHelper.tryLock(lockKey, token, Duration.ofSeconds(5))) {
                rebuilds.incrementAndGet();
                rebuildPool.submit(
                        () -> {
                            try {
                                sleep(dbDelayMs);
                                Item fresh = findItem(id);
                                if (fresh != null) {
                                    redis.opsForValue()
                                            .set(
                                                    key,
                                                    writeJson(
                                                            LogicalValue.builder()
                                                                    .item(fresh)
                                                                    .expireAt(
                                                                            System
                                                                                            .currentTimeMillis()
                                                                                    + logicalTtlMs)
                                                                    .build()),
                                                    Duration.ofSeconds(300));
                                }
                            } finally {
                                lockHelper.unlock(lockKey, token);
                            }
                        });
            }
            return "STALE";
        }
        return "WAIT_TIMEOUT";
    }

    private LogicalValue readLogical(String key) {
        String json = redis.opsForValue().get(key);
        return json == null ? null : readJson(json);
    }

    private LogicalValue readJson(String json) {
        try {
            return objectMapper.readValue(json, LogicalValue.class);
        } catch (Exception e) {
            return null;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private Item findItem(long id) {
        List<Item> list =
                jdbcTemplate.query(
                        "SELECT id, name, price, stock, updated_at FROM lab_item WHERE id = ?",
                        (rs, rowNum) ->
                                Item.builder()
                                        .id(rs.getLong("id"))
                                        .name(rs.getString("name"))
                                        .price(rs.getBigDecimal("price"))
                                        .stock(rs.getInt("stock"))
                                        .updatedAt(rs.getTimestamp("updated_at").toLocalDateTime())
                                        .build(),
                        id);
        return list.isEmpty() ? null : list.get(0);
    }

    private void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    @PreDestroy
    public void shutdown() {
        rebuildPool.shutdownNow();
    }
}
