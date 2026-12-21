# mall-seckill k6 秒杀压测与一致性核验套件

## 目录说明
- [prepare_loadtest.sql](./prepare_loadtest.sql)：幂等生成 500 个压测用户（`load_user_001` ~ `load_user_500`，密码 `123456`），重置测试商品（`id=9`）库存并清理压测历史订单。
- [verify_ratelimit.js](./verify_ratelimit.js)：限流与降级专项验证脚本（验证订单服务 `UserQpsLimiter` 令牌桶 + Sentinel 网关流控）。
- [seckill_loadtest.js](./seckill_loadtest.js)：多用户独立 Token 秒杀压测脚本（支持 `50 / 100 / 200 / 500 VU` 分档，统计成功/售罄/重复购买/限流/异常，输出 QPS、成功 TPS、平均耗时、P90/P95/P99）。
- [verify_consistency.sql](./verify_consistency.sql)：压测后 MySQL 订单与库存一致性对账 SQL（核验 `超卖 = 0`）。

## 运行方式（Docker 版 k6，零本机安装）

```powershell
# 1. 准备 500 个压测用户并重置库存
Get-Content test\prepare_loadtest.sql | docker exec -i mysql mysql -uroot -proot seckill_cloud

# 2. 限流专项验证（开启 Sentinel + 令牌桶时）
docker run --rm -i --add-host=host.docker.internal:host-gateway `
  -e BASE_URL=http://host.docker.internal:8025 `
  -v "${PWD}\test:/scripts" grafana/k6 run /scripts/verify_ratelimit.js

# 3. 分档压测（50 / 100 / 200 / 500 VU）
docker run --rm -i --add-host=host.docker.internal:host-gateway `
  -e BASE_URL=http://host.docker.internal:8025 -e VU_COUNT=100 -e MAX_USERS=100 -e DURATION=15s `
  -v "${PWD}\test:/scripts" grafana/k6 run /scripts/seckill_loadtest.js

# 4. 等待 5~10 秒待 RocketMQ 消费归零后核对订单与库存一致性
Get-Content test\verify_consistency.sql | docker exec -i mysql mysql -uroot -proot seckill_cloud
```
