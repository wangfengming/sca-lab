#!/usr/bin/env bash
# 端到端冒烟验证：覆盖 Nacos 配置/发现、Feign、Sentinel、缓存、分布式锁、延迟队列、Outbox、RocketMQ、MySQL 索引实验。
# 前置：./scripts/infra-up.sh && ./scripts/start-backend.sh
set -uo pipefail
cd "$(dirname "$0")/.."
B="${GATEWAY:-http://127.0.0.1:18000}"
PASS=0

fail() { echo "FAIL: $1"; [ -n "${2:-}" ] && echo "  响应: ${2:0:500}"; exit 1; }
pass() { PASS=$((PASS + 1)); echo "PASS [$PASS] $1"; }
check_json() {
  local desc="$1" json="$2" expr="$3"
  if echo "$json" | python3 -c "import sys,json; r=json.load(sys.stdin); assert r.get('code')==0, r; d=r.get('data'); assert ($expr), d" 2>/dev/null; then
    pass "$desc"
  else
    fail "$desc" "$json"
  fi
}

echo "== 0. 健康检查 =="
check_json "health: status UP, MySQL/Redis OK" "$(curl -fsS --max-time 5 "$B/api/health")" "d['status']=='UP' and d['components']['mysql']['ok'] and d['components']['redis']['ok']"
UNKNOWN_STATUS=$(curl -sS --max-time 5 -o /tmp/sca_e2e_unknown.json -w '%{http_code}' "$B/api/no-such-path")
[ "$UNKNOWN_STATUS" = "404" ] && pass "unknown path returns HTTP 404" || fail "unknown path returns HTTP 404" "status=$UNKNOWN_STATUS"
if python3 -c "import json; d=json.load(open('/tmp/sca_e2e_unknown.json')); assert d['code']==40400 and '接口不存在' in d['msg'] and d['data'] is None, d" 2>/dev/null; then
  pass "unknown path returns NOT_FOUND body"
else
  fail "unknown path returns NOT_FOUND body" "$(cat /tmp/sca_e2e_unknown.json)"
fi
PROVIDER_404_STATUS=$(curl -sS --max-time 5 -o /tmp/sca_e2e_provider404.json -w '%{http_code}' "$B/provider/api/no-such-path")
if [ "$PROVIDER_404_STATUS" = "404" ] && python3 -c "import json; d=json.load(open('/tmp/sca_e2e_provider404.json')); assert d['code']==40400 and d['data'] is None, d" 2>/dev/null; then
  pass "provider unknown path returns HTTP 404 + NOT_FOUND envelope"
else
  fail "provider unknown path returns HTTP 404 + NOT_FOUND envelope" "status=$PROVIDER_404_STATUS body=$(cat /tmp/sca_e2e_provider404.json)"
fi

echo "== 1. Nacos 配置中心 + @RefreshScope 热更新 =="
GREETING="e2e-greeting-$(date +%s)"
curl -fsS --max-time 5 -X POST "$B/api/config/publish" -H 'Content-Type: application/json' \
  -d "{\"greeting\":\"$GREETING\",\"l1Enabled\":true,\"cacheTtlSeconds\":60}" >/dev/null
sleep 2
check_json "config hot refresh applied" "$(curl -fsS --max-time 5 "$B/api/config/current")" "d['config']['greeting']=='$GREETING' and d['config']['cacheTtlSeconds']==60"
curl -fsS --max-time 5 -X POST "$B/api/config/publish" -H 'Content-Type: application/json' \
  -d '{"greeting":"你好，Spring Cloud Alibaba","l1Enabled":true,"cacheTtlSeconds":60}' >/dev/null

echo "== 2. Nacos 服务发现 + OpenFeign 轮询 =="
check_json "feign load balances across 2 providers" "$(curl -fsS --max-time 8 "$B/api/discovery/feign?times=6")" "len(d['distinctPorts'])>=2 and d['fallbackCount']==0"
check_json "nacos has lab-service and lab-provider instances" "$(curl -fsS --max-time 5 "$B/api/discovery/instances")" "len(d['lab-service'])>=2 and len(d['lab-provider'])>=2"

echo "== 3. Sentinel 限流 + 熔断（规则经 Nacos 同步） =="
curl -s --max-time 5 -X DELETE "$B/api/sentinel/rules/flow" >/dev/null || true
curl -s --max-time 5 -X DELETE "$B/api/sentinel/rules/degrade" >/dev/null || true
check_json "sentinel slow unwraps provider payload" "$(curl -fsS --max-time 5 "$B/api/sentinel/slow?slowMs=0")" "d['ok'] is True and isinstance(d.get('port'), int) and d.get('workedMs')==0"
curl -fsS --max-time 5 -X POST "$B/api/sentinel/rules/flow" -H 'Content-Type: application/json' -d '{"qps":1}' >/dev/null
sleep 2
FLOW_CODES=$(seq 1 12 | xargs -P 12 -I{} curl -s -o /dev/null -w '%{http_code}\n' --max-time 5 "$B/api/sentinel/hello" | sort | uniq -c | tr '\n' ' ')
echo "   12 并发 /api/sentinel/hello 状态统计: $FLOW_CODES"
echo "$FLOW_CODES" | grep -q '429' && pass "sentinel flow rule blocks excess QPS" || fail "sentinel flow rule" "$FLOW_CODES"
curl -fsS --max-time 5 -X DELETE "$B/api/sentinel/rules/flow" >/dev/null

curl -fsS --max-time 5 -X POST "$B/api/sentinel/rules/degrade" -H 'Content-Type: application/json' \
  -d '{"rtMs":100,"timeWindowSeconds":5,"minRequestAmount":2}' >/dev/null
sleep 2
# 先并发 4 次慢调用（每个实例各 2 次，平均 RT 300ms > 100ms 且慢调用比例 100%），触发断路器打开
seq 1 4 | xargs -P 4 -I{} curl -s -o /dev/null --max-time 5 "$B/api/sentinel/slow?slowMs=300"
sleep 1
DEGRADE_CODES=""
for i in 1 2 3 4; do
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$B/api/sentinel/slow?slowMs=300")
  DEGRADE_CODES="$DEGRADE_CODES $code"
done
echo "   熔断打开后 4 次调用状态码:$DEGRADE_CODES"
echo "$DEGRADE_CODES" | grep -q '429' && pass "sentinel degrade opens circuit" || fail "sentinel degrade" "$DEGRADE_CODES"
curl -fsS --max-time 5 -X DELETE "$B/api/sentinel/rules/degrade" >/dev/null
echo "== 4. 多级缓存：穿透/击穿/雪崩/失效广播 =="
curl -fsS --max-time 5 -X POST "$B/api/cache/stats/reset" >/dev/null
check_json "cache-aside query returns source" "$(curl -fsS --max-time 5 "$B/api/cache/item/2")" "d['source'] in ('L1','L2','DB') and d['item']['id']==2"
check_json "null-value caching prevents penetration" "$(curl -fsS --max-time 5 "$B/api/cache/item/987654")" "d['source'] in ('L1_NULL','L2_NULL','DB_NULL') and d['item'] is None"
check_json "hot key naive: N threads -> N db rebuilds" "$(curl -fsS --max-time 15 -X POST "$B/api/cache/hot" -H 'Content-Type: application/json' -d '{"itemId":2,"strategy":"naive","threads":6,"dbDelayMs":100}')" "d['dbRebuildCount']==6"
check_json "hot key mutex: N threads -> 1 db rebuild" "$(curl -fsS --max-time 15 -X POST "$B/api/cache/hot" -H 'Content-Type: application/json' -d '{"itemId":2,"strategy":"mutex","threads":6,"dbDelayMs":100}')" "d['dbRebuildCount']==1 and d['sourceCounts'].get('DB_REBUILD')==1"
check_json "hot key logical expire: async rebuild + stale returns" "$(curl -fsS --max-time 15 -X POST "$B/api/cache/hot" -H 'Content-Type: application/json' -d '{"itemId":2,"strategy":"logical","threads":6,"dbDelayMs":100,"logicalTtlMs":800}')" "d['dbRebuildCount']==1 and d['staleReturns']==6 and d['freshAfterWait']"
check_json "update invalidates cache and publishes message" "$(curl -fsS --max-time 5 -X PUT "$B/api/cache/item/2" -H 'Content-Type: application/json' -d '{"name":"实验商品-2","price":19.80,"stock":102}')" "d['updated'] and d['item']['name']=='实验商品-2'"

echo "== 5. 分布式锁：无锁丢更新 vs Redis 锁 =="
check_json "without lock loses updates" "$(curl -fsS --max-time 20 -X POST "$B/api/lock/demo" -H 'Content-Type: application/json' -d '{"mode":"none","threads":6,"incrementsPerThread":8,"workMs":5,"leaseMs":3000}')" "d['expected']==48 and d['actual']<d['expected'] and d['lostUpdates']>0"
check_json "with redis lock no lost updates" "$(curl -fsS --max-time 20 -X POST "$B/api/lock/demo" -H 'Content-Type: application/json' -d '{"mode":"redis","threads":6,"incrementsPerThread":8,"workMs":3,"leaseMs":3000}')" "d['expected']==48 and d['actual']==48 and d['lostUpdates']==0"

echo "== 6. 延迟队列：ZSet + Lua + BRPOPLPUSH + 重试/死信 =="
curl -fsS --max-time 5 -X POST "$B/api/delay/reset" >/dev/null
DELAY_PAYLOAD="e2e-delay-$(date +%s)"
curl -fsS --max-time 5 -X POST "$B/api/delay/jobs" -H 'Content-Type: application/json' -d "{\"delayMs\":300,\"payload\":\"$DELAY_PAYLOAD\"}" >/dev/null
curl -fsS --max-time 5 -X POST "$B/api/delay/jobs" -H 'Content-Type: application/json' -d '{"delayMs":200,"payload":"e2e-dead","fail":true}' >/dev/null
sleep 3
check_json "delayed job done" "$(curl -fsS --max-time 5 "$B/api/delay/state")" "any(j['state']=='DONE' and j.get('payload')=='$DELAY_PAYLOAD' for j in d['jobs'])"
sleep 5
check_json "failing job retried then dead-lettered" "$(curl -fsS --max-time 5 "$B/api/delay/state")" "any(j['state']=='DEAD' and j.get('payload')=='e2e-dead' and j.get('retries')==3 for j in d['jobs'])"

echo "== 7. Outbox 本地消息表 + 幂等消费（经 RocketMQ 投递） =="
BIZ="e2e-biz-$(date +%s)"
curl -fsS --max-time 5 -X POST "$B/api/outbox/orders" -H 'Content-Type: application/json' \
  -d "{\"bizId\":\"$BIZ\",\"amount\":66.6,\"simulateSendFail\":true}" >/dev/null
OUTBOX_OK=0
OUTBOX_JSON=""
for i in $(seq 1 25); do
  OUTBOX_JSON=$(curl -fsS --max-time 5 "$B/api/outbox/state")
  if echo "$OUTBOX_JSON" | python3 -c "import sys,json; r=json.load(sys.stdin); d=r['data']; assert r['code']==0 and any(o['biz_id']=='$BIZ' and o['status']=='PAID' for o in d['orders']) and any(x['event_id'] and x['status']=='SENT' for x in d['outboxes'])" 2>/dev/null; then
    OUTBOX_OK=1
    break
  fi
  sleep 1
done
if [ "$OUTBOX_OK" = "1" ]; then
  pass "outbox eventually SENT and order PAID"
else
  fail "outbox eventually SENT and order PAID" "$OUTBOX_JSON"
fi
DUP_BODY=$(printf '{"bizId":"%s","amount":66.6}' "$BIZ")
DUP_RESP=$(curl -fsS --max-time 5 -X POST "$B/api/outbox/orders" -H 'Content-Type: application/json' -d "$DUP_BODY")
check_json "duplicate bizId is idempotent at API" "$DUP_RESP" "d['duplicateRequest'] is True"

echo "== 8. RocketMQ：Spring Cloud Stream RocketMQ binder =="
curl -fsS --max-time 5 -X POST "$B/api/mq/reset" >/dev/null
MQ_CONTENT="e2e-mq-$(date +%s)"
check_json "send rocketmq message" "$(curl -fsS --max-time 15 -X POST "$B/api/mq/send" -H 'Content-Type: application/json' -d "{\"content\":\"$MQ_CONTENT\"}")" "d['sent'] is True"
MQ_OK=0
MQ_JSON=""
for i in $(seq 1 15); do
  MQ_JSON=$(curl -fsS --max-time 5 "$B/api/mq/state")
  if echo "$MQ_JSON" | python3 -c "import sys,json; r=json.load(sys.stdin); d=r['data']; assert r['code']==0 and any(x['content']=='$MQ_CONTENT' and x['status']=='RECEIVED' for x in d['received'])" 2>/dev/null; then
    MQ_OK=1
    break
  fi
  sleep 1
done
if [ "$MQ_OK" = "1" ]; then
  pass "rocketmq consumer receives message"
else
  fail "rocketmq consumer receives message" "$MQ_JSON"
fi

echo "== 9. MySQL 索引实验 =="
curl -fsS --max-time 30 -X POST "$B/api/db/index/explain" -H 'Content-Type: application/json' -d '{"caseKey":"skip_leftmost"}' >/tmp/sca_e2e_skip.json
check_json "skip leftmost column -> full scan (type=ALL)" "$(cat /tmp/sca_e2e_skip.json)" "d['explain'][0]['type']=='ALL' and d['explain'][0]['key'] is None"
check_json "covering index uses Using index" "$(curl -fsS --max-time 30 -X POST "$B/api/db/index/explain" -H 'Content-Type: application/json' -d '{"caseKey":"covering"}')" "'Using index' in d['explain'][0]['Extra'] and d['rowCount']>0"
check_json "prefix index equality uses idx_remark_prefix" "$(curl -fsS --max-time 30 -X POST "$B/api/db/index/explain" -H 'Content-Type: application/json' -d '{"caseKey":"prefix_eq"}')" "d['explain'][0]['key']=='idx_remark_prefix'"
check_json "leftmost prefix all 3 columns (key_len=14)" "$(curl -fsS --max-time 30 -X POST "$B/api/db/index/explain" -H 'Content-Type: application/json' -d '{"caseKey":"full_composite"}')" "d['explain'][0]['key']=='idx_user_status_time' and d['explain'][0]['key_len']=='14' and d['rowCount']>0"

echo ""
echo "全部通过：$PASS 项检查"
