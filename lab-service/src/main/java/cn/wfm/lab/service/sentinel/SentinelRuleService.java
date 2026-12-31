package cn.wfm.lab.service.sentinel;

import cn.wfm.lab.service.sentinel.SentinelDtos.DegradeRuleView;
import cn.wfm.lab.service.sentinel.SentinelDtos.FlowRuleView;
import cn.wfm.lab.service.sentinel.SentinelDtos.RulesResponse;
import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sentinel 规则通过 Nacos 配置中心下发 + 监听，保证所有 lab-service 实例拿到同一份规则。 限流与熔断分别存两份配置（lab-sentinel-flow.json /
 * lab-sentinel-degrade.json）， 避免改一种规则时把另一种规则的旧快照覆盖回去。
 */
@Service
public class SentinelRuleService {

    private static final Logger log = LoggerFactory.getLogger(SentinelRuleService.class);

    public static final String RES_HELLO = "lab-sentinel-hello";
    public static final String RES_SLOW = "lab-sentinel-slow";
    public static final String FLOW_DATA_ID = "lab-sentinel-flow.json";
    public static final String DEGRADE_DATA_ID = "lab-sentinel-degrade.json";
    private static final String GROUP = "DEFAULT_GROUP";

    private final NacosConfigManager nacosConfigManager;
    private final ObjectMapper objectMapper;
    private volatile List<FlowRule> flowRules = List.of();
    private volatile List<DegradeRule> degradeRules = List.of();

    public SentinelRuleService(NacosConfigManager nacosConfigManager, ObjectMapper objectMapper) {
        this.nacosConfigManager = nacosConfigManager;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        ConfigService configService = nacosConfigManager.getConfigService();
        try {
            String flow =
                    configService.getConfigAndSignListener(
                            FLOW_DATA_ID,
                            GROUP,
                            3000,
                            new Listener() {
                                @Override
                                public void receiveConfigInfo(String configInfo) {
                                    applyFlowJson(configInfo);
                                }

                                @Override
                                public java.util.concurrent.Executor getExecutor() {
                                    return null;
                                }
                            });
            if (flow != null && !flow.isBlank()) {
                applyFlowJson(flow);
            }
            String degrade =
                    configService.getConfigAndSignListener(
                            DEGRADE_DATA_ID,
                            GROUP,
                            3000,
                            new Listener() {
                                @Override
                                public void receiveConfigInfo(String configInfo) {
                                    applyDegradeJson(configInfo);
                                }

                                @Override
                                public java.util.concurrent.Executor getExecutor() {
                                    return null;
                                }
                            });
            if (degrade != null && !degrade.isBlank()) {
                applyDegradeJson(degrade);
            }
            log.info("Sentinel 规则已接入 Nacos 配置 {} / {}（{}）", FLOW_DATA_ID, DEGRADE_DATA_ID, GROUP);
        } catch (Exception e) {
            log.warn("初始化 Sentinel Nacos 规则失败: {}", e.getMessage());
        }
    }

    public synchronized RulesResponse applyFlowRule(double qps) {
        if (qps <= 0 || qps > 10000) {
            throw new IllegalArgumentException("qps 需在 (0, 10000] 之间");
        }
        FlowRule rule = new FlowRule(RES_HELLO);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        rule.setCount(qps);
        rule.setControlBehavior(RuleConstant.CONTROL_BEHAVIOR_DEFAULT);
        rule.setLimitApp("default");
        flowRules = List.of(rule);
        FlowRuleManager.loadRules(flowRules);
        publish(FLOW_DATA_ID, flowToJson());
        return rules();
    }

    public synchronized RulesResponse clearFlowRule() {
        flowRules = List.of();
        FlowRuleManager.loadRules(List.of());
        publish(FLOW_DATA_ID, emptyFlowJson());
        return rules();
    }

    public synchronized RulesResponse applyDegradeRule(
            double rtMs, int timeWindowSeconds, int minRequestAmount) {
        if (rtMs <= 0) {
            throw new IllegalArgumentException("rtMs 需大于 0");
        }
        int window = Math.max(1, Math.min(timeWindowSeconds, 120));
        int minReq = Math.max(1, Math.min(minRequestAmount, 100));
        DegradeRule rule = new DegradeRule(RES_SLOW);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_RT);
        rule.setCount(rtMs);
        rule.setTimeWindow(window);
        rule.setMinRequestAmount(minReq);
        rule.setStatIntervalMs(1000);
        rule.setSlowRatioThreshold(0.5);
        degradeRules = List.of(rule);
        DegradeRuleManager.loadRules(degradeRules);
        publish(DEGRADE_DATA_ID, degradeToJson());
        return rules();
    }

    public synchronized RulesResponse clearDegradeRule() {
        degradeRules = List.of();
        DegradeRuleManager.loadRules(List.of());
        publish(DEGRADE_DATA_ID, emptyDegradeJson());
        return rules();
    }

    public RulesResponse rules() {
        List<FlowRuleView> flows = new ArrayList<>();
        for (FlowRule rule : flowRules) {
            flows.add(
                    FlowRuleView.builder()
                            .resource(rule.getResource())
                            .grade("QPS")
                            .count(rule.getCount())
                            .controlBehavior(
                                    rule.getControlBehavior() == 0
                                            ? "快速失败"
                                            : String.valueOf(rule.getControlBehavior()))
                            .build());
        }
        List<DegradeRuleView> degrades = new ArrayList<>();
        for (DegradeRule rule : degradeRules) {
            degrades.add(
                    DegradeRuleView.builder()
                            .resource(rule.getResource())
                            .grade(
                                    rule.getGrade() == RuleConstant.DEGRADE_GRADE_RT
                                            ? "慢调用比例(平均RT)"
                                            : String.valueOf(rule.getGrade()))
                            .rtMs(rule.getCount())
                            .timeWindowSeconds(rule.getTimeWindow())
                            .minRequestAmount(rule.getMinRequestAmount())
                            .statIntervalMs(rule.getStatIntervalMs())
                            .slowRatioThreshold(rule.getSlowRatioThreshold())
                            .build());
        }
        return RulesResponse.builder().flowRules(flows).degradeRules(degrades).build();
    }

    private void publish(String dataId, String json) {
        try {
            boolean ok = nacosConfigManager.getConfigService().publishConfig(dataId, GROUP, json);
            if (!ok) {
                log.warn("发布 Sentinel 规则到 Nacos 返回 false: {}", dataId);
            }
        } catch (Exception e) {
            log.warn("发布 Sentinel 规则到 Nacos 失败: {} - {}", dataId, e.getMessage());
        }
    }

    private String flowToJson() {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            ArrayNode flows = root.putArray("flow");
            for (FlowRule rule : flowRules) {
                ObjectNode node = flows.addObject();
                node.put("resource", rule.getResource());
                node.put("grade", rule.getGrade());
                node.put("count", rule.getCount());
                node.put("controlBehavior", rule.getControlBehavior());
                node.put("limitApp", rule.getLimitApp());
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("序列化限流规则失败", e);
        }
    }

    private String degradeToJson() {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            ArrayNode degrades = root.putArray("degrade");
            for (DegradeRule rule : degradeRules) {
                ObjectNode node = degrades.addObject();
                node.put("resource", rule.getResource());
                node.put("grade", rule.getGrade());
                node.put("count", rule.getCount());
                node.put("timeWindow", rule.getTimeWindow());
                node.put("minRequestAmount", rule.getMinRequestAmount());
                node.put("statIntervalMs", rule.getStatIntervalMs());
                node.put("slowRatioThreshold", rule.getSlowRatioThreshold());
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("序列化熔断规则失败", e);
        }
    }

    private String emptyFlowJson() {
        return "{\"flow\":[]}";
    }

    private String emptyDegradeJson() {
        return "{\"degrade\":[]}";
    }

    private synchronized void applyFlowJson(String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            List<FlowRule> flows = new ArrayList<>();
            JsonNode flowNodes = root.path("flow");
            if (flowNodes.isArray()) {
                for (JsonNode node : flowNodes) {
                    FlowRule rule = new FlowRule();
                    rule.setResource(node.path("resource").asText());
                    rule.setGrade(node.path("grade").asInt(RuleConstant.FLOW_GRADE_QPS));
                    rule.setCount(node.path("count").asDouble());
                    rule.setControlBehavior(
                            node.path("controlBehavior")
                                    .asInt(RuleConstant.CONTROL_BEHAVIOR_DEFAULT));
                    rule.setLimitApp(node.path("limitApp").asText("default"));
                    flows.add(rule);
                }
            }
            flowRules = List.copyOf(flows);
            FlowRuleManager.loadRules(flowRules);
            log.info("已从 Nacos 加载 Sentinel 限流规则：{} 条", flowRules.size());
        } catch (Exception e) {
            log.warn("解析 Nacos 中的 Sentinel 限流规则失败: {}", e.getMessage());
        }
    }

    private synchronized void applyDegradeJson(String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            List<DegradeRule> degrades = new ArrayList<>();
            JsonNode degradeNodes = root.path("degrade");
            if (degradeNodes.isArray()) {
                for (JsonNode node : degradeNodes) {
                    DegradeRule rule = new DegradeRule();
                    rule.setResource(node.path("resource").asText());
                    rule.setGrade(node.path("grade").asInt(RuleConstant.DEGRADE_GRADE_RT));
                    rule.setCount(node.path("count").asDouble());
                    rule.setTimeWindow(node.path("timeWindow").asInt(5));
                    rule.setMinRequestAmount(node.path("minRequestAmount").asInt(5));
                    rule.setStatIntervalMs(node.path("statIntervalMs").asInt(1000));
                    rule.setSlowRatioThreshold(node.path("slowRatioThreshold").asDouble(0.5));
                    degrades.add(rule);
                }
            }
            degradeRules = List.copyOf(degrades);
            DegradeRuleManager.loadRules(degradeRules);
            log.info("已从 Nacos 加载 Sentinel 熔断规则：{} 条", degradeRules.size());
        } catch (Exception e) {
            log.warn("解析 Nacos 中的 Sentinel 熔断规则失败: {}", e.getMessage());
        }
    }
}
