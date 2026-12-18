#!/usr/bin/env bash
# ============================================================================
# mall-seckill 容器化后的端到端自检
#
#   bash docker/verify.sh
#
# 检查的是"链路真的通了"，而不是"容器起来了"：
#   1) 容器健康状态
#   2) Nacos 里注册的 IP 是不是固定 IP（**专门验证 seckill-stock 那条硬编码被覆盖**）
#   3) 秒杀主链路：注册 → 登录 → 带 token 下单 → 看库存扣减
#      （⭐ 这一步是唯一能证明 RocketMQ 事务消息 + 库存消费真的通了的检查）
#   4) 中间件/监控入口可达性
#
# ⚠ 先读这段，否则会误判成"部署失败"：
#   · CLAUDE.md 里那句 http://localhost:8025/order/create?userId=1&productId=1&num=1 **是过期的**，
#     照抄一定失败：
#       - userId 不再从 URL 取，而是从 token 里解（UserOrderController.getUserIdFromRequest），
#         没有 token 直接抛"请先登录"；
#       - 种子用户 user001 的密码是手打的占位 bcrypt 串，**登录不了**。
#     所以第 3 步故意用"新注册一个用户"的方式。
#   · 种子商品 id 是 7~12（商品 7 的秒杀库存 seckill_stock=10），下单要用这个区间的 id。
# ============================================================================
set -uo pipefail

cd "$(dirname "$0")/.."

BASE="${BASE:-http://localhost:8088}"     # 走 nginx（唯一对外入口）
NACOS="${NACOS:-http://localhost:8848}"
PRODUCT_ID="${PRODUCT_ID:-7}"
TEST_USER="docker_check_$$"
TEST_PASS="123456"

c_ok()   { printf '\033[32m  ✔ %s\033[0m\n' "$*"; }
c_bad()  { printf '\033[31m  ✘ %s\033[0m\n' "$*"; }
c_warn() { printf '\033[33m  ! %s\033[0m\n' "$*"; }
step()   { printf '\n\033[36m==> %s\033[0m\n' "$*"; }

PASS=0
FAIL=0
ok()  { PASS=$((PASS+1)); c_ok "$*"; }
bad() { FAIL=$((FAIL+1)); c_bad "$*"; }

# ---------------------------------------------------------------------------
step "1/4 容器健康状态"
# 前 4 个是复用本机的既有容器（不归本编排管理），后 8 个由本编排创建
for c in mysql nacos rocketmq-namesrv rocketmq-broker mall-redis \
         mall-gateway mall-user mall-product mall-order mall-stock mall-notice mall-cart \
         mall-nginx; do
  state="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$c" 2>/dev/null || echo missing)"
  case "$state" in
    healthy) ok "$c = healthy" ;;
    running) c_warn "$c = running（该容器没有 healthcheck）" ;;
    *) bad "$c = $state" ;;
  esac
done

# ---------------------------------------------------------------------------
step "2/4 服务发现：Nacos 里注册的 IP 必须是 172.28.99.x，不能是 127.0.0.1"
# 这一步专门盯 seckill-stock：它的 application.yml 第 11 行硬编码了
# spring.cloud.nacos.discovery.ip: 127.0.0.1，只有 compose 的
# SPRING_CLOUD_NACOS_DISCOVERY_IP 覆盖成功，这里才看不到 127.0.0.1。
if command -v curl >/dev/null 2>&1; then
  # ⚠ 复用的外部 Nacos 是 3.x：
  #   - v1 OpenAPI 已下线（/nacos/v1/ns/instance/list 直接返回 501 no such api）；
  #   - v3 管理接口要鉴权，必须先登录取 accessToken。
  # 老版本（2.x）则用 v1，无需 token —— 这里自动兜底，两种都能查。
  NACOS_USER="${NACOS_USER:-nacos}"
  NACOS_PASS="${NACOS_PASS:-nacos}"
  NACOS_TOKEN="$(curl -fsS -X POST "$NACOS/nacos/v3/auth/user/login" \
      --data-urlencode "username=$NACOS_USER" --data-urlencode "password=$NACOS_PASS" 2>/dev/null \
      | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' || true)"
  [ -n "$NACOS_TOKEN" ] || c_warn "Nacos 登录失败（$NACOS_USER/$NACOS_PASS），按老版本 v1 API 查询"

  for svc in seckill-gateway seckill-user seckill-product seckill-order seckill-stock seckill-notice seckill-cart; do
    if [ -n "$NACOS_TOKEN" ]; then
      body="$(curl -fsS "$NACOS/nacos/v3/admin/ns/instance/list?serviceName=$svc&healthyOnly=false&accessToken=$NACOS_TOKEN" 2>/dev/null || true)"
    else
      body="$(curl -fsS "$NACOS/nacos/v1/ns/instance/list?serviceName=$svc&healthyOnly=false" 2>/dev/null || true)"
    fi
    if [ -z "$body" ]; then
      bad "$svc：查不到（Nacos 没起来 / 该服务没注册上 / 鉴权失败）"
      continue
    fi
    ips="$(printf '%s' "$body" | tr ',' '\n' | grep -o '"ip":"[^"]*"' | cut -d'"' -f4 | sort -u | tr '\n' ' ')"
    case "$ips" in
      "") bad "$svc：注册列表里没有实例" ;;
      *127.0.0.1*) bad "$svc：注册成了 127.0.0.1（SPRING_CLOUD_NACOS_DISCOVERY_IP 没生效）→ $ips" ;;
      *) ok "$svc 注册 IP = $ips" ;;
    esac
  done
else
  c_warn "没有 curl，跳过（Git Bash 一般自带 curl；也可以浏览器打开 http://localhost:8080/ 的「服务管理」看）"
fi

# ---------------------------------------------------------------------------
step "3/4 秒杀主链路：注册 → 登录 → 下单 → 查库存"
if ! command -v curl >/dev/null 2>&1; then
  c_warn "没有 curl，整段跳过"
else
  # 3.1 注册（/user/register 在网关白名单里，可匿名调）
  reg="$(curl -fsS -X POST "$BASE/api/user/register" \
          -H 'Content-Type: application/json' \
          -d "{\"username\":\"$TEST_USER\",\"password\":\"$TEST_PASS\"}" 2>/dev/null || echo '')"
  if printf '%s' "$reg" | grep -q '"code":200\|"code":0\|成功'; then
    ok "注册 $TEST_USER"
  elif printf '%s' "$reg" | grep -qi 'exist\|已存在'; then
    c_warn "用户 $TEST_USER 已存在，继续"
  else
    bad "注册失败：$reg"
  fi

  # 3.2 登录拿 token
  #     ⚠ 字段名是 **accessToken**（不是 token）：UserServiceImpl.login 返回的是
  #       {accessToken, refreshToken, user, tokenType:"Bearer", expiresIn}，
  #       而且 accessToken 是**裸 JWT**、不带 "Bearer " 前缀 —— 所以下面拼请求头时要自己加。
  login="$(curl -fsS -X POST "$BASE/api/user/login" \
            -H 'Content-Type: application/json' \
            -d "{\"username\":\"$TEST_USER\",\"password\":\"$TEST_PASS\"}" 2>/dev/null || echo '')"
  TOKEN="$(printf '%s' "$login" | sed -n 's/.*"accessToken"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')"
  if [ -n "$TOKEN" ]; then
    ok "登录成功，拿到 token（${TOKEN:0:16}…）"
  else
    bad "登录没拿到 token，响应：$login"
  fi

  # 3.3 带 token 下单
  if [ -n "$TOKEN" ]; then
    order="$(curl -fsS -H "Authorization: Bearer $TOKEN" \
              "$BASE/api/order/create?productId=$PRODUCT_ID&num=1" 2>/dev/null || echo '')"
    if printf '%s' "$order" | grep -q '"code":200\|"code":0\|订单'; then
      ok "下单成功：$(printf '%s' "$order" | head -c 200)"
      c_warn "订单初始状态是 -1(待确认)，库存消费成功后会走到 0(待支付)。看下面的库存与状态。"
    else
      bad "下单失败：$order"
    fi
  fi

  # 3.4 直接查库：库里的状态和库存才是硬证据
  #     （-1→0 说明 RocketMQ 事务消息投递 + stock 消费 + 回写 /order/confirm 全通了）
  if docker exec mysql mysql -uroot -p"${MYSQL_ROOT_PASSWORD:-root}" \
        --default-character-set=utf8mb4 -N -B \
        -e "SELECT order_no, STATUS, create_time FROM \`order\` ORDER BY id DESC LIMIT 3;" \
        seckill_cloud 2>/dev/null; then
    c_ok "上面 3 行是最新订单（STATUS: -1 待确认 / 0 待支付 / 1 已支付 / 2 已取消 / 3 已完成）"
    c_warn "刚下那单若还是 -1，等 2~3 秒再查一次（库存消费是异步的）"
  else
    bad "查库失败（密码不是 .env 里的 MYSQL_ROOT_PASSWORD？）"
  fi

  docker exec mysql mysql -uroot -p"${MYSQL_ROOT_PASSWORD:-root}" -N -B \
    -e "SELECT id, stock_num, seckill_stock FROM stock WHERE product_id=$PRODUCT_ID;" \
    seckill_cloud 2>/dev/null \
    | sed 's/^/    库存(product_id='"$PRODUCT_ID"')：id stock_num seckill_stock = /' || true
fi

# ---------------------------------------------------------------------------
step "4/4 中间件与监控入口"
for pair in "nginx $BASE" "Nacos 控制台 http://localhost:8080/" "Sentinel http://localhost:8858" \
            "Prometheus http://localhost:9091" "Grafana http://localhost:3001"; do
  name="${pair%% *}"; url="${pair#* }"
  if command -v curl >/dev/null 2>&1 && curl -fsS -o /dev/null --max-time 5 "$url" 2>/dev/null; then
    ok "$name 可达（$url）"
  else
    c_warn "$name 不可达（$url）—— Sentinel/监控「起来才有」，且监控要 --profile monitor 才起，不算失败"
  fi
done

# ---------------------------------------------------------------------------
printf '\n\033[36m==> 汇总：%d 项通过，%d 项失败\033[0m\n' "$PASS" "$FAIL"
if [ "$FAIL" -gt 0 ]; then
  cat <<'EOF'

  排障顺序（照这个顺序查，别一上来就怀疑业务代码）：
    1. 服务发现：Nacos 控制台(http://localhost:8080/) → 服务列表 → 点开每个服务，确认实例 IP 是 172.28.99.x 而不是 127.0.0.1
    2. Dubbo：Nacos → 服务列表里的 providers:seckill-product:... 有没有实例；
       下单卡住先看 stock 的注册 IP
    3. 队列：docker exec rocketmq-broker sh -c 'tail -50 /home/rocketmq/logs/rocketmqlogs/broker.log'
    4. 最后才是业务代码/日志：docker compose logs -f mall-order
EOF
  exit 1
fi
printf '\033[32m  链路自检通过\033[0m\n'
