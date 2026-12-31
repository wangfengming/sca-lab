package cn.wfm.lab.provider;

import lombok.Builder;

/** provider 模拟耗时调用结果（跨服务 DTO）。 */
@Builder
public record ProviderWork(
        String instanceId, int port, String host, long timestamp, long workedMs) {}
