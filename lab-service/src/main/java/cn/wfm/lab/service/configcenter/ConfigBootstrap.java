package cn.wfm.lab.service.configcenter;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class ConfigBootstrap implements ApplicationRunner {

    private final ConfigCenterService configCenterService;

    public ConfigBootstrap(ConfigCenterService configCenterService) {
        this.configCenterService = configCenterService;
    }

    @Override
    public void run(ApplicationArguments args) {
        configCenterService.ensureDefaults();
    }
}
