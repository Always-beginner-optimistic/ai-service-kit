# ai-service-kit

[![CI](https://github.com/Always-beginner-optimistic/ai-service-kit/actions/workflows/ci.yml/badge.svg)](https://github.com/Always-beginner-optimistic/ai-service-kit/actions/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-21-blue)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.6-6DB33F)](https://spring.io/projects/spring-boot)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

把 AI 客服后端里四个容易做错、又经常被面试追问的点单独拆出来，每个点都能独立看懂、独立运行、独立测试。

不是框架，不追求通用。它就是我希望入职时有人递给我的那份代码。

```
stream/     SSE 分块、有界线程池、断连取消
ratelimit/  固定窗口 Lua 原子计数、登录双维度、故障降级策略
tag/        校验 → 精确 → 相似度三段匹配，三种审核动作
sql/        JSON 谓词 vs 生成列，带实测数字
```

---

## 这个仓库是什么 / 不是什么

**是**：四个真实问题的最小可运行复现。每个模块都回答了「为什么这么写」「换一种写法会怎样」「什么情况下这个方案会失效」。

**不是**：一个能直接部署的产品。没有数据库、没有真实模型、没有鉴权。这些东西加进来只会增加启动成本，不会让四个问题更清楚。唯一的编排文件是 `docker-compose.yml`，只起一个 Redis，用来跑真实的 Lua 脚本。

**为什么拆出来**：原始项目是外包交付的，代码不能公开。这四个点是其中我参与最深、也最值得拿出来讨论的部分，所以重写成了不依赖原项目的独立实现——业务逻辑换成母婴护理场景的示例数据，技术决策保持原样。

---

## 四个问题

| # | 问题 | 朴素写法会怎样 | 本仓库的解法 |
|---|---|---|---|
| 1 | 模型逐 token 返回，怎么推给前端 | 每个 token 一个 SSE 事件，300 token = 300 次往返 | 按字符数或时间合并成块，代码围栏不切断 |
| 2 | 登录接口如何限流 | `INCR` + `EXPIRE` 两次调用，进程崩在中间就永久锁死 | Lua 脚本一次往返完成，并自愈丢失 TTL 的 key |
| 3 | 模型给出的标签和标签库对不上 | 一个阈值，要么污染词典要么审核员被淹没 | 双阈值三段式，三种审核动作语义不同 |
| 4 | JSON 字段上的查询越来越慢 | 加索引，然后发现索引根本用不上 | 生成列 + 正确的前导列 |

---

## 快速开始

需要 JDK 21。测试不需要 Redis、不需要联网、不需要数据库。

```bash
mvn test                        # 27 个测试（23 个单元 + 4 个 Web 集成）
mvn spring-boot:run             # http://localhost:8080
```

限流模块默认连 Redis。本机没有 Redis 时用内存实现：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments=--demo.rate-limit.store=memory
# 或者
docker compose up -d redis
```

### 三个接口各试一次

**流式对话**（`-N` 关掉 curl 的缓冲，否则看不到逐块输出）：

```bash
curl -N 'http://localhost:8080/api/chat/stream?prompt=黄疸怎么办'
```

会依次收到 `start` → 若干个 `delta` → `done`：

```
event:start
data:{"session":"demo"}

event:delta
data:{"text":"感谢您的咨询。新生儿黄疸分为生理性"}

...

event:done
data:{"chars":199}
```

**标签匹配**（一个别名命中、一个近似待审、一个伪造证据）：

```bash
curl -s -X POST localhost:8080/api/tags/match \
  -H 'Content-Type: application/json' -d '{
    "evidenceIds": ["E_001","E_002","M_001"],
    "suggestions": [
      {"name":"肚子胀",            "confidence":0.92,"evidenceIds":["M_001"]},
      {"name":"新生儿黄疸日常护理", "confidence":0.71,"evidenceIds":["E_002"]},
      {"name":"脐带护理",          "confidence":0.99,"evidenceIds":["E_999"]}
    ]}'
```

实际返回（`score` 是真实计算值，不是写死的）：

```json
{
  "matched": 1, "pending": 1, "rejected": 1, "new": 0,
  "results": [
    {"resolvedTo":"肠胀气",  "score":1.0,  "status":"MATCHED"},
    {"resolvedTo":"新生儿黄疸","score":0.707,"status":"PENDING"},
    {"resolvedTo":"脐带护理",  "score":0.0,  "status":"REJECTED",
     "reason":"引用了未提供给模型的证据 id"}
  ]
}
```

**登录限流**（同一账号 60 秒内第 11 次）：

```bash
for i in $(seq 1 11); do
  curl -s -o /dev/null -w "%{http_code} " \
    -X POST localhost:8080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"username":"13800000000","password":"x"}'
done
# 200 200 200 200 200 200 200 200 200 200 429
```

返回 429 时带 `Retry-After`、`X-RateLimit-Limit`、`X-RateLimit-Remaining` 三个头。

---

## 目录结构

```
src/main/java/io/github/alwaysbeginner/aiservicekit/
├── stream/
│   ├── StreamChunker.java        分块规则（无 Spring、无 IO，纯逻辑）
│   ├── StreamProperties.java     阈值配置
│   ├── StreamingChatService.java 线程池、SSE 生命周期、断连取消
│   ├── ChatController.java       GET /api/chat/stream
│   ├── TokenSource.java          模型抽象（回调式，不是返回 List）
│   └── CannedTokenSource.java    假模型，替换它即可接真实 provider
├── ratelimit/
│   ├── RateLimiter.java          接口
│   ├── RedisRateLimiter.java     执行 Lua，负责降级
│   ├── RateLimitConfig.java      条件装配 Redis / 内存两个实现
│   ├── LoginGuard.java           账号优先、IP 兜底
│   ├── LoginController.java      POST /api/auth/login
│   └── ...
└── tag/
    ├── TagMatcher.java           三段式
    ├── CosineSimilarity.java     字符 bigram 余弦
    ├── TagDictionary.java        硬编码词典（真实部署来自表）
    ├── ReviewWorkflow.java       三种审核动作的纯状态转移
    └── ...

src/test/java/...                 27 个用例，全部不依赖外部服务
sql/index_tuning.sql              建 99k 行表并逐步实测
```

---

## 一、流式响应

### 问题

模型回复要 5–20 秒才生成完。朴素接法有三处会出问题：

1. **每个 token 发一个 SSE 事件**。300 token 就是 300 次几字节的往返，浏览器还要重绘 300 次。
2. **生成循环跑在 Servlet 线程上**。Tomcat 默认 200 个线程，20 个人同时聊天就悄悄拿走了 10% 的容量，其他接口跟着变慢。
3. **用户关掉页面**。没人通知生成循环，它继续调模型、继续计费，往一个已经断掉的 socket 里写。

### 分块器

`StreamChunker` 决定「缓冲区里攒到多少才发一次」。两个触发条件，谁先到算谁：

- **字符数**：攒够 `flushChars`（128）个字符；
- **时间**：距上次发送超过 `flushIntervalMs`（80ms）。

时间触发是必须的。只有字符触发的话，一个慢模型按 15ms/token 生成 200 字的回复，前 3 秒界面一动不动，然后一次性糊上去——用户会以为卡死了。

另外两件事**绝不跨块切断**：

| 情况 | 处理 | 原因 |
|---|---|---|
| 未闭合的 ` ``` ` 代码围栏 | 从围栏开始的内容全部扣住，等闭合再发 | 增量渲染时用户会看到半个代码块 |
| 末尾 `holdbackChars`（12）个字符 | 扣住不发 | 便宜的保险，防止切断 Markdown 链接或行内代码 |

持有窗口有个边界：如果待发内容比窗口还短，说明没有尾巴需要保护，就整段发出去。否则一句 5 个字的回复会一直卡到流结束。这条规则只在触发条件已满足时生效——两个触发都没到，一个字符也不发。

`StreamChunker` 没有 Spring 依赖，没有 IO，所以这些规则是 6 个单元测试，而不是一套集成测试环境。

### 线程池

`StreamingChatService` 自己开一个池：核心 4、最大 16、队列 500、`CallerRunsPolicy`。

最后这一项是关键。队列满时，`CallerRunsPolicy` 让调用方线程自己跑这个任务，而不是丢弃或者抛异常——过载就变成了背压，请求一件都不会丢。换成 `AbortPolicy`，高峰期用户看到的是 500；换成无界队列，内存会被慢慢吃掉。

### 断连取消

生成循环每收到一个 token 就检查一次 `closed` 标志。客户端断开时 `onError` 回调把它置位，下一轮循环抛 `GenerationCancelled`，沿调用栈回退出 `TokenSource`，模型调用随之停止。

`GenerationCancelled` 用 `super(null, null, false, false)` 构造——不打印堆栈。这属于正常业务流，不是异常，日志里出现堆栈只会误导排查。

### 实测

本地跑一次完整对话：

```
事件序列：start > delta × 21 > done
首个 delta 到达：156ms
全文结束：2411ms
```

200 字的回复变成 21 个事件，而不是 100 次（假模型按 2 字符一个 token，实际约 100 token）。首字 156ms 到达，用户几乎立刻就看到了内容。

### 什么情况下这个方案会失效

单机几千个并发流之后，无论怎么分块，一个标签页一条 SSE 连接都撑不住。那时需要的是事件网关或者 WebSocket 多路复用加独立的推送层。在这个量级以下，上面这套就是全部的解。

---

## 二、限流

### 问题

`INCR` 和 `EXPIRE` 分两次调用是有竞态的：进程如果死在中间，这个 key 就永远不会过期，那个账号被**永久**锁死。

`lua/fixed_window.lua` 把两步合成一次往返，并且自愈丢失 TTL 的 key：

```lua
local hits = redis.call('INCR', key)
if hits == 1 then
    redis.call('PEXPIRE', key, window)
elseif redis.call('PTTL', key) < 0 then
    redis.call('PEXPIRE', key, window)   -- 自愈：丢了过期时间就补上
end
return {hits, redis.call('PTTL', key)}
```

### 双维度，有顺序

**先查账号，再查 IP。**

撞库攻击换 IP 是免费的，只做 IP 限流等于没做；而按账号限流直接消耗攻击者真正想要的那个账号的额度。IP 维度作为兜底，防的是单台机器拿大量账号撞。

`LoginGuard` 里的顺序是硬编码的，不是可配置项——顺序反了，被 IP 限流拦下的请求就不会去消耗账号额度，攻击者换个 IP 就绕过了。

两个检查都在**密码校验之前**，也就是**查库之前**。限流器已经拦住了还去查数据库，那限流就失去了意义。

### 降级：放行还是拒绝

这是本模块唯一值得争论的决策，所以它被做成了配置项（`demo.rate-limit.fail-open`），而不是写死在代码里。

登录接口选**放行**。低并发的产品，因为 Redis 抖一下就所有人都登不进去，比放进一些流量更糟——登录可用性是不能拿来交换的东西。Redis 在这里是「服务保障」而不是「性能手段」，它挂了正常登录本来也不会有太大影响。

但如果这个限流保护的是下游昂贵资源（比如计费接口），就应该配成 `false` 走拒绝。默认值 `false` 是刻意的：安全相关的开关，默认应该保守。

### 已知边界

固定窗口允许攻击者在窗口交界处发出 2 倍额度。换成滑动窗口日志要按次存储，对这个量级的接口来说，突发是有界的，多出来的 Redis 写入不值当。

这条写在 README 里而不是藏着——被问到的时候，能说清楚「我知道它在哪、为什么没修」比假装没有强。

---

## 三、标签匹配

### 问题

模型返回一组候选标签和证据 ID。三种错法，一种比一种隐蔽：

1. **它引用了没给过它的证据 ID**。这和提示注入是同一类失败——模型在断言输入之外的事实，必须在任何相似度计算之前拒掉。
2. **标签是词典词的写法变体**（`肚子胀` vs `肠胀气`）。别名表能确定性解决，不该让模糊匹配去猜。
3. **标签确实接近但不相同**。一个阈值不够用：太低词典被垃圾词淹没，太高审核员要处理一堆明显对不上的。

### 三段式，从便宜到贵

```
校验 → 精确匹配 → 相似度
```

`TagMatcher` 按这个顺序走，前一段没过就不进下一段：

- **校验**：空名、置信度越界、证据 ID 不在允许列表里、证据为空 → 直接 `REJECTED`
- **精确**：先比词典规范名，再比别名。命中就是命中，没有「可能」
- **相似度**：余弦打分，双阈值分档

### 双阈值

| 分数 | 结果 | 含义 |
|---|---|---|
| ≥ 0.79 | `MATCHED` | 静默接受，写入词典标签 |
| 0.50 ~ 0.79 | `PENDING` | 挂起待审，标签先挂上，等人工决定 |
| < 0.50 | `NEW` | 新词，保留原始写法，等人决定是收录还是丢弃 |

实测的两个点说明了为什么需要两条线：

- `新生儿黄疸护理` → `新生儿黄疸`，**0.82** —— 只是加了个后缀，自动通过合理
- `新生儿黄疸日常护理` → `新生儿黄疸`，**0.71** —— 语义扩展更多，交给人工

如果只有一条 0.79 的线，第二个会被静默接受；如果只有一条 0.50 的线，第一个会去排队，审核队列很快就被这类变体撑爆。

### 为什么用字符 bigram 而不是向量

因为每个分数都能和它比较的两个字符串并排展示出来，而 1536 维向量不行。审核员看到「0.71」时应该能立刻看到是哪两个词算出来的。

同时它零依赖，demo 可以离线跑，不需要下载模型、不需要向量库。

它**明确不是语义匹配器**：`肚胀` 和 `腹部不适` 没有一个共同字符，只能通过别名表匹配。这个限制写在类注释里，不藏着。

### 三种审核动作是不对称的

这个不对称就是设计本身：

| 动作 | 词典 | 用户已有标签 | 审计 |
|---|---|---|---|
| **通过** | 加入词典，`use_count` +1 | 不变 | 写一条纠正记录 |
| **驳回** | 不动 | **不动** | **不写** |
| **合并** | 源词逻辑删除 | 重写为规范名 | 写一条记录双方 |

驳回为什么不动用户标签：模型判断错了，不代表用户被贴错了。把用户的标签一起删掉，是让模型的错误去惩罚用户。

`ReviewWorkflow` 写成了纯状态转移，所以这些规则不需要数据库就能测。

---

## 四、那个「表还小的时候没问题」的查询

`sql/index_tuning.sql` 建一张 9.9 万行的表，一步步 `EXPLAIN ANALYZE`。直接跑：

```bash
mysql -u root -p < sql/index_tuning.sql
```

| 写法 | 耗时 | 扫描行数 |
|---|---|---|
| `payload->>'$.eventType'` 谓词，全表扫 | 484 ms | 98,724 |
| 同样的谓词，加一个四列联合索引 | 512 ms | 98,724 |
| 虚拟生成列 + `(type, time, content)` 索引 | 90 ms | 6,668 |

**第二行是陷阱，也是最有价值的一行。**

索引建在真实列上，但查询还在用 `payload->>'$.eventType'` 过滤，所以索引根本不可能被用上——MySQL 必须先逐行解析出这个值才能比较。512ms 证明的是「加了索引但谓词没改」，**不是**「这个索引选得不好」。

那个场景下最便宜的修法是把查询改到已经存在的真列上（本文件没有实测这一步，因为表里本来就有 `event_type` 和 `content_id`）；生成列解决的是「字段确实只存在于 JSON 里、没有真列可指」的情况。两件事不一样，混着讲就是错的。

**索引生效时，前导列决定一切。** `created_at`（范围条件）放第一位，等于「扫描所有比这个时间新的行」；`event_type`（等值、区分度低）在前、`created_at` 在后，优化器才走得动 range。

生成列在 MySQL 8 里是 `VIRTUAL` 的：值在读取时从 JSON 文档算出来，不占存储、不需要回填、已有的插入语句完全不用知道这列存在。

---

## 测试

27 个用例，全部不依赖外部服务：

| 测试类 | 数量 | 覆盖什么 |
|---|---|---|
| `StreamChunkerTest` | 6 | 尺寸触发、时间触发、代码围栏不切断、持有窗口、结束冲刷 |
| `TagMatcherTest` | 8 | 规范名、别名、伪造证据、空证据、置信度越界、待审带、新词 |
| `ReviewWorkflowTest` | 3 | 三种审核动作各自改了什么、没改什么 |
| `RateLimitTest` | 6 | 规则解析、计数、窗口重置、Retry-After 取整、账号优先于 IP |
| `WebLayerTest` | 4 | 起完整上下文打三个接口：第 11 次登录 429、标签分桶、SSE 异步分发 |

前四个是纯单元测试，毫秒级。`WebLayerTest` 用 `@SpringBootTest` + `MockMvc`，限流切到内存实现、`max-tokens` 压到 4，所以也不需要 Redis，整个测试类 4 秒。

跑起来：

```bash
mvn test
```

CI 用 GitHub Actions 在每次 push 时跑同一套（见 `.github/workflows/ci.yml`）。

> 本机 `mvn test` 如果报 `Could not self-attach to current VM`，是 Mockito 的 inline mock maker 需要在运行期自附加 agent，而某些环境（沙箱、某些 JDK 组合）不允许。仓库里放了 `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`，内容是 `mock-maker-subclass`，让 Mockito 走子类代理。这个 demo 里没有 mock `final` 类，所以完全等价。

---

## 设计取舍一览

| 决策 | 选择 | 被否掉的方案 | 为什么 |
|---|---|---|---|
| 限流降级 | 登录放行（可配置） | 一律拒绝 | 低并发产品里，登录不可用比放进一些流量更糟 |
| 限流检查位置 | 查库之前 | 校验密码之后 | 拦住了还查库，限流就没意义 |
| 分块触发 | 字符数 **或** 时间 | 只看字符数 | 慢模型会让界面先静止几秒再一次性糊满 |
| 模型抽象 | 回调式 `Consumer` | 返回 `List<String>` | 返回列表会强制先缓冲完整回复——正是本 demo 要避免的 bug |
| 相似度算法 | 字符 bigram | 向量嵌入 | 分数可解释、零依赖；明确承认不支持无字符重叠的同义词 |
| 相似度阈值 | 双阈值 | 单阈值 | 单阈值要么污染词典，要么淹没审核队列 |
| 驳回动作 | 不碰用户标签 | 一并删除 | 模型错了，用户没被贴错 |
| 线程池拒绝策略 | `CallerRunsPolicy` | `AbortPolicy` / 无界队列 | 过载变成背压，既不丢请求也不吃内存 |
| SQL 修复 | 生成列 + 前导列顺序 | 直接加联合索引 | 谓词不是列引用时，索引用不上 |

---

## 故意没做的

没有数据库、没有模型 provider、没有鉴权、没有部署编排。每一样都会增加启动成本，但不会让上面四个问题更清楚。

接缝是留好的：`TokenSource` 加一个实现就是 provider 适配层，`TagDictionary` 改一个方法就读表，`RateLimiter` 已经有两个实现，所以策略可以在不制造故障的前提下被测。

---

## License

MIT
