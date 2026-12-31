package cn.wfm.lab.service.common;

import lombok.Builder;

/** 重置/清空类操作的统一出参 VO。 */
@Builder
public record OperationResult(boolean reset, int instancePort) {

    public static OperationResult ok(int instancePort) {
        return OperationResult.builder().reset(true).instancePort(instancePort).build();
    }
}
