package cn.wfm.lab.service.health;

import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.health.HealthDtos.ComponentCheck;
import cn.wfm.lab.service.health.HealthDtos.HealthResponse;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final InstanceInfo instanceInfo;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;

    public HealthController(
            InstanceInfo instanceInfo, JdbcTemplate jdbcTemplate, StringRedisTemplate redis) {
        this.instanceInfo = instanceInfo;
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        Map<String, ComponentCheck> components = new LinkedHashMap<>();
        components.put(
                "mysql", check(() -> jdbcTemplate.queryForObject("SELECT 1", Integer.class)));
        components.put(
                "redis",
                check(() -> redis.opsForValue().setIfAbsent("lab:health:ping", "1") != null));
        return HealthResponse.builder()
                .status("UP")
                .service("lab-service")
                .timestamp(Instant.now().toEpochMilli())
                .instancePort(instanceInfo.port())
                .instanceId(instanceInfo.instanceId())
                .components(components)
                .build();
    }

    private ComponentCheck check(Check check) {
        try {
            check.run();
            return ComponentCheck.builder().ok(true).build();
        } catch (Exception e) {
            return ComponentCheck.builder()
                    .ok(false)
                    .error(e.getClass().getSimpleName() + ": " + e.getMessage())
                    .build();
        }
    }

    @FunctionalInterface
    private interface Check {
        Object run() throws Exception;
    }
}
