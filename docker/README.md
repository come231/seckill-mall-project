# 全栈容器化（docker compose）

把 6 个商城服务 + 网关 + Vue 前端，连同 Redis / Sentinel
（以及可选的 Prometheus + Grafana）编排在一套 compose 里，一条命令起停。
**MySQL / Nacos / RocketMQ 不在本编排内**：直接复用本机既有的 Docker 容器
（`mysql` / `nacos` / `rocketmq-namesrv` / `rocketmq-broker`），避免重复拉起一套。
**不改任何服务的业务源码** —— yml 里写死的 `localhost` 全靠环境变量覆盖。

```
                浏览器
                  │  http://localhost:8088
                  ▼
        ┌───────────────────┐
        │  mall-nginx (.20) │  静态站(seckill-vue dist) + /api 剥前缀
        └─────────┬─────────┘
                  │  /api/** → mall-gateway:8025
                  ▼
        ┌───────────────────┐
        │ mall-gateway(.21) │  JWT 过滤 / Sentinel 网关限流 / lb:// 路由
        └──┬─────┬─────┬────┘
   ┌───────┘     │     └────────────┐
   ▼             ▼                  ▼
 user(.22)   product(.23)      order(.24)
             stock(.25)        notice(.26)
             cart(.27)
   │             │                  │
   └─────────────┴──────────────────┘
                 │
   ┌─────────────┼──────────────┬───────────────┐
   ▼             ▼              ▼               ▼
 Nacos(.12)  MySQL(.10)     Redis(.11)   RocketMQ(.13 namesrv
 服务/配置/Dubbo             缓存/限流     / .14 broker)
  ↑ 外部容器    ↑ 外部容器                  + Sentinel(.15，本编排管理)
  （复用本机既有容器，接入 mall-seckill-net 后使用上述固定 IP）
```

---

## 1. 快速上手

```bash
# 唯一入口（推荐）：构建 jar → 构建镜像 → 分批启动，每批等健康
bash docker/deploy.sh

# 想连 Prometheus + Grafana 一起起
bash docker/deploy.sh --monitor

# jar / 镜像已经构建过了，只想起停
bash docker/deploy.sh --skip-build
docker compose down            # 只停本编排的容器（外部 MySQL/Nacos/RocketMQ 不受影响）
docker compose down -v         # 连 Redis 数据卷一起删（不会清外部 MySQL）
```

起来之后：

| 入口 | 地址 | 账号 |
| --- | --- | --- |
| **前端（唯一对外入口）** | http://localhost:8088 | 自己注册 |
| 网关直连（排障用） | http://localhost:8025 | |
| Nacos 控制台（外部容器） | http://localhost:8080/ | nacos / nacos |
| Sentinel 控制台 | http://localhost:8858 | sentinel / sentinel |
| Prometheus / Grafana（`--monitor`） | http://localhost:9091 · http://localhost:3001 | admin / admin |

### 复用本机既有基础设施容器

MySQL / Nacos / RocketMQ 由 `D:\docker\database`、`D:\docker\cloud`、`D:\docker\MQ`
三套 compose 管理，本仓库**不创建也不删除**它们。商城容器要通过固定 IP 访问它们，
所以首次使用（或外部容器重建后）需要把它们接入 `mall-seckill-net`：

```bash
# 1) 确保外部容器在跑（已在跑会自动跳过）
docker start mysql nacos rocketmq-namesrv rocketmq-broker

# 2) 接入商城网络并分配固定 IP
docker network connect --ip 172.28.99.10 mall-seckill-net mysql
docker network connect --ip 172.28.99.12 mall-seckill-net nacos
docker network connect --ip 172.28.99.13 mall-seckill-net rocketmq-namesrv
docker network connect --ip 172.28.99.14 mall-seckill-net rocketmq-broker

# 3) 关键：broker 通告给客户端的地址必须与上面一致
#    文件 D:\docker\MQ\rocketmq\conf\broker.conf 中：
#      brokerIP1 = 172.28.99.14
#    改完重启 broker：docker restart rocketmq-broker
```

`bash docker/deploy.sh` 会自动完成第 1、2 步（幂等）；第 3 步只做检查、不一致会拦下。

端到端自检（**别只看容器起来了**）：

```bash
bash docker/verify.sh
```

它会验证：容器健康 → Nacos 注册的 IP 是不是固定 IP → 注册/登录/带 token 下单/
看库存扣减。

> ⚠ `verify.sh` 走的是**新注册一个用户**的路径。CLAUDE.md 里那句
> `http://localhost:8025/order/create?userId=1&productId=1&num=1` 是过期的，照抄会失败，原因见 §7。

---

## 2. 端口与地址总表

容器内互访一律用**固定 IP**（网段由 `.env` 的 `MALL_NET_PREFIX` 派生，本机固定为 `172.28.99.0/24`）。

| 组件 | 容器名 | 容器内 | 固定 IP | 宿主映射（都绑 127.0.0.1，除网关/nginx） |
| --- | --- | --- | --- | --- |
| MySQL（外部容器） | mysql | 3306 | .10 | 3306 |
| Redis 7（本编排） | mall-redis | 6379 | .11 | 6380 |
| Nacos（外部容器） | nacos | 8848 / 9848 / 8080 | .12 | 8848 / 9848 / 8080 |
| RocketMQ namesrv（外部） | rocketmq-namesrv | 9876 | .13 | 9876 |
| RocketMQ broker（外部） | rocketmq-broker | 10911 / 10909 | .14 | 10911 / 10909 |
| Sentinel Dashboard 1.8.6 | mall-sentinel-dashboard | 8858 | .15 | 8858 |
| Prometheus（profile） | mall-prometheus | 9090 | .17 | 9091 |
| Grafana（profile） | mall-grafana | 3000 | .18 | 3001 |
| Nginx 1.27 | mall-nginx | 80 | .20 | **8088（唯一对外）** |
| seckill-gateway | mall-gateway | **8025** | .21 | 8025 |
| seckill-user | mall-user | 8110 | .22 | 8110 |
| seckill-product | mall-product | 8030 | .23 | 8030 |
| seckill-order | mall-order | 8060 | .24 | 8060 |
| seckill-stock | mall-stock | 8040 | .25 | 8040 |
| seckill-notice | mall-notice | 8050 | .26 | 8050 |
| seckill-cart | mall-cart | 8070 | .27 | 8070 |

宿主端口都是**为了避开本机已被占用的端口**才这么选的：`80`(另一个 nginx)、`3306`(本机 MySQL)、
`6379`(另一个 redis)、`8000`、`8080`、`9090`、`3000`、`8001` 都已在监听。

---

## 3. 环境变量覆盖一览（哪个变量治哪个病）

各服务的 `application.yml` 把地址写死成 `localhost`，compose 用下面这些覆盖（**环境变量优先级高于 yml**）。

| 变量 | 作用范围 | 不设会怎样 |
| --- | --- | --- |
| `SPRING_CLOUD_NACOS_DISCOVERY_SERVER_ADDR` | 全部商城服务 | 去连容器自己的 8848，注册不上 |
| `SPRING_CLOUD_NACOS_CONFIG_SERVER_ADDR` | 全部商城服务 | 同上（各服务的 bootstrap.yml 单独配了一份 config 地址） |
| `SPRING_CLOUD_NACOS_DISCOVERY_IP` | 全部商城服务 | **`seckill-stock` 必设**：它 yml 里硬编码了 `ip: 127.0.0.1`，不覆盖就以 127.0.0.1 注册，别人永远连不上 |
| `DUBBO_PROTOCOL_HOST` | order/product/stock/notice/cart | 注册到 Nacos 的 provider 地址是 127.0.0.1，消费方订不到 provider |
| `ROCKETMQ_NAME_SERVER` | order/stock/notice | 连不上 namesrv，事务消息发不出去 |
| `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` | 全部 | 连不上库（Druid 也从 `spring.datasource.*` 取 url） |
| `SPRING_REDIS_HOST/PORT` | 全部商城服务 | 连不上 Redis |
| `SERVER_PORT` | 仅网关 | 统一为 8025（与 nginx 反代、CLAUDE.md 一致） |
| `SPRING_APPLICATION_JSON` | 仅网关 | Sentinel 规则数据源指向外部 Nacos `172.28.99.12:8848`，见 §4 |

顺带一个好消息：各服务 Dubbo 的 `registry.address` / `metadata-report.address` 写的是
`nacos://${spring.cloud.nacos.discovery.server-addr:127.0.0.1:8848}`，**是从发现地址派生的** ——
所以覆盖发现地址就同时修好了 Nacos 注册、Dubbo 注册中心、Dubbo 元数据中心三处。

---

## 4. 几个绕不开的取舍（改之前先读）

### 4.1 为什么用固定 IP，而不是容器名

Nacos 注册的是**地址字符串**，消费端（网关 `lb://`、Feign、Dubbo、RocketMQ 的 `brokerIP1`）
拿它建连接。用容器名就得指望 Docker 内置 DNS 在每个框架里都解析成功，不确定性高；
`seckill-stock` 还额外在 yml 里硬编码了 `127.0.0.1`。固定 IP 一次消除全部不确定性。
代价是**不能 `--scale`**，对本项目无影响。

网段默认 `172.28.99.0/24`（`172.23.0.0/16` 已被本机 `monitoring_default` 占用）。
改 `.env` 的 `MALL_NET_PREFIX` 就能整体搬家 —— 但 **外部 RocketMQ 的
`D:\docker\MQ\rocketmq\conf\broker.conf` 里的 `brokerIP1` / `namesrvAddr` 是写死的，
必须同步改**（RocketMQ 的配置读不了环境变量）。
`deploy.sh` 启动前会比对这两处，不一致会直接拦下来。

> 例外：`docker/nginx/nginx.conf` 里反代用的是容器名 `mall-gateway:8025`。
> 这层是"纯客户端 HTTP 代理"，Docker DNS 在这里是最成熟稳定的用法，
> 又能让 nginx.conf 不跟网段绑死。两类配置的区别就在这：**要"通告出去"的地址用固定 IP，
> 自己发起的连接用容器名。**
>
> 但**不能**写成 `proxy_pass http://mall-gateway:8025/;` 这种静态形式 ——
> nginx 对静态 upstream 是在**配置加载时**解析域名的，会踩两个坑（本套第一次构建就撞上了第 1 个）：
> 1. **镜像构建直接失败**：`RUN nginx -t` 报 `host not found in upstream "mall-gateway"` ——
>    构建阶段根本没有这个容器，DNS 里查不到。
> 2. 网关容器重建后 IP 变了，nginx 会一直用启动时缓存的旧 IP，直到它自己被重启。
>
> 所以 nginx.conf 里配了 `resolver 127.0.0.11 valid=10s` + `set $gateway mall-gateway;`，
> 用**变量式** `proxy_pass http://$gateway:8025;` 把解析推迟到每次请求。
> ⚠ 代价是变量式 proxy_pass 会**原样透传 URI**，不能再靠"proxy_pass 末尾加 `/`"剥前缀，
> 所以 `/api/` 那里改用 `rewrite ^/api/(.*)$ /$1 break;` 显式剥 —— 这两处是连体的，改一处必须改另一处。

### 4.2 网关端口统一 8025

`seckill-gateway/src/main/resources/application.yml` 第 2 行已是 `8025`，
compose 里再用 `SERVER_PORT=8025` 显式固定，`seckill-gateway/Dockerfile` 的
`EXPOSE`/`HEALTHCHECK` 读 `${SERVER_PORT}` —— 三处保持一致，不再有 8000/8025 的分叉。

### 4.3 网关的 Sentinel 数据源只能用 `SPRING_APPLICATION_JSON`

yml 里是 `spring.cloud.sentinel.datasource.gw-flow-nacos.nacos.server-addr` 这类
**带横线的 map key**，用环境变量**根本写不出来**：`SystemEnvironmentPropertyMapper` 会把下划线
按层级拆开，`..._GW_FLOW_NACOS_...` 得到的 key 是 `gw`；而
`SentinelDataSourceHandler.getValidDataSourceProperties()` 在字段数不为 1 时返回 `null`
→ **启动直接失败**（比不生效更糟）。

唯一可行写法是 `SPRING_APPLICATION_JSON`：它被解析成 `JsonPropertySource`，属性名保持字面量、
优先级高于 `application.yml`，且按 key 合并（只补两处 `server-addr`，其余子键仍走 yml）。

### 4.4 RocketMQ 的 JVM 参数由外部容器自己的 compose 管理

本编排不再创建 broker/namesrv，`JAVA_OPT_EXT` 之类的调优请在
`D:\docker\MQ` 的 compose 里改。注意镜像默认 `-Xms8g -Xmx8g -Xmn4g`，
覆盖时 `-Xms/-Xmx/-Xmn` 三个都要给全，否则残留的 `-Xmn4g` 可能大于 `-Xmx`，JVM 直接起不来。

---

## 5. 数据持久化与初始化

本编排只管理 Redis 及监控的命名卷：
`mall-redis-data`、`mall-prometheus-data`、`mall-grafana-data`。

MySQL / Nacos / RocketMQ 的数据在**外部容器自己的卷**里，`docker compose down -v` 不会碰。
（早先由本编排创建的 `mall-mysql-data`、`mall-nacos-data`、`mall-rocketmq-broker-store` 等
卷已不再使用，确认不需要旧数据后可自行 `docker volume rm`。）

外部 MySQL 容器里已经导入好 `seckill_cloud`，本编排不再挂 SQL 初始化脚本。
真要重建库，手工导入：

```bash
# 建表 + 种子数据（顺序不能反：cart_table.sql 依赖 product/order 表）
docker exec -i mysql mysql -uroot -proot < database/secill_cloud.sql
docker exec -i mysql mysql -uroot -proot seckill_cloud < database/cart_table.sql
docker exec -i mysql mysql -uroot -proot seckill_cloud < database/dev_seed_my_orders.sql
```

> `database/secill_cloud.sql` 里已包含 `CREATE DATABASE`，后两个脚本需指定库名。
> `database/migrate_order_product_normalize.sql` 不要跑 —— `order` 表已是规范化结构。

---

## 6. 排障手册

**照这个顺序查，别一上来就怀疑业务代码。**

1. **先看容器状态**：`docker compose ps`；挂了就看 `docker compose logs --tail 50 mall-xxx`。
2. **再查服务发现**：Nacos 控制台（http://localhost:8080/）→ 服务列表 → 点开每个服务，确认实例 IP 是 `172.28.99.x`。
   **看到 `127.0.0.1` 就是 `SPRING_CLOUD_NACOS_DISCOVERY_IP` 没生效**（`seckill-stock` 最容易中）。
3. **再看 Dubbo**：Nacos → 服务列表里 `providers:com.seckill.rpc.api.XxxRpcService:...` 有没有实例。
   消费方报"服务暂时不可用"之类就是这一层断了。
4. **最后看业务日志**：`docker compose logs -f mall-order`。
5. RocketMQ 的日志不在 stdout，在外部容器文件里：
   `docker exec rocketmq-broker sh -c 'tail -50 /home/rocketmq/logs/rocketmqlogs/broker.log'`。

常见症状对照：

| 症状 | 多半是 |
| --- | --- |
| 容器起来又自己重启 / 被 OOMKill | 内存不够（Docker VM 只有 7.9G，见 §8）。`docker stats --no-stream` |
| 下单卡住然后超时 | `seckill-stock` 注册成了 127.0.0.1（第 2 步） |
| 发消息报 `no route info of this topic` | `broker.conf` 里的 `brokerIP1` 与网段不一致（看着像 topic 没建，其实是地址错） |
| 前端页面空白 / 刷新 404 | nginx 静态站没挂上，或 `try_files` 被改坏 |
| 前端能显示但所有接口 404 | `/api/` 的剥前缀坏了：变量式 proxy_pass 下必须靠 `rewrite ... break`，不是靠 proxy_pass 末尾那个 `/` |
| nginx 起了但所有接口 502 | 网关没起来，或 nginx.conf 里 `set $gateway` / `resolver` 被删了 |
| broker/namesrv 日志里出现 `/root/...` 的 Permission denied | 存储/日志卷挂到了 `/root` —— `apache/rocketmq` 镜像是 **rocketmq 用户**（HOME=`/home/rocketmq`），不是 root |
| 容器里 `curl` 探活恒失败 | 该镜像里根本没有 curl/wget→ 用 `bash -c 'exec 3<>/dev/tcp/...'` |
| 中文变乱码 | 初始化 SQL 的字符集问题；确认 `product` 表里的商品名是否正常 |

---

## 7. 文档与仓库现状不符（本次不修，但排障时别被带偏）

| 文档说 | 实际是 |
| --- | --- |
| Spring Boot **2.7.18** | 根 `pom.xml` 是 **2.7.3** |
| Spring Cloud Alibaba **2021.0.5** | 根 `pom.xml` 是 **2021.0.5.0** |
| 网关端口 **8025** | 工作区 `application.yml` 是 **8000**（git HEAD 是 8025）→ 容器里由 `SERVER_PORT` 统一成 8025 |
| `/order/create?userId=1&productId=1&num=1` 可测 | `OrderController` **整个类已注释废弃**；生效的是 `UserOrderController`，`userId` 从 token 里解，不接受 URL 传参 |
| 种子用户 `user001` 可直接登录 | 它的密码是手打的占位 bcrypt 串，**登录不了**；`sys_admin` 存的是 `123456` 的 MD5 |
| 服务端口 8010/8020/... | user=8110、product=8030、order=8060、stock=8040、notice=8050、cart=8070 |
| 登录响应字段叫 `token` | 实际是 `accessToken`（另有 `refreshToken`、`tokenType:"Bearer"`） |
| `测试地址 http://localhost:8025/...` 直连网关 | 容器里推荐走 nginx 8088（`/api` 会剥前缀），直连 8025 时路径不带 `/api` |

---

## 8. 已知的既有问题（**不是容器化搞出来的**）

**前端控制台每 3 秒刷一次「❌ WebSocket连接已关闭，3秒后自动重连」。**

`seckill-vue/src/stores/websocket.js:20` 把地址写死成 `ws://localhost:8000/notice/ws/${userId}`，
而**服务端根本没有这个端点**：`seckill-notice/.../WebSocket/WebSocketService.java`
整个文件从第 1 行 `//package` 起全被注释掉了，`NoticeConsumer` 里的注入也注释着。
所以这条连接在本机直接跑服务时就已经连不上，与容器化无关。
（顺带：`onclose` 里调的 `useUserStore()` 没有 import，真正触发时会抛 `ReferenceError`。）

处理方式：**不动它**（属于既有死代码，超出本次范围）。也**没有**给 nginx 加 WebSocket 代理 ——
没有端点可代理，加了只是一段看起来合理却永远不生效的配置。

---

## 9. 内存预算

本机 Docker VM 只有 **7.9G**，且已被别的栈（ES、两个 MySQL、Prometheus 等）占掉约 3G。
本套的实际占用约：

| 类别 | 实际占用 |
| --- | --- |
| 7 个商城服务（堆 192m×4 + 256m×3 + Metaspace/JVM 开销） | ≈ 3.4G |
| MySQL + Redis + nginx | ≈ 0.9G |
| Nacos(512m 堆) + RocketMQ namesrv/broker + Sentinel | ≈ 1.8G |
| **合计** | **≈ 6.9G** |

所以：**全量启动前先把无关容器停掉**，否则会被 OOMKill（表现是"起来了又自己重启"）。
监控（Prometheus + Grafana）放在 `monitor` profile 里默认不起，需要时再加 `--monitor`（再 +800M）。

启动方式也是为此分 5 批的（`deploy.sh`），不是一把梭 `up -d`。

---

## 10. Sentinel 镜像拉不到怎么办

Sentinel Dashboard **没有官方 Docker 镜像**，用的是社区镜像 `bladex/sentinel-dashboard:1.8.6`。
拉不到时的兜底（本地已有 `eclipse-temurin:21-jre`）：

```bash
# 1) 下载 jar（任意一个 Sentinel 下载源，1.8.6）
# 2) 在任意空目录建 Dockerfile：
cat > Dockerfile <<'EOF'
FROM eclipse-temurin:21-jre-jammy
COPY sentinel-dashboard-1.8.6.jar /app/app.jar
EXPOSE 8858
ENTRYPOINT ["java","-Xmx256m","-Dserver.port=8858","-Dcsp.sentinel.dashboard.server=localhost:8858","-Dproject.name=sentinel-dashboard","-jar","/app/app.jar"]
EOF
docker build -t bladex/sentinel-dashboard:1.8.6 .
```

或者干脆不改：Sentinel 起不来**不会拦住网关**（`depends_on` 用的是 `service_started`，
网关 `eager:true` 连不上只会打日志重试），只是看不到控制台。其它镜像名也都能通过 `.env` 换。

---

## 11. 本套编排取代了哪些旧文件

`docker-compose.aliyun.yml`、`deploy.sh`、`deploy-aliyun.sh` 都还在仓库里，但**已经跑不起来**：

- `docker-compose.aliyun.yml` 引用的 `./redis.conf`、`./nginx/nginx.conf`、`./nginx/ssl` **在仓库里不存在**；
  网关端口写死 8000；缺 Sentinel；`seckill-stock` 少了 `SPRING_CLOUD_NACOS_DISCOVERY_IP`
  （于是它一定以 127.0.0.1 注册，必挂）。
- `deploy.sh` 调用的 `docker-compose.yml` / `docker-compose.full.yml` 也不存在。

本次**没有删改**它们（历史脚本，留着当参考），但请以上面的 `docker-compose.yml` + `docker/deploy.sh`
为准。