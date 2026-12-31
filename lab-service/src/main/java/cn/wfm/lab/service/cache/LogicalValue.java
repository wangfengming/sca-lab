package cn.wfm.lab.service.cache;

/** 逻辑过期缓存：数据永远不真过期，靠 expireAt 字段判断是否“逻辑过期”。 */
public record LogicalValue(Item item, long expireAt) {
}
