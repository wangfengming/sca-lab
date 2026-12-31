package cn.wfm.lab.service.cache;

/** L1 / L2 中保存的统一结构：nullFlag=true 表示“空值缓存”（防穿透）。 */
public record CachedItem(boolean nullFlag, Item item) {

    public static CachedItem of(Item item) {
        return new CachedItem(false, item);
    }

    public static CachedItem empty() {
        return new CachedItem(true, null);
    }
}
