import { useRef, useState } from "react";
import { api } from "../../api/http";
import { usePolling } from "../../utils/usePolling";
import { Callout } from "../common/Callout";
import styles from "./labs.module.css";
import { SentinelDegradeCard, type DegradeRuleView } from "./SentinelDegradeCard";
import { SentinelFlowCard, type FlowRuleView } from "./SentinelFlowCard";

interface RulesResp {
  flowRules: FlowRuleView[];
  degradeRules: DegradeRuleView[];
}

export function SentinelPanel() {
  const [loaded, setLoaded] = useState(false);
  const [flowRules, setFlowRules] = useState<FlowRuleView[]>([]);
  const [degradeRules, setDegradeRules] = useState<DegradeRuleView[]>([]);
  const signature = useRef("");

  // 规则持久化在 Nacos，页面刷新或重新进入后需要主动拉一次，否则 UI 会显示“未设置规则”；
  // 同时轮询能感知另一个实例/其他页面下发的规则变化。内容没变就不 setState，避免每 4 秒无谓重渲染。
  const loadRules = async () => {
    try {
      const resp = await api.get<RulesResp>("/api/sentinel/rules");
      setLoaded(true);
      const next = JSON.stringify([resp.flowRules, resp.degradeRules]);
      if (next !== signature.current) {
        signature.current = next;
        setFlowRules(resp.flowRules);
        setDegradeRules(resp.degradeRules);
      }
    } catch {
      // 下一轮重试
    }
  };

  usePolling(loadRules, 4000);

  return (
    <div className={styles.panel}>
      <Callout title="原理：">
        <code>@SentinelResource</code> 标记的资源会被 Sentinel 环绕；QPS 流控超过阈值直接走 blockHandler（返回
        429），慢调用熔断在统计窗口内 RT 超阈值且慢调用比例 ≥ 50% 后打开断路器，后续请求走
        blockHandler（DegradeException）指定时间窗。规则通过 Nacos 配置文件 <code>lab-sentinel-flow.json</code> /{" "}
        <code>lab-sentinel-degrade.json</code> 同步给两个 lab-service 实例。
      </Callout>

      <div className={styles.split}>
        <SentinelFlowCard loaded={loaded} flowRules={flowRules} onRefresh={loadRules} />
        <SentinelDegradeCard loaded={loaded} degradeRules={degradeRules} onRefresh={loadRules} />
      </div>

      <Callout tone="warn" title="提示：">
        若「并发轰炸 20 次」全部 200，请确认已先下发限流规则（阈值 2 比较合适）；并发请求会经网关分摊到 18001 / 18004
        两个实例，各实例独立统计 QPS，但规则一致（由 Nacos 同步）。
      </Callout>
    </div>
  );
}
