package cn.wfm.lab.service.configcenter;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 通过 Nacos ConfigService 读写 lab-service.properties，用来演示配置中心读写与热更新。 */
@Service
public class ConfigCenterService {

    public static final String DATA_ID = "lab-service.properties";
    public static final String GROUP = "DEFAULT_GROUP";

    public static final String DEFAULTS =
            """
            lab.dynamic.greeting=你好，Spring Cloud Alibaba
            lab.dynamic.l1-enabled=true
            lab.dynamic.cache-ttl-seconds=60
            """;

    private static final Logger log = LoggerFactory.getLogger(ConfigCenterService.class);

    private final NacosConfigManager nacosConfigManager;

    public ConfigCenterService(NacosConfigManager nacosConfigManager) {
        this.nacosConfigManager = nacosConfigManager;
    }

    private ConfigService configService() {
        return nacosConfigManager.getConfigService();
    }

    /** 首次启动时 Nacos 里还没有这份配置，写入默认值；已存在则不动。 */
    public void ensureDefaults() {
        try {
            String content = configService().getConfig(DATA_ID, GROUP, 3000);
            if (content == null || content.isBlank()) {
                configService().publishConfig(DATA_ID, GROUP, DEFAULTS);
                log.info("已在 Nacos 创建默认配置 {}（{}）", DATA_ID, GROUP);
            }
        } catch (Exception e) {
            log.warn("初始化 Nacos 配置失败（可稍后在配置中心页面发布）: {}", e.getMessage());
        }
    }

    public String read() {
        try {
            String content = configService().getConfig(DATA_ID, GROUP, 2000);
            return content == null ? "" : content;
        } catch (NacosException e) {
            throw new IllegalStateException("读取 Nacos 配置失败: " + e.getMessage(), e);
        }
    }

    public String publish(String content) {
        try {
            boolean ok = configService().publishConfig(DATA_ID, GROUP, content);
            if (!ok) {
                throw new IllegalStateException("Nacos publishConfig 返回 false");
            }
            return content;
        } catch (NacosException e) {
            throw new IllegalStateException("发布 Nacos 配置失败: " + e.getMessage(), e);
        }
    }
}
