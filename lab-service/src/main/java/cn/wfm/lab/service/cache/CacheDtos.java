package cn.wfm.lab.service.cache;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import lombok.Builder;

/** cache 域的请求 DTO 与响应 VO。 */
public final class CacheDtos {

    private CacheDtos() {}

    @Builder
    public record CacheItemsResponse(List<Item> items, int instancePort) {}

    @Builder
    public record CacheItemResponse(
            long id,
            Item item,
            String source,
            long elapsedMs,
            int instancePort,
            boolean l1Enabled,
            long ttlSeconds) {}

    @Builder
    public record CacheItemUpdateRequest(String name, BigDecimal price, Integer stock) {}

    @Builder
    public record CacheItemUpdateResponse(
            boolean updated, Item item, int instancePort, String message) {}

    @Builder
    public record CacheEvictResponse(boolean evicted, long id, int instancePort) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record CacheStatsResponse(
            long l1Hit,
            long l2Hit,
            long dbHit,
            long nullHit,
            long invalidationPublish,
            long invalidationReceived,
            int instancePort,
            boolean l1Enabled,
            long l1EstimatedSize,
            Boolean reset) {
        public CacheStatsResponse withReset() {
            return CacheStatsResponse.builder()
                    .l1Hit(l1Hit)
                    .l2Hit(l2Hit)
                    .dbHit(dbHit)
                    .nullHit(nullHit)
                    .invalidationPublish(invalidationPublish)
                    .invalidationReceived(invalidationReceived)
                    .instancePort(instancePort)
                    .l1Enabled(l1Enabled)
                    .l1EstimatedSize(l1EstimatedSize)
                    .reset(true)
                    .build();
        }
    }

    @Builder
    public record HotKeyRequest(
            Long itemId, String strategy, Integer threads, Long dbDelayMs, Long logicalTtlMs) {
        public HotKeyRequest {
            if (itemId == null) {
                itemId = 1L;
            }
            if (strategy == null || strategy.isBlank()) {
                strategy = "mutex";
            }
            if (threads == null) {
                threads = 12;
            }
            if (dbDelayMs == null) {
                dbDelayMs = 200L;
            }
            if (logicalTtlMs == null) {
                logicalTtlMs = 1500L;
            }
        }
    }

    @Builder
    public record HotKeyResultItem(String source, long elapsedMs) {}

    @Builder
    public record HotKeyResponse(
            String strategy,
            int threads,
            long dbDelayMs,
            long logicalTtlMs,
            long itemId,
            int dbRebuildCount,
            int staleReturns,
            Map<String, Integer> sourceCounts,
            long maxRequestElapsedMs,
            long wallElapsedMs,
            boolean freshAfterWait,
            long waitPollMs,
            List<HotKeyResultItem> results,
            int instancePort) {}
}
