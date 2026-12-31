package cn.wfm.lab.service.cache;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import cn.wfm.lab.service.config.DynamicConfig;
import cn.wfm.lab.service.config.InstanceInfo;

/**
 * Cache-Aside + 多级缓存：
 * L1 本地 Caffeine（每实例一份，短 TTL）→ L2 Redis（共享，TTL + 随机抖动）→ MySQL。
 * 更新数据时：写库 → 删 L2 → 删本机 L1 → 通过 Redis Pub/Sub 通知其他实例删 L1。
 */
@Service
public class ItemCacheService {

    private static final Logger log = LoggerFactory.getLogger(ItemCacheService.class);
    private static final String KEY_PREFIX = "lab:item:";
    private static final long NULL_TTL_SECONDS = 30;
    private static final long L1_TTL_SECONDS = 30;

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final DynamicConfig dynamicConfig;
    private final InstanceInfo instanceInfo;
    private final CacheStats stats;
    private final String channel;
    private final Cache<String, CachedItem> l1;

    public ItemCacheService(JdbcTemplate jdbcTemplate, StringRedisTemplate redis, ObjectMapper objectMapper,
                            DynamicConfig dynamicConfig, InstanceInfo instanceInfo, CacheStats stats,
                            @Value("${lab.cache.channel}") String channel) {
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.dynamicConfig = dynamicConfig;
        this.instanceInfo = instanceInfo;
        this.stats = stats;
        this.channel = channel;
        this.l1 = Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(L1_TTL_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                .build();
    }

    public List<Item> listItems() {
        return jdbcTemplate.query("SELECT id, name, price, stock, updated_at FROM lab_item ORDER BY id",
                (rs, rowNum) -> mapItem(rs));
    }

    public Item findItem(long id) {
        List<Item> list = jdbcTemplate.query(
                "SELECT id, name, price, stock, updated_at FROM lab_item WHERE id = ?",
                (rs, rowNum) -> mapItem(rs), id);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 返回结果里带 source（L1/L2/DB/...）与实例端口，便于前端观察缓存命中路径。 */
    public Map<String, Object> getItem(long id, boolean useCache) {
        long start = System.currentTimeMillis();
        String key = KEY_PREFIX + id;
        boolean l1Enabled = dynamicConfig.isL1Enabled();

        if (!useCache) {
            stats.incDbHit();
            Item item = findItem(id);
            return view(id, item, item == null ? "BYPASS_DB_NULL" : "BYPASS_DB", start, l1Enabled);
        }

        if (l1Enabled) {
            CachedItem cached = l1.getIfPresent(key);
            if (cached != null) {
                if (cached.nullFlag()) {
                    stats.incNullHit();
                    return view(id, null, "L1_NULL", start, true);
                }
                stats.incL1Hit();
                return view(id, cached.item(), "L1", start, true);
            }
        }

        String json = redis.opsForValue().get(key);
        if (json != null) {
            try {
                CachedItem cached = objectMapper.readValue(json, CachedItem.class);
                if (cached.nullFlag()) {
                    stats.incNullHit();
                    if (l1Enabled) {
                        l1.put(key, cached);
                    }
                    return view(id, null, "L2_NULL", start, l1Enabled);
                }
                stats.incL2Hit();
                if (l1Enabled) {
                    l1.put(key, cached);
                }
                return view(id, cached.item(), "L2", start, l1Enabled);
            } catch (Exception e) {
                log.warn("缓存内容解析失败，按未命中处理: {}", e.getMessage());
                redis.delete(key);
            }
        }

        // 缓存未命中：回源数据库
        stats.incDbHit();
        Item item = findItem(id);
        long ttl = Math.max(5, dynamicConfig.getCacheTtlSeconds());
        if (item == null) {
            // 缓存穿透防护：不存在的 id 也缓存一个空标记（短 TTL）
            CachedItem empty = CachedItem.empty();
            redis.opsForValue().set(key, writeJson(empty), Duration.ofSeconds(NULL_TTL_SECONDS));
            if (l1Enabled) {
                l1.put(key, empty);
            }
            return view(id, null, "DB_NULL", start, l1Enabled);
        }

        CachedItem cached = CachedItem.of(item);
        // 防雪崩：过期时间加 ±20% 随机抖动，避免大批 key 同时失效
        long jitterRange = Math.max(1, ttl / 5);
        long ttlWithJitter = Math.max(1, ttl + ThreadLocalRandom.current().nextLong(-jitterRange, jitterRange + 1));
        redis.opsForValue().set(key, writeJson(cached), Duration.ofSeconds(ttlWithJitter));
        if (l1Enabled) {
            l1.put(key, cached);
        }
        return view(id, item, "DB", start, l1Enabled);
    }

    public Map<String, Object> updateItem(long id, Map<String, Object> request) {
        String name = String.valueOf(request.getOrDefault("name", ""));
        if (name.isBlank()) {
            throw new IllegalArgumentException("name 不能为空");
        }
        BigDecimal price;
        int stock;
        try {
            price = new BigDecimal(String.valueOf(request.getOrDefault("price", "0")));
            stock = Integer.parseInt(String.valueOf(request.getOrDefault("stock", "0")));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("price / stock 格式不正确");
        }
        int updated = jdbcTemplate.update(
                "UPDATE lab_item SET name = ?, price = ?, stock = ?, updated_at = NOW(3) WHERE id = ?",
                name, price, stock, id);
        if (updated == 0) {
            throw new IllegalArgumentException("商品不存在: " + id);
        }
        invalidate(id);
        Item item = findItem(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("updated", true);
        body.put("item", item);
        body.put("instancePort", instanceInfo.port());
        body.put("message", "已写库并失效 L1/L2；并通过 Redis Pub/Sub 通知所有实例失效各自 L1");
        return body;
    }

    public Map<String, Object> evict(long id) {
        invalidate(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("evicted", true);
        body.put("id", id);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    /** 写库后调用：删 L2 → 删本机 L1 → 广播让其他实例删 L1。 */
    private void invalidate(long id) {
        String key = KEY_PREFIX + id;
        l1.invalidate(key);
        redis.delete(key);
        redis.convertAndSend(channel, String.valueOf(id));
        stats.incInvalidationPublish();
    }

    /** Pub/Sub 订阅回调（由 RedisCacheConfig 注册）：只清本地 L1。 */
    public void invalidateLocal(long id) {
        l1.invalidate(KEY_PREFIX + id);
        stats.incInvalidationReceived();
    }

    public Map<String, Object> statsView() {
        Map<String, Object> body = new LinkedHashMap<>(stats.snapshot());
        body.put("instancePort", instanceInfo.port());
        body.put("l1Enabled", dynamicConfig.isL1Enabled());
        body.put("l1EstimatedSize", l1.estimatedSize());
        return body;
    }

    private Map<String, Object> view(long id, Item item, String source, long start, boolean l1Enabled) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("item", item);
        body.put("source", source);
        body.put("elapsedMs", System.currentTimeMillis() - start);
        body.put("instancePort", instanceInfo.port());
        body.put("l1Enabled", l1Enabled);
        body.put("ttlSeconds", dynamicConfig.getCacheTtlSeconds());
        return body;
    }

    private Item mapItem(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Item(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getBigDecimal("price"),
                rs.getInt("stock"),
                rs.getTimestamp("updated_at").toLocalDateTime());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    /** 暴露给 HotKeyService 复用。 */
    public Map<String, Object> itemView(long id, Item item, String source, long start) {
        return view(id, item, source, start, dynamicConfig.isL1Enabled());
    }

    public List<Item> allItemsCopy() {
        return new ArrayList<>(listItems());
    }
}
