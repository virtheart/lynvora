# Lynvora 后端

云轻软求职平台的 Java 服务端：账号与鉴权、岗位、订单支付、AI 求职助手。
前端在仓库隔壁的 `lynvora-ui/`，部署编排在**工作区根目录**的 `docker-compose.yml`。

## 技术栈

| 层 | 选型 |
|---|---|
| 框架 | Spring Boot 4.1.1 / Java 21 |
| 数据库 | MySQL 8.4 + MyBatis-Plus |
| 缓存/会话 | Redis 8（Sa-Token 会话、并发闸、验证码） |
| 鉴权 | Sa-Token（RBAC，角色在 `vh_role`/`vh_user_role`） |
| 迁移 | Flyway 12（`db/migration` 版本脚本） |
| AI | AgentScope 2.0.4（ReActAgent + 工具 + 权限 HITL） |
| 可观测 | Spring Boot Actuator + Micrometer（Prometheus 格式） |

## 快速开始

```bash
# 1. 工作区根目录准备 .env（唯一一份，两个模块共用），样例见根 .env 注释
cd .. && cat .env

# 2. 起依赖（mysql + redis；后端用 IDE 或 mvn 跑）
docker compose up -d mysql redis

# 3. 起后端（首次启动 Flyway 自动建表 + seed）
cd lynvora
mvn spring-boot:run
```

服务端口 `9999`。全栈一次性拉起（含前端）用 `docker compose up -d`。

## 配置

**所有连接凭据走环境变量，`application.yaml` 不留兜底值。** 缺变量时启动直接失败
（`Could not resolve placeholder`）——这是故意的：以前写死过公网库地址 + 弱口令，
环境变量一漏就静默连错库，出了问题很难查。宁可起不来，也不要连错库。

| 变量 | 用途 | 必填 |
|---|---|---|
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DB` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据源 | 是（PORT/DB 有默认） |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | 缓存与会话 | 是（PORT 有默认，密码可空但须显式给） |
| `CORS_ALLOWED_ORIGINS` | 跨域白名单 | 否（默认含本地与线上域名） |
| `WECHAT_APPID` / `WECHAT_SECRET` / `WECHAT_REDIRECT_URI` | 微信扫码登录 | 否（不配则前端不显示该方式） |
| `STORAGE_ENDPOINT` / `STORAGE_ACCESS_KEY` / `STORAGE_SECRET_KEY` / `STORAGE_REGION` / `STORAGE_BUCKET` | 头像等对象存储 | 否（不配则上传报错） |
| `MAX_FILE_SIZE` | 上传上限 | 否（默认 10MB） |
| `MULTI_INSTANCE_NOTICE` | 启动时的多实例通告开关 | 否（默认 true） |

业务开关（邮件/短信/支付/模型密钥）不放在环境变量里：`vh_config` 表管，后台可热改。

### 本地 `.env` 的位置

`spring.config.import` 会按顺序读 `../.env`（仓库根）再读 `.env`（当前目录），
后读的赢——所以仓库根那份永远生效。两个都是 `optional:`，容器里不存在也不阻塞，
凭据由 compose 的 `env_file` 直接注入。

## 数据库与迁移

- `db/migration/V1__*.sql`：基线（表结构 + 行政区划种子）。
- `db/migration/V2+__*.sql`：增量迁移，启动时按版本号自动执行。
- **已存在的库接进来**：`baseline-on-migrate: true` 会把有表无历史的库打标到 V1 并跳过基线，
  之后只应用 V2+。线上那套手工建的库就是这么接的。
- 迁移脚本里 `placeholder-replacement: false`：短信模板正文含 `${code}` 字面量，
  Flyway 默认的占位符替换会把它当变量而报错。脚本内不需要变量替换，直接关掉。
- `clean-disabled: true`：迁移失败停在原地。自动清理会删掉半成品表，比失败更糟。
- 历史结构快照（不参与执行）：`db/schema.sql`、`db/seed/`。

## 代码结构

```
com.virtheart.lynvora
├── controller/      REST + SSE 入口（AgentChatController 提供 /chat、/resume）
├── service/         业务接口与实现（AgentTurnGuard 并发闸、AgentTurnRegistry 暂停回合）
├── core/
│   ├── llm/         模型目录、路由降级、计价、系统提示词
│   ├── metrics/     LynvoraMetrics：业务指标唯一出口
│   └── ops/         DeploymentAdvisor：启动时的部署形态通告
├── entity/ mapper/   MyBatis-Plus 数据层
└── config/          Sa-Token、跨域、存储等装配
```

## 可观测性

Actuator 暴露 `health`、`info`、`metrics`、`prometheus`（`application.yaml` 的
`management.endpoints.web.exposure.include`）。health 细节只在已授权时返回——
探活看 UP/DOWN 就够，明细不给外网。

Prometheus 抓 `/actuator/prometheus`。业务指标（`core/metrics/LynvoraMetrics`）：

| 指标 | 标签 | 含义 |
|---|---|---|
| `agent.turns` | `outcome` ∈ started/success/error/suspended/rejected | 回合计数，按结局拆分 |
| `agent.turns.active` | — | 在跑回合数 gauge |
| `agent.turn.duration` | `outcome` × `model` | 回合耗时（含失败） |
| `agent.turn.credits` / `agent.turn.input.tokens` / `agent.turn.output.tokens` | `model` | 单回合消耗 |

例行关注两条线：`agent.turns{outcome="error"}` 环比上涨 = 上游模型在抖；
`agent.turns{outcome="rejected"}` 持续非零 = 有用户在同时开多个回合（前端多开或脚本）。

标签只放低基数维度（结局 5 值、模型编码个位数行），`user`/`conversation` 一律不进——
高基数标签会把 Prometheus 撑爆。

## 多实例部署

**当前按单实例设计。** 启动日志里 `DeploymentAdvisor` 会打印一份进程内状态清单，
扩 `replicas > 1` 之前先按顺序处理：

1. `LlmModelCatalog`——模型并发信号量在实例内有效，N 个实例 = 上限 × N 打到上游密钥。
   换跨节点租约（Redis 计数即可复用 `AgentTurnGuard` 的模式）。
2. `AgentTurnRegistry`——等待确认的写工具回合挂在内存里，确认请求落到别的实例只会得到
   「确认已过期」（用户什么都没做错）。需要粘性会话，或把暂停回合外置。
3. `OrderServiceImpl`——订单轮询节流表同理，每个实例各算一份。
4. `AgentChatServiceImpl`——SSE 连接在实例内，HITL 确认与断线恢复要求回到同一实例。

已经在 Redis 上、多实例安全的：Sa-Token 会话、`AgentTurnGuard` 回合并发闸。

## 测试

```bash
mvn test          # 单元测试（48 个，无需外部依赖）
mvn verify        # 测试 + 打包
```

`RustFsProbeTest` 在 `STORAGE_ACCESS_KEY` 未设置时自动跳过（要连真实对象存储）。

## 部署

```bash
./build-push-lynvora.sh        # 构建镜像并推华为云 SWR
cd .. && docker compose up -d  # 单机拉起
```

CI（`.github/workflows/ci.yml`）：push/PR 时跑 `mvn verify`；前端仓库有对应的
`lint` + `tsc --noEmit` + `build` 流水线。两个仓库目前都没有配置远端，
CI 在首次 push 到 GitHub 后自动生效。

## 已知取舍（有意为之）

- **前后端两个独立仓库、一个 compose**：`lynvora` 与 `lynvora-ui` 各自独立 git，
  部署编排放工作区根目录（镜像 tag 版本号在那边的 `.env`）。
- **额度是流水求和**：`vh_credit_log` SUM 出余额，并发回合由 `AgentTurnGuard`
  限流兜底（每用户 3），而非带条件原子写入——后者会让「账面允许负、充值冲抵」失效。
- **暂停回合不跨重启**：`AgentTurnRegistry` 是内存态，重启后未确认的回合丢失，
  前端提示「确认已过期」。持久化要上 AgentSession + checkpoint，一期规模不值。
- **`account-panels.tsx` / `chat-panel.tsx` 千行级**：已拆到 hooks/子组件层，
  继续拆的收益低于风险，留待页面级重构时一并做。
