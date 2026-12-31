# SCA Lab · Spring Cloud Alibaba 学习实验台

一个面向学习的 Spring Cloud Alibaba 微服务实验项目：**Spring Cloud Gateway + Nacos 注册/配置 + OpenFeign/LoadBalancer + Sentinel + Spring Cloud Stream RocketMQ**，外加围绕 **Redis 缓存/锁/延迟队列、MySQL 索引、Outbox 本地消息表** 的可交互实验，并配了一套 React 19 + Vite 的前端界面，所有功能都能在页面上点按钮触发并观察结果。

> 学习用，仅本地运行，不连接生产。

## 快速开始

环境要求：JDK 17、Maven 3.9+、Node 20 + pnpm、Docker（macOS 已验证）；在 IDE 中打开项目需安装 Lombok 插件并开启 annotation processing（Maven 命令行构建无需额外配置）。

```bash
cd ~/Dev/tmp/sca-lab

# 1) 启动基础设施：MySQL(13306) / Redis(16379) / Nacos(8848, 控制台 18080) / RocketMQ(9876,10911)
./scripts/infra-up.sh

# 2) 构建并启动后端：网关 18000 + lab-provider×2(18002/18003) + lab-service×2(18001/18004)
./scripts/start-backend.sh

# 3) 启动前端开发服务器（15173，/api 代理到网关 18000）
./scripts/start-web.sh

# 4) 端到端冒烟（28 项检查，覆盖全部实验）
./scripts/e2e.sh

# 5) 代码规范检查（后端 Spotless + Checkstyle；前端 ESLint + Prettier + tsc --noEmit）
./scripts/lint.sh
```

打开实验台：<http://127.0.0.1:15173> ；Nacos 控制台：<http://127.0.0.1:18080> 。

一键启动：`./scripts/start-all.sh`；只停后端：`./scripts/stop-backend.sh`；停前后端：`./scripts/stop-all.sh`；关闭容器：`./scripts/infra-down.sh`（保留 MySQL 数据卷）。

## 架构

```mermaid
flowchart LR
  Web[React + Vite<br/>:15173] -->|/api 反向代理| GW[lab-gateway<br/>Spring Cloud Gateway :18000]
  GW -->|lb://lab-service<br/>Nacos 轮询| S1[lab-service :18001]
  GW -->|lb://lab-service| S2[lab-service :18004]
  S1 -->|OpenFeign + LoadBalancer<br/>lb://lab-provider| P1[lab-provider :18002]
  S1 --> P2[lab-provider :18003]
  S2 --> P1
  S2 --> P2
  S1 --- Nacos[(Nacos :8848<br/>注册/配置)]
  S2 --- Nacos
  GW --- Nacos
  P1 --- Nacos
  P2 --- Nacos
  S1 --- MySQL[(MySQL :13306<br/>lab)]
  S2 --- MySQL
  S1 --- Redis[(Redis :16379)]
  S2 --- Redis
  S1 --- RMQ[(RocketMQ<br/>NameServer :9876 / Broker :10911)]
  S2 --- RMQ
```

- **lab-gateway**：Spring Cloud Gateway（WebFlux）做路由与负载均衡：`/api/**` → `lb://lab-service`，`/provider/**` → `lb://lab-provider`（StripPrefix=1）。
- **lab-provider**：最小下游服务，提供 `/api/provider/info`、`/api/provider/work`（模拟耗时与失败），启动两个实例演示 Nacos 注册与 OpenFeign 轮询。
- **lab-service**：所有实验接口都在这里，双实例部署用来观察配置广播、本地 L1 缓存与 Pub/Sub 失效、Sentinel 规则分发、Redis 竞争消费。
- **web**：React 19 + Vite + TypeScript + CSS Modules，左侧导航对应一个个实验，每页有原理说明、操作按钮、实时结果。

## 版本矩阵

| 组件 | 版本 |
|---|---|
| Java | 17 |
| Spring Boot | 3.5.15 |
| Spring Cloud | 2025.0.3 |
| Spring Cloud Alibaba | 2025.0.0.0 |
| Lombok | 1.18.38（Spring Boot BOM 管理，`@Builder` 生成 builder） |
| Nacos Server / Client | 3.0.2 / 3.0.3 |
| Sentinel | 1.8.9 |
| RocketMQ | 5.3.1（apache/rocketmq 镜像） |
| MySQL | 8.4（容器 13306） |
| Redis | 7-alpine（容器 16379） |
| 前端 | React 19 + Vite 6 + TypeScript 5.7 |

## 端口与资源

| 服务 | 端口 | 说明 |
|---|---|---|
| 前端 Vite | 15173 | `pnpm dev`，`/api`、`/provider` 代理到 18000 |
| lab-gateway | 18000 | Spring Cloud Gateway |
| lab-service ×2 | 18001 / 18004 | 双实例，网关轮询 |
| lab-provider ×2 | 18002 / 18003 | 双实例，Feign 轮询 |
| Nacos | 8848（gRPC 9848/9849） | 控制台映射到 18080，`NACOS_AUTH_ENABLE=false`（本地学习用） |
| MySQL | 13306 | 库 `lab`，账号 `lab / lab123` |
| Redis | 16379 | 配置文件 `docker/redis/redis.conf` |
| RocketMQ | 9876 / 10911 | `brokerIP1=127.0.0.1`（见 `docker/rocketmq/broker.conf`） |

## 目录结构

```
sca-lab/
├── docker-compose.yml          # MySQL / Redis / Nacos / RocketMQ
├── docker/
│   ├── redis/redis.conf        # 含 lazyfree-* 等注释
│   └── rocketmq/broker.conf
├── scripts/
│   ├── infra-up.sh / infra-down.sh
│   ├── start-backend.sh / stop-backend.sh
│   ├── start-web.sh
│   ├── start-all.sh / stop-all.sh
│   ├── lint.sh / format.sh     # 后端 + 前端规范检查 / 自动格式化
│   └── e2e.sh                  # 28 项端到端断言
├── config/checkstyle/checkstyle.xml  # Checkstyle 规则配置
├── lab-gateway/                # Spring Cloud Gateway
├── lab-provider/               # Nacos 下游服务
├── lab-service/                # 所有实验接口
│   └── src/main/java/cn/wfm/lab/service/
│       ├── configcenter/       # Nacos 配置读取/发布 + @RefreshScope
│       ├── discovery/          # OpenFeign + 负载均衡 + 降级
│       ├── sentinel/           # 限流/熔断规则（经 Nacos 同步）
│       ├── cache/              # 多级缓存、击穿对比、Pub/Sub 失效
│       ├── lock/               # Redis 分布式锁与 Lua 解锁
│       ├── delay/              # 延迟队列 + 可靠消费 + 死信
│       ├── outbox/             # 本地消息表 + 幂等消费（RocketMQ 投递）
│       ├── mq/                 # Spring Cloud Stream RocketMQ
│       ├── dbindex/            # MySQL 100 万行索引实验
│       └── startup/            # 幂等初始化商品与计数
└── web/                        # React 19 + Vite + TS + CSS Modules
```

## 实验清单（对应前端左侧导航）

| 实验 | 关键技术 | 前端/接口 | 对应学习点 |
|---|---|---|---|
| 配置中心 Nacos | `spring.config.import=nacos:` + `@RefreshScope` | `/api/config/current`、`/api/config/publish` | 配置热更新：为什么 `RefreshScope` 是销毁重建 Bean |
| 服务发现与 Feign | Nacos Discovery、OpenFeign、LoadBalancer、`fallbackFactory` | `/api/discovery/instances`、`/api/discovery/feign` | 注册发现、轮询负载均衡、降级兜底 |
| Sentinel 限流熔断 | `@SentinelResource` + blockHandler、规则经 Nacos 分发 | `/api/sentinel/**` | QPS 快速失败、慢调用熔断（DegradeException） |
| 多级缓存与热点 Key | Caffeine L1 + Redis L2 + Pub/Sub 失效、空值缓存、TTL 抖动 | `/api/cache/**` | 缓存穿透/击穿/雪崩、mutex vs 逻辑过期、失效广播 |
| 分布式锁 | SET NX PX + Lua 比较 token 解锁 | `/api/lock/demo` | 并发丢更新、分布式锁的正确解锁 |
| 延迟队列 | ZSet 到期 + Lua 原子搬运 + `BRPOPLPUSH` + 可见性超时 + 死信 | `/api/delay/**` | 延迟队列、可靠队列、重复消费与确认 |
| Outbox 本地消息表 | 同本地事务写业务+欠条、兜底轮询、RocketMQ 投递、唯一键幂等消费 | `/api/outbox/**` | 先写欠条再发、兜底重发、消费幂等（RocketMQ 发送确认/重投） |
| RocketMQ | Spring Cloud Stream + RocketMQ binder | `/api/mq/**` | 函数式绑定、发送等确认、消费异常触发 broker 重投 |
| MySQL 索引实验 | EXPLAIN + EXPLAIN ANALYZE | `/api/db/index/**` | 最左前缀、覆盖索引、前缀索引、filesort、深分页 |

### 1. Nacos 配置中心 + `RefreshScope` 热更新

- 配置文件：`lab-service.properties`（`DEFAULT_GROUP`），public 命名空间。服务启动时如果 Nacos 里没有它会写入默认三行：
  `lab.dynamic.greeting`、`lab.dynamic.l1-enabled`、`lab.dynamic.cache-ttl-seconds`。
- `DynamicConfig` 是 `@RefreshScope` Bean（代理）。Nacos 推送变更 → Spring Cloud 发布 RefreshEvent → 代理销毁旧 Bean，下次访问按新值创建；`RefreshTracker` 监听 `EnvironmentChangeEvent` 记录刷新次数和变更 key。
- 前端「配置中心 Nacos」：修改后点「发布并观察热更新」，观察两个实例的刷新次数依次 +1；把 `l1-enabled` 关掉后去缓存页查询，source 不再出现 L1。

### 2. 服务发现与 OpenFeign

- lab-provider 双实例注册到 Nacos；`ProviderClient` 用 `@FeignClient(name="lab-provider")`，LoadBalancer 默认轮询。`feign.sentinel.enabled=true` 开启 SentinelFeign，`ProviderClientFallbackFactory` 提供降级结果。
- 模拟降级：停掉两个 provider 进程后再点「调用 Feign 6 次」（重启执行 `./scripts/start-backend.sh`）。

### 3. Sentinel 限流与熔断

- 资源 `lab-sentinel-hello`（`@SentinelResource` 在 `SentinelDemoService` 上）：下发 QPS 阈值后并发请求，超过阈值的走 `helloBlocked` 返回 429（BlockException）。
- 资源 `lab-sentinel-slow`：通过 Feign 调用 provider 的 `/work?ms=300`。配置「慢调用比例（平均 RT）」规则：Rt 超阈值且慢调用比例 ≥ 50%（代码里设为 0.5）、请求数达到最小请求数后断路器打开，后续请求在时间窗内被 `DegradeException` 拦截。
- 规则**不是只存在单实例内存里**：`SentinelRuleService` 把限流/熔断规则分别写入 Nacos 的 `lab-sentinel-flow.json` / `lab-sentinel-degrade.json`，每个 lab-service 实例用 `ConfigService.getConfigAndSignListener` 监听并 `loadRules`，所以两个实例同时生效（对应生产中的 `sentinel-datasource-nacos` 思路，这里手写监听避免依赖额外 starter）。
- 前端慢调用实验是「先并发 8 次，再顺序 4 次」：只顺序调用时，网关把请求轮询到两个实例，每个实例每秒只有 2 次请求，达不到默认 `minRequestAmount=3`，断路器不会打开。并发请求用 `rawGet` 给每个 URL 追加唯一查询参数并 `cache: 'no-store'`——同一个 URL 并发 `fetch` 会被浏览器的 HTTP 缓存锁排成串行（实测 8 个请求变成 8×300ms），压不出熔断。

### 4. 多级缓存与热点 Key

- 读路径：L1 Caffeine（单实例、30s 写过期、最多 1000 条）→ L2 Redis（`lab:item:{id}`，TTL 取配置中心的值并加 ±20% 随机抖动防雪崩）→ MySQL `lab_item`。
- 空值缓存：不存在的商品（如 id=9999）写入 `{"nullFlag":true}` 标记（30s），防缓存穿透。
- 更新：`PUT /api/cache/item/{id}` 先写库，再删 L2、删本机 L1，然后 `PUBLISH lab:cache:invalidate id`；两个实例都订阅该频道，收到后只清自己的 L1（`RedisCacheConfig` + `invalidateLocal`）。对应「L1 是真的一层可摘的封装 + 失效广播」。
- 热点 key 击穿对比（`POST /api/cache/hot`，会清缓存并让 N 个线程同时请求）：
  - `naive`：无互斥，N 个线程全部未命中并回源（dbRebuildCount = 线程数）；
  - `mutex`：`SET NX PX` 互斥重建，只有 1 个线程查库回填，其余等待后命中缓存（dbRebuildCount = 1）；
  - `logical`：缓存存 `{item, expireAt}` 逻辑过期且不设 Redis 过期；所有请求立即返回旧值 STALE，抢到重建锁的唯一线程后台异步刷新（异步不阻塞，freshAfterWait 表示后台刷新完成）。

### 5. 分布式锁

- `RedisLockHelper`：加锁 `SET lock token NX PX leaseMs`；解锁用 Lua 先比较 token 再 DEL；另提供续期 Lua（watchdog 基础）。
- `POST /api/lock/demo`：对 `lab_counter(name='lock-demo')` 做「读 → sleep → 写回」。`mode=none` 会丢更新（丢失更新 > 0）；`mode=redis` 用锁串行化，actual == expected。前端可对比多次历史。

### 6. 延迟队列（ZSet + Lua + BRPOPLPUSH + 死信）

- 结构：ZSet `lab:delay:pending`（score=到期时间）→ Lua `PROMOTE_SCRIPT` 原子 `ZRANGEBYSCORE + ZREM + LPUSH` 到 List `lab:delay:ready` → worker 用 `rightPopAndLeftPush`（BRPOPLPUSH 语义）弹出并同时放入 `lab:delay:processing`。
- 成功：LREM processing（确认）；失败：不确认，留在 processing，`lab:delay:inflight` ZSet 记录可见性截止时间；定时器 `REQUEUE_SCRIPT` 把超时的任务从 processing 搬回 pending 重试；重试 3 次仍失败进 `lab:delay:dead` 死信。两个 lab-service 实例竞争同一个队列，靠 Lua/BRPOPLPUSH 的原子性不会重复消费（至少一次 + 幂等）。

### 7. Outbox 本地消息表 + 幂等消费（经 RocketMQ 投递）

流程（对应讨论过的「先写 outbox 再发」严格版）：

1. 同一个本地事务里：`INSERT lab_order(CREATED)` + `INSERT lab_outbox(PENDING, event_id, payload)`；
2. 事务提交后立即尝试通过 RocketMQ 发送（`StreamBridge.send("labOutboxOut-0", payload)`，主题 `lab-outbox-topic`），成功则更新 outbox 为 SENT、`sent_at=NOW()`；失败/模拟失败只累计 attempts，由 `@Scheduled` 每 1.5 秒扫 PENDING 兜底重发；
3. 消费端（`OutboxMqConfig.labOutboxIn`，组 `lab-outbox-consumer-group`，与双实例竞争消费）处理：本地事务中插 `lab_consume_log`（唯一键 `(event_id, topic)`）+ `lab_order_event`（唯一键 `event_id`）+ 把订单改为 PAID；事务提交后正常返回即 ACK，处理失败抛异常交给 RocketMQ 重投；
4. 重复投递（前端「重复投递」按钮或双实例 poller 各发一次）会被唯一键拦住：`duplicateSkipped` +1，事件与订单状态不重复处理。
5. 接口本身也幂等：同一 `bizId` 再创建直接返回已有订单，不新增 outbox。

### 8. RocketMQ（Spring Cloud Stream）

- 依赖 `spring-cloud-starter-stream-rocketmq`；`StreamBridge.send("labMqOut-0", json)` 往 `lab-mq-topic` 发送；函数式消费者 `Consumer<String> labMqIn()` 监听同 topic、组 `lab-mq-consumer-group`（配置见 `application.yml`）。同一模块里 Outbox 也复用这套 binder：`labOutboxOut-0` / `labOutboxIn-in-0` 走 `lab-outbox-topic`。
- 发送成功（默认同步等 broker 确认）后返回耗时；消费端写日志到 Redis 列表。发送 `failOnce=true` 的消息：消费方法首次抛异常 → RocketMQ 按延迟级别约 10 秒后重投 → 第二次处理成功（Redis 标记 `lab:mq:fail:{id}` 已存在）。前端每 2 秒轮询，能看到 FAILED_ONCE 后变为 RECEIVED。

### 9. MySQL 索引实验（100 万行）

表 `lab_orders`：`id`、`user_id`、`status`、`created_at`、`amount`、`remark VARCHAR(255)`；索引 `idx_user_status_time(user_id,status,created_at)` 与 `idx_remark_prefix(remark(12))`。服务启动后后台幂等灌 100 万行（多实例用 MySQL `GET_LOCK` 防重复灌数；首次十几秒，`IndexSeedService.awaitReady()` 等待数据就绪后再执行 EXPLAIN）。

12 个用例（`GET /api/db/index/cases`、`POST /api/db/index/explain`）：

1. 最左前缀（三列全用上）→ `key=idx_user_status_time, key_len=14`
2. 跳过最左列（只有 status+created_at）→ `type=ALL` 全表扫描
3. 最左前缀跨过中间列（user_id + created_at）→ `key_len=8` 只定位 user_id，created_at 走索引条件下推；ORDER BY created_at 退化为 `Using filesort`
4. 覆盖索引（只查索引里的列）→ Extra 有 `Using index`，不回表
5. `SELECT *` → type/key/key_len 与覆盖索引相同，但 Extra 只有 `Backward index scan`（没有 `Using index`）→ 需要回表，EXPLAIN ANALYZE 耗时明显更高
6. 前缀索引等值查询 → `key=idx_remark_prefix, key_len=50`（VARCHAR(255) utf8mb4 前缀 12 字符：12×4+2=50），`Using where` 过滤完整 remark
7. 前缀索引 `LIKE 'goods-0123%'` → range 扫描，`Using where; Using index`
8. `LIKE '%batch-045%'` → 前导通配符无法用索引，`type=ALL`
9. `ORDER BY status, created_at`（与索引同序）→ `Using index`，不 filesort
10. `ORDER BY amount` → `Using filesort`
11. 深分页 `LIMIT 900000, 10` → `type=index, key=PRIMARY, rows≈900010`，扫描丢弃 90 万行，耗时百毫秒级
12. keyset 分页 `WHERE id > 900000 ORDER BY id LIMIT 10` → 主键 range 只扫 10 行，EXPLAIN ANALYZE actual rows=10，亚毫秒

每个用例前端展示：**预期结果**与原理提示、实际 SQL + 绑定参数、EXPLAIN 各列（type/key/key_len/Extra 高亮）、EXPLAIN ANALYZE 文本（MySQL 8 实际执行后的实际耗时/实际行数，可与 rows 估算对比）、实际耗时、返回行数、样本行。

## 数据表与 Redis Key 速查

MySQL（`lab-service/src/main/resources/schema.sql`，启动时 `CREATE TABLE IF NOT EXISTS`）：

| 表 | 用途 |
|---|---|
| lab_item | 20 个缓存实验商品（id 1..20） |
| lab_counter | 分布式锁实验计数器 lock-demo |
| lab_order / lab_outbox / lab_consume_log / lab_order_event | Outbox + 幂等消费 |
| lab_orders | 100 万行索引实验表 |

Redis 主要 key：

| key | 类型 | 用途 |
|---|---|---|
| lab:item:{id} | String(JSON) | L2 商品缓存 / 空值标记 `{"nullFlag":true}` |
| lab:cache:invalidate | Pub/Sub 频道 | 通知所有实例清 L1 |
| lab:hot:* | String / lock | 热点 key 实验（naive/mutex/logical） |
| lab:lock:counter | String | 分布式锁 |
| lab:delay:* | ZSet/List/Hash | 延迟队列（pending/ready/processing/inflight/payload/status/dead） |
| lab:outbox:dup-count | String | Outbox 重复投递被幂等拦住的计数 |
| lab:mq:* | List/String | RocketMQ 发送/消费日志、fail 标记、received-count |

## 统一响应体约定

- 所有 JSON 接口（lab-service / lab-provider）统一返回 `{ "code": 0, "msg": "ok", "data": ... }`；前端 `api.ts` 自动解包 `data`，`code !== 0` 时抛出带 `msg` 与业务码的错误。
- **HTTP 状态码保留语义**：成功 200、参数错误 400、路径不存在 404、方法不支持 405、Content-Type 不支持 415、Sentinel 限流/熔断 429、服务端异常 500。这样 Sentinel 与并发实验还能按 HTTP 状态码观察，业务码统一在 body 里。
- 业务码：`0` 成功；`40000` 参数/请求体错误；`40400` 路径不存在；`40500` 方法不支持；`40600` 无法生成 Accept 要求的响应类型；`41500` 不支持的 Content-Type；`42900` 被 Sentinel 限流/熔断；`50000` 服务端异常。错误时 `data` 为 `null`（Sentinel 429 例外：`data` 保留 `blocked`/`exception`/`instancePort` 等字段供前端展示）。
- 示例：
  ```json
  {"code":0,"msg":"ok","data":{"status":"UP","instancePort":18001}}
  {"code":40400,"msg":"接口不存在: No static resource api/no-such-path.","data":null}
  ```
- 统一包装由 `ResponseEnvelopeAdvice`（仅 `cn.wfm.lab.service` 包）完成；`GlobalExceptionHandler` 与 Sentinel 429 直接返回 `ApiResponse`，不会被二次包装。lab-provider 的成功响应通过 Feign 直接反序列化为 `ApiResponse<ProviderInfo>` / `ApiResponse<ProviderWork>`，降级时 `ProviderClientFallbackFactory` 返回 `code=50300` 的错误响应。

## 请求/响应模型（DTO / VO）

项目不再直接用 `Map<String, Object>` 当接口入参/出参，按职责统一成 record 类型，集中在各域的 `XxxDtos`：

| 类型 | 命名 | 用途 | 例子 |
|---|---|---|---|
| 请求 DTO | `XxxRequest` | Controller `@RequestBody` 入参，带默认值与字段校验 | `ConfigPublishRequest`、`OutboxOrderRequest`、`LockDemoRequest`、`IndexExplainRequest` |
| 跨服务 DTO | `ProviderInfo` / `ProviderWork` / `OutboxEvent` / `MqMessage` | lab-provider 与 lab-service 的 Feign 契约、MQ 消息体 | `lab-provider/.../ProviderInfo.java`、`lab-service/.../discovery/DiscoveryDtos.java` |
| 响应 VO | `XxxResponse` / `XxxView` | 返回给前端页面展示的 `data` 结构 | `HealthResponse`、`CacheItemResponse`、`DelayStateResponse`、`OutboxStateResponse`、`IndexExplainResponse` |
| 通用出参 | `ApiResponse<T>`、`OperationResult` | 统一外壳与重置类操作 | `config/ApiResponse.java`、`common/OperationResult.java` |

- `ProviderClient` 返回 `ApiResponse<ProviderInfo>` / `ApiResponse<ProviderWork>`，降级时 `ProviderClientFallbackFactory` 返回 `code=50300` 的错误响应，由调用方按 `code` 判断降级，不再用 `Map` 靠字段猜测。
- JSON 字段名与之前保持一致：需要 snake_case 的记录用 `@JsonProperty` 显式标注（如 `OrderView.biz_id`、`IndexExplainRow.select_type`）；默认 JSON 序列化会省略 `null` 字段的地方用 `@JsonInclude(NON_NULL)` 保持原形状。
- 仍然保留 `Map` 的只有两类：真正的动态字典（如 `HotKeyResponse.sourceCounts`、`HealthResponse.components`）和 Redis 内部状态存储（延迟队列的 status Hash 内部读写，出口已转成 `DelayJobView`）。
- 实体表查询不再返回 `JdbcTemplate.queryForList` 的裸 Map，统一用 RowMapper 映射到出参 record（`OrderView`、`OutboxView` 等）；动态列选择（索引实验样本行）也在 RowMapper 里按结果集列名映射到 `IndexSampleRow`。
- **对象构造统一走 Builder**：所有对外 DTO / VO 与缓存值 record（provider DTO、各域 `XxxDtos`、`Item`、`CachedItem`、`LogicalValue`、`ApiResponse`、`OperationResult`）都加 `@Builder`（Lombok 1.18.38 支持 record 的 `@Builder`，不需要转普通类），业务代码里一律用 `Xxx.builder().field(value)...build()` 构造，避免 `new Xxx(a, b, null, c)` 这种位置参数；请求 DTO 由 Jackson 直接反序列化到 record 规范构造器（compact constructor 负责默认值）。`ApiResponse.ok/error`、`OperationResult.ok`、`CachedItem.of/empty` 保留有名字的静态工厂（内部同样用 builder 构造）；仅 Service 内部 private record（如 `OutboxService.CreateTxResult`）保留简单构造。

## 代码规范（后端 Spotless + Checkstyle；前端 ESLint + Prettier + tsc --noEmit）

Java 后端的格式化与规范检查直接集成在根 `pom.xml`，`mvn validate`（以及后续 `package`/`verify`）都会自动执行，不通过即构建失败：

- **格式化：Spotless + Google Java Format 1.24.0（AOSP 风格）**（4 空格缩进、100 列；沿用项目的 4 空格习惯）
  - 自动执行：后端 `mvn spotless:apply`；`./scripts/format.sh` 会同时格式化后端与前端
  - 检查模式：`mvn spotless:check`（已绑定 `validate` 阶段）
  - 同时处理：删除未使用 import、去行尾空白、保证文件末尾换行
  - 说明：Google Java Format 会按 100 列折行；无法拆分的长字符串字面量/注释会允许超宽，Checkstyle 不再重复限制 `LineLength` 避免误报
- **规范检查：Checkstyle 10.21.0 + maven-checkstyle-plugin 3.6.0**
  - 配置文件：`config/checkstyle/checkstyle.xml`（`./scripts/lint.sh` 或 `mvn checkstyle:check`）
  - 当前规则：无 Tab、禁止通配符/重复/未使用 import、必须写花括号、无空语句、`1L` 而不是小写 `l`、修饰符顺序、包名/类名/方法名/字段名/参数名/局部变量名命名规范（`log` 例外）
- **前端规范（`web/`）**（参照 kb 项目配置，去掉 `@/` 路径别名分组）
  - ESLint 9 flat config：`web/eslint.config.js`（`@eslint/js` + `typescript-eslint` recommended + `eslint-plugin-react` + `react-hooks` + `import/order` + `eslint-config-prettier`）；关闭 `react/prop-types` 与 `react/no-unescaped-entities`，未使用变量允许 `_` 前缀，`object-shorthand` 与 `array-type` 为 warn
  - Prettier：`web/.prettierrc`（`printWidth: 120`、2 空格、`trailingComma: all`、`endOfLine: lf`，引号/分号沿用 Prettier 默认：双引号、带分号），忽略 `dist/`、`node_modules/`、`pnpm-lock.yaml`
  - TypeScript 类型检查：`tsc --noEmit`（`pnpm --dir web typecheck`），`build` 前也会执行
  - 脚本：`pnpm --dir web lint` / `lint:fix` / `format` / `format:fix` / `typecheck` / `verify`（= lint + format + typecheck）
  - 已修复接入时发现的 React 19 hooks 规则问题：`usePolling` 的 ref 写入移入 effect、`DelayPanel` 不在 render 中调用 `Date.now()`、导航 hash 更新抽成模块函数、清理无效 eslint-disable 注释
- **IDE 配置**：IntelliJ IDEA 安装 Lombok 插件并开启 annotation processing；提交前执行 `./scripts/lint.sh` 或 `./scripts/format.sh` 即可（两端一起检查/格式化）。

## 常用接口

- 配置：`GET /api/config/current`、`POST /api/config/publish`
- 发现：`GET /api/discovery/instances`、`GET /api/discovery/feign?times=6`
- Sentinel：`GET /api/sentinel/rules`、`POST/DELETE /api/sentinel/rules/flow`、`POST/DELETE /api/sentinel/rules/degrade`、`GET /api/sentinel/hello`、`GET /api/sentinel/slow?slowMs=300`
- 缓存：`GET /api/cache/items`、`GET /api/cache/item/{id}?useCache=`、`PUT /api/cache/item/{id}`、`DELETE /api/cache/item/{id}`、`GET/POST /api/cache/stats`、`POST /api/cache/hot`
- 锁：`POST /api/lock/demo`
- 延迟队列：`POST /api/delay/jobs`、`GET /api/delay/state`、`POST /api/delay/reset`
- Outbox：`POST /api/outbox/orders`、`GET /api/outbox/state`、`POST /api/outbox/{id}/redeliver`、`POST /api/outbox/reset`
- RocketMQ：`POST /api/mq/send`、`GET /api/mq/state`、`POST /api/mq/reset`
- 索引：`GET /api/db/index/cases`、`POST /api/db/index/explain`
- 健康：`GET /api/health`（带 MySQL/Redis 检查与实例端口）

## 排错与说明

- **启动顺序**：先 `infra-up.sh` 等 Nacos 就绪，再启后端。网关若在 Nacos 不可用时启动，可能出现 Nacos gRPC 类加载异常（实测症状为网关请求超时），重新执行 `./scripts/start-backend.sh` 即可。脚本内部用 Python `start_new_session` 让 Java 进程脱离终端会话，避免命令行退出时进程被带走。
- **Nacos 3 容器**：即使 `NACOS_AUTH_ENABLE=false`，启动脚本也会检查 `NACOS_AUTH_TOKEN`（Base64），compose 里已提供一个本地学习用 token；控制台在 18080（容器 8080）。
- **Nacos 客户端日志**：首次启动可能看到 `save snapshot error` 之类的警告，不影响配置与注册功能（本地快照目录权限/环境问题）。
- **端口冲突**：如果本机 8080/8081/3306/6379 被占用，本项目全部改到 18000/18001/18004/18002/18003/13306/16379/8848/18080 等端口，无需占用常用端口；`docker compose down` 可清理容器。
- **Sentinel 规则残留**：规则保存在 Nacos 的 `lab-sentinel-flow.json` / `lab-sentinel-degrade.json`；前端「清除」按钮会发布空规则。若怀疑不同步，可在 Nacos 控制台修改/删除这两个配置，或在页面重新下发。
- **重置某类实验数据**：页面上的重置/清空按钮；全部重置可 `docker exec lab-redis redis-cli FLUSHDB`，再调用 `POST /api/outbox/reset`、`POST /api/mq/reset`、`POST /api/delay/reset`（清空各自实验数据）；MySQL 可 `docker exec lab-mysql mysql -ulab -plab123 -e "DELETE FROM lab_order_event; DELETE FROM lab_consume_log; DELETE FROM lab_outbox; DELETE FROM lab_order;" lab`。
- **已在运行的服务**：`./scripts/stop-backend.sh` 按 `.data/pids/*.pid` 停止；日志在 `.data/logs/*.log`。
- **没有包含的 SCA 组件**：Docker/Dubbo、Seata 分布式事务未纳入（避免额外中间件拖慢本地学习）；Nacos 注册/配置、Sentinel、RocketMQ binder 是 Spring Cloud Alibaba 2025.0.0.0 的核心部分，这里都已实际跑通。后续如需扩展 Seata，可在 `lab-service` 外再加订单/库存两个模块 + `apache/seata-server:2.5.0` 容器。
- **前端规范**：单组件单文件、图标集中在 `components/icons`、CSS Modules + classnames、全局 toast 使用 `createEmitter + useSyncExternalStore`（见 `web/src/stores/toast.ts`），不引入 zustand / TanStack Query。

## 推荐学习顺序

1. 总览 → 配置中心 Nacos（@RefreshScope）→ 服务发现与 Feign（Nacos 注册 + 轮询 + 降级）
2. Sentinel 限流/熔断 → 对照规则在 Nacos 中的两份 JSON 理解「规则中心」
3. 多级缓存 → 空值缓存（穿透）→ 热点 key 三种策略（击穿）→ TTL 抖动（雪崩）→ 更新 + Pub/Sub 失效广播
4. 分布式锁 → 对比无锁丢更新 → Lua 解锁脚本（可再看 `RedisLockHelper.renew` 思考 watchdog）
5. 延迟队列 → ZSet 定时 + Lua 原子搬运 + BRPOPLPUSH + 可见性超时重试 + 死信
6. Outbox 本地消息表 → RocketMQ binder（对照理解发送确认/重试、兜底重发与消费幂等）
7. MySQL 索引实验（页面内置 12 个用例）：最左前缀、覆盖索引、前缀索引长度的 key_len 计算、filesort、深分页与 keyset 分页
