package cn.wfm.lab.service.discovery;

import cn.wfm.lab.service.config.ApiResponse;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderInfo;
import cn.wfm.lab.service.discovery.DiscoveryDtos.ProviderWork;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

/** Feign 降级：provider 不可用 / 调用异常时由 SentinelFeign 创建这个兜底实现，返回统一错误响应。 */
@Component
public class ProviderClientFallbackFactory implements FallbackFactory<ProviderClient> {

    @Override
    public ProviderClient create(Throwable cause) {
        String reason =
                cause == null
                        ? "provider 不可用"
                        : cause.getClass().getSimpleName() + ": " + cause.getMessage();
        return new ProviderClient() {
            @Override
            public ApiResponse<ProviderInfo> info() {
                return ApiResponse.error(
                        ApiResponse.CODE_DEPENDENCY_FALLBACK, "provider 降级: " + reason);
            }

            @Override
            public ApiResponse<ProviderWork> work(long ms, boolean fail) {
                return ApiResponse.error(
                        ApiResponse.CODE_DEPENDENCY_FALLBACK, "provider 降级: " + reason);
            }
        };
    }
}
