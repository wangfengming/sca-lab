package cn.wfm.lab.service.health;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.InstanceInfo;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final InstanceInfo instanceInfo;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;

    public HealthController(InstanceInfo instanceInfo, JdbcTemplate jdbcTemplate, StringRedisTemplate redis) {
        this.instanceInfo = instanceInfo;
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> components = new LinkedHashMap<>();
        components.put("mysql", check(() -> jdbcTemplate.queryForObject("SELECT 1", Integer.class)));
        components.put("redis", check(() -> redis.opsForValue().setIfAbsent("lab:health:ping", "1") != null));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("service", "lab-service");
        body.put("timestamp", Instant.now().toEpochMilli());
        body.putAll(instanceInfo.view());
        body.put("components", components);
        return body;
    }

    private Map<String, Object> check(Check check) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            check.run();
            result.put("ok", true);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return result;
    }

    @FunctionalInterface
    private interface Check {
        Object run() throws Exception;
    }
}
