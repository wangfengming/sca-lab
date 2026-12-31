package cn.wfm.lab.provider;

import lombok.Builder;

/** provider 实例信息（跨服务 DTO）。 */
@Builder
public record ProviderInfo(String instanceId, int port, String host, long timestamp) {
}
