#!/usr/bin/env bash
# ============================================================================
# mall-seckill 一键构建 + 分批启动
#
#   bash docker/deploy.sh                 # 构建 jar → 构建镜像 → 分批启动（核心组件）
#   bash docker/deploy.sh --skip-build    # 跳过构建，只启动（jar/镜像已就绪时用）
#   bash docker/deploy.sh --monitor       # 额外启动 Prometheus + Grafana
#   bash docker/deploy.sh --check         # 只做预检，不碰任何容器
#   bash docker/deploy.sh --down          # 停掉本套编排（保留数据卷）
#
# 为什么是"分批"而不是 docker compose up -d 一把梭：
#   服务要等 Redis（本编排）和外部 MySQL/Nacos/RocketMQ（复用本机既有容器）都就绪。
#   抢跑的服务会注册失败、连不上库，报出来的错五花八门（看着像业务 bug）。
#   本脚本每一批都等到 healthy 再进行下一批，并打印进度。
#
# ⚠ 外部基础设施（不归本编排管理）：
#   mysql / nacos / rocketmq-namesrv / rocketmq-broker 必须先存在，
#   本脚本会自动启动它们并接入 mall-seckill-net（固定 IP .10/.12/.13/.14）。
# ============================================================================
set -euo pipefail

# 切到仓库根目录（本脚本在 docker/ 下）
cd "$(dirname "$0")/.."
ROOT="$(pwd)"

DO_BUILD=1
PROFILES=()
MODE="up"

for arg in "$@"; do
  case "$arg" in
    --skip-build) DO_BUILD=0 ;;
    --monitor)    PROFILES=(--profile monitor) ;;
    --check)      MODE="check"; DO_BUILD=0 ;;
    --down)       MODE="down" ;;
    -h|--help)    sed -n '2,12p' "$0"; exit 0 ;;
    *) echo "未知参数: $arg（用 --help 看用法）" >&2; exit 2 ;;
  esac
done

c_ok()   { printf '\033[32m%s\033[0m\n' "$*"; }
c_warn() { printf '\033[33m%s\033[0m\n' "$*"; }
c_err()  { printf '\033[31m%s\033[0m\n' "$*" >&2; }
step()   { printf '\n\033[36m==> %s\033[0m\n' "$*"; }

# ---------------------------------------------------------------------------
# docker compose 直通（带 profile）
# ---------------------------------------------------------------------------
dc() { docker compose "${PROFILES[@]}" "$@"; }

# 等一个容器变 healthy（没有 healthcheck 的容器视为 running 即可）
wait_healthy() {
  local name="$1" timeout="${2:-240}" waited=0 state
  printf '    ⏳ %-28s' "$name"
  while [ "$waited" -lt "$timeout" ]; do
    state="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$name" 2>/dev/null || echo missing)"
    case "$state" in
      healthy)                 printf ' %s\n' "$state"; return 0 ;;
      running)                 printf ' %s（无 healthcheck）\n' "$state"; return 0 ;;
      exited|dead|missing)     printf ' %s ✗\n' "$state"
                               c_err "    $name 挂了，最后 30 行日志："
                               docker logs --tail 30 "$name" 2>&1 | sed 's/^/      /' || true
                               return 1 ;;
    esac
    sleep 3; waited=$((waited + 3)); printf '.'
  done
  printf ' 超时(%ss) ✗\n' "$timeout"
  docker logs --tail 30 "$name" 2>&1 | sed 's/^/      /' || true
  return 1
}

# ---------------------------------------------------------------------------
# 启动外部基础设施容器（不重建），并接入 mall-seckill-net 的固定 IP
# ---------------------------------------------------------------------------
ensure_ext_container() {
  local name="$1" ip="$2" cur
  if ! docker inspect "$name" >/dev/null 2>&1; then
    c_err "  找不到外部容器 $name —— 它应来自本机既有 Docker 环境（详见 docker/README.md）"
    return 1
  fi
  if [ "$(docker inspect -f '{{.State.Running}}' "$name")" != "true" ]; then
    c_warn "  启动外部容器 $name"
    docker start "$name" >/dev/null
  fi
  cur="$(docker inspect -f '{{with index .NetworkSettings.Networks "mall-seckill-net"}}{{.IPAddress}}{{end}}' "$name" 2>/dev/null || true)"
  if [ "$cur" = "$ip" ]; then
    c_ok "  $name 已接入 mall-seckill-net（$ip）"
  else
    if [ -n "$cur" ]; then
      docker network disconnect mall-seckill-net "$name" >/dev/null 2>&1 || true
    fi
    docker network connect --ip "$ip" mall-seckill-net "$name"
    c_ok "  $name 接入 mall-seckill-net（$ip）"
  fi
}

# ---------------------------------------------------------------------------
# 0) 预检
# ---------------------------------------------------------------------------
step "0/5 预检"

docker info >/dev/null 2>&1 || { c_err "Docker 没在跑（docker info 失败）"; exit 1; }
c_ok "  Docker 可用：$(docker version --format '{{.Server.Version}}' 2>/dev/null)"

# .env：不强制，但推荐从样例复制
if [ ! -f .env ]; then
  cp .env.example .env
  c_warn "  没有 .env，已从 .env.example 复制一份（默认值即可用）"
else
  c_ok "  .env 已存在"
fi
# shellcheck disable=SC1091
NET_PREFIX="$(grep -E '^MALL_NET_PREFIX=' .env | tail -1 | cut -d= -f2 | tr -d '[:space:]')"
NET_PREFIX="${NET_PREFIX:-172.28.99}"
c_ok "  网段前缀 MALL_NET_PREFIX=$NET_PREFIX"

# broker.conf 里的 IP 必须和 MALL_NET_PREFIX 同网段 —— 这是唯一"改一处忘另一处"的坑。
# ⚠ RocketMQ 现在复用本机既有容器，配置在 D:\docker\MQ\rocketmq\conf\broker.conf
#   （Git Bash 路径 /d/docker/MQ/rocketmq/conf/broker.conf）。
BROKER_CONF="${BROKER_CONF:-/d/docker/MQ/rocketmq/conf/broker.conf}"
BROKER_IP="$(grep -E '^brokerIP1' "$BROKER_CONF" 2>/dev/null | awk -F'= *' '{print $2}' | tr -d '[:space:]')"
BROKER_NS="$(grep -E '^namesrvAddr' "$BROKER_CONF" 2>/dev/null | awk -F'= *' '{print $2}' | tr -d '[:space:]')"
case "$BROKER_IP" in
  "$NET_PREFIX".*) c_ok "  broker.conf 网段一致（brokerIP1=$BROKER_IP, namesrvAddr=$BROKER_NS）" ;;
  *)
    c_err "  ⚠⚠ broker.conf 与 .env 的网段不一致："
    c_err "     .env  MALL_NET_PREFIX = $NET_PREFIX"
    c_err "     broker.conf brokerIP1 = $BROKER_IP   namesrvAddr = $BROKER_NS"
    c_err "     RocketMQ 的配置读不了环境变量，必须手工把这两行改成 <$NET_PREFIX>.14 / <$NET_PREFIX>.13:9876，"
    c_err "     否则发消息会报 'no route info of this topic'（看着像 topic 没建，其实是 broker 通告了连不上的地址）。"
    [ "$MODE" = "check" ] || exit 1
    ;;
esac

# 内存：7.9G 的 Docker VM 跑全套要 4~5G 空闲
FREE_MEM="$(docker info --format '{{.MemTotal}}' 2>/dev/null || echo 0)"
c_ok "  Docker 内存上限 ≈ $(( FREE_MEM / 1024 / 1024 / 1024 ))G（本套实际占用约 4~5G）"
if command -v docker >/dev/null && docker stats --no-stream --format '{{.Name}} {{.MemUsage}}' 2>/dev/null | head -5 | grep -q .; then
  c_warn "  当前已在跑的容器（内存不够时它们就是被 OOMKill 的元凶，建议先停掉无关的）："
  docker stats --no-stream --format '    {{.Name}}\t{{.MemUsage}}' 2>/dev/null | head -8 || true
fi

if [ "$MODE" = "check" ]; then
  step "预检完成（--check：未启动任何容器）"
  exit 0
fi

if [ "$MODE" = "down" ]; then
  step "停止本套编排（数据卷保留；要连数据一起清就 docker compose down -v）"
  dc down
  c_ok "已停止"
  exit 0
fi

# ---------------------------------------------------------------------------
# 1) 构建 jar
# ---------------------------------------------------------------------------
if [ "$DO_BUILD" = "1" ]; then
  step "1/5 构建 jar（根 reactor）"
  # ⚠ 必须从**根目录**构建：各模块依赖 seckill-common / seckill-rpc-api
  #   兄弟模块，单独进某个目录 mvn package 会找不到 com.seckill.rpc.api。
  #   -DskipTests：4 个商城模块的 @SpringBootTest 需要 Nacos+MySQL，构建阶段不能跑。
  mvn -DskipTests package
  c_ok "  jar 构建完成"

  step "2/5 构建镜像"
  dc build
  c_ok "  镜像构建完成"
else
  step "1-2/5 跳过构建（--skip-build）"
  for j in seckill-gateway seckill-user seckill-product seckill-order seckill-stock \
           seckill-notice seckill-cart; do
    ls "$j"/target/*.jar >/dev/null 2>&1 || c_warn "  ⚠ 找不到 $j/target/*.jar，镜像会构建失败"
  done
fi

# ---------------------------------------------------------------------------
# 3) 分批启动
# ---------------------------------------------------------------------------
step "3/5 启动基础设施（第一批：Redis；同时接入外部 MySQL / Nacos / RocketMQ）"
dc up -d redis
wait_healthy mall-redis 60
# 这一批 Redis 先起，顺带让 compose 创建 mall-seckill-net，才能给外部容器分固定 IP
ensure_ext_container mysql                "${NET_PREFIX}.10"
ensure_ext_container nacos                "${NET_PREFIX}.12"
ensure_ext_container rocketmq-namesrv     "${NET_PREFIX}.13"
ensure_ext_container rocketmq-broker      "${NET_PREFIX}.14"
wait_healthy mysql 300
wait_healthy nacos 300
wait_healthy rocketmq-namesrv 120
wait_healthy rocketmq-broker 600   # 旧 store 大时要重建 consumequeue，给足时间

step "启动其它中间件（第二批：Sentinel）"
dc up -d sentinel-dashboard

step "4/5 启动微服务（第四批：网关 + 6 个商城服务）"
# ⚠ 注册到 Nacos 的 IP 是固定 IP；seckill-stock 的 yml 里硬编码了 127.0.0.1，
#   靠 compose 的 SPRING_CLOUD_NACOS_DISCOVERY_IP 覆盖 —— 这一条没生效的话，
#   后面"服务发现"那步会看到 mall-stock 注册成 127.0.0.1。
dc up -d gateway user product order stock notice cart
for c in mall-gateway mall-user mall-product mall-order mall-stock mall-notice mall-cart; do
  wait_healthy "$c" 300
done

step "5/5 启动统一入口（第五批：nginx）"
dc up -d nginx
wait_healthy mall-nginx 60

# ---------------------------------------------------------------------------
# 4) 收尾：体检
# ---------------------------------------------------------------------------
step "全部启动完毕，容器状态："
dc ps

cat <<EOF

  入口：      http://localhost:8088            （前端静态站 + /api 反代）
  网关直连：  http://localhost:8025            （绕开 nginx，排障用）
  Nacos：     http://localhost:8080/           （复用的外部 Nacos 3.x 控制台，nacos / nacos）
  Sentinel：  http://localhost:8858            （sentinel / sentinel）
  MySQL：     localhost:3306（外部容器 mysql）  RocketMQ：localhost:9876（外部容器）
EOF
if [ "${#PROFILES[@]}" -gt 0 ]; then
  echo "  Prometheus: http://localhost:9091"
  echo "  Grafana:    http://localhost:3001        （admin / admin）"
else
  echo "  监控没起（加 --monitor 才有 Prometheus/Grafana）"
fi

cat <<'EOF'

  下一步自检（照着跑一遍，能确认链路真的通了，而不只是"容器起来了"）：
    bash docker/verify.sh

  看日志：  docker compose logs -f mall-order
  停：      docker compose down          （只停本编排的容器/Redis，外部 MySQL/Nacos/RocketMQ 不受影响）
  清 Redis：docker compose down -v       （只删 Redis 数据卷；MySQL 数据在外部容器里，不会被清）
  要清库请直接操作外部 mysql 容器（DROP DATABASE seckill_cloud 后重新导入 database/secill_cloud.sql）
EOF
