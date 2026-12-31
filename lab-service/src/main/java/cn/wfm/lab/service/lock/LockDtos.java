package cn.wfm.lab.service.lock;

import lombok.Builder;

/** lock 域的请求 DTO 与响应 VO。 */
public final class LockDtos {

    private LockDtos() {}

    @Builder
    public record LockDemoRequest(
            String mode, Integer threads, Integer incrementsPerThread, Long workMs, Long leaseMs) {
        public LockDemoRequest {
            if (mode == null || mode.isBlank()) {
                mode = "redis";
            }
            if (threads == null) {
                threads = 8;
            }
            if (incrementsPerThread == null) {
                incrementsPerThread = 10;
            }
            if (workMs == null) {
                workMs = 5L;
            }
            if (leaseMs == null) {
                leaseMs = 3000L;
            }
        }
    }

    @Builder
    public record LockDemoResponse(
            String mode,
            int threads,
            int incrementsPerThread,
            long expected,
            long actual,
            long lostUpdates,
            long workMs,
            long leaseMs,
            long elapsedMs,
            int errors,
            int instancePort) {}
}
