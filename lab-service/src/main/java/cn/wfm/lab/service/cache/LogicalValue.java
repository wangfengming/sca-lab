package cn.wfm.lab.service.cache;

import lombok.Builder;

/** 逻辑过期缓存：数据永远不真过期，靠 expireAt 字段判断是否“逻辑过期”。 */
@Builder
public record LogicalValue(Item item, long expireAt) {
}
