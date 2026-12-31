package cn.wfm.lab.service.cache;

import lombok.Builder;

/** L1 / L2 中保存的统一结构：nullFlag=true 表示“空值缓存”（防穿透）。 */
@Builder
public record CachedItem(boolean nullFlag, Item item) {

    public static CachedItem of(Item item) {
        return CachedItem.builder().nullFlag(false).item(item).build();
    }

    public static CachedItem empty() {
        return CachedItem.builder().nullFlag(true).build();
    }
}
