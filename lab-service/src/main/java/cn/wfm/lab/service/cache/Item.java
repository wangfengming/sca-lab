package cn.wfm.lab.service.cache;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Builder;

@Builder
public record Item(long id, String name, BigDecimal price, int stock, LocalDateTime updatedAt) {
}
