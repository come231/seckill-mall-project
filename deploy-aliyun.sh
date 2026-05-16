#!/bin/bash
# 阿里云 ECS 一键部署脚本
# 使用方法：
# 1. 复制 .env.aliyun.example 为 .env 并修改配置
# 2. chmod +x deploy-aliyun.sh
# 3. ./deploy-aliyun.sh

set -e

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# 脚本目录
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo -e "${GREEN}============================================${NC}"
echo -e "${GREEN}   Mall-Seckill 阿里云 ECS 部署脚本${NC}"
echo -e "${GREEN}============================================${NC}"
echo ""

# 检查 .env 文件
if [ ! -f .env ]; then
    echo -e "${YELLOW}⚠️  .env 文件不存在，从示例文件创建...${NC}"
    cp .env.aliyun.example .env
    echo -e "${YELLOW}请编辑 .env 文件修改配置后再运行此脚本${NC}"
    exit 1
fi

# 加载环境变量
export $(grep -v '^#' .env | xargs)

# 创建数据目录
echo -e "${GREEN}[1/7] 创建数据目录...${NC}"
mkdir -p ${DATA_PATH:-./data}/{mysql,redis,nacos,rocketmq-nameserver,rocketmq-broker,logs}

# 检查 Docker 和 Docker Compose
echo -e "${GREEN}[2/7] 检查 Docker 环境...${NC}"
if ! command -v docker &> /dev/null; then
    echo -e "${RED}❌ Docker 未安装${NC}"
    echo "请先安装 Docker："
    echo "  CentOS: sudo yum install -y docker-ce"
    echo "  Ubuntu: sudo apt install -y docker.io"
    exit 1
fi

if ! command -v docker-compose &> /dev/null; then
    echo -e "${RED}❌ Docker Compose 未安装${NC}"
    echo "正在安装 Docker Compose..."
    sudo curl -L "https://github.com/docker/compose/releases/download/v2.20.0/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
    sudo chmod +x /usr/local/bin/docker-compose
fi

echo -e "${GREEN}✓ Docker 版本：$(docker --version)${NC}"
echo -e "${GREEN}✓ Docker Compose 版本：$(docker-compose --version)${NC}"

# 构建项目
echo -e "${GREEN}[3/7] 构建 Maven 项目...${NC}"
if command -v mvn &> /dev/null; then
    mvn clean package -DskipTests -q
    echo -e "${GREEN}✓ 构建完成${NC}"
else
    echo -e "${YELLOW}⚠️ 未找到 Maven，跳过构建（假设已构建好）${NC}"
fi

# 检查 jar 文件是否存在
echo -e "${GREEN}[4/7] 检查构建产物...${NC}"
services=("seckill-gateway" "seckill-user" "seckill-product" "seckill-order" "seckill-stock" "seckill-cart" "seckill-notice")
missing_jar=false
for service in "${services[@]}"; do
    if [ ! -f "$service/target/$service-*.jar" ]; then
        echo -e "${RED}❌ $service/target/$service-*.jar 不存在${NC}"
        missing_jar=true
    fi
done

if [ "$missing_jar" = true ]; then
    echo -e "${RED}请先执行 mvn clean package -DskipTests 构建项目${NC}"
    exit 1
fi
echo -e "${GREEN}✓ 所有服务 jar 文件已就绪${NC}"

# 启动基础设施
echo -e "${GREEN}[5/7] 启动基础设施（MySQL/Redis/Nacos/RocketMQ）...${NC}"
docker-compose -f docker-compose.yml up -d

# 等待基础设施就绪
echo -e "${YELLOW}⏳ 等待基础设施启动（约 60-90 秒）...${NC}"
echo "检查 MySQL 健康状态..."
for i in {1..30}; do
    if docker-compose -f docker-compose.yml ps | grep -q "mysql.*healthy"; then
        echo -e "${GREEN}✓ MySQL 已就绪${NC}"
        break
    fi
    echo -n "."
    sleep 3
done

# 启动所有服务
echo -e "${GREEN}[6/7] 启动微服务...${NC}"
docker-compose -f docker-compose.aliyun.yml --env-file .env up -d

# 等待服务启动
echo -e "${YELLOW}⏳ 等待微服务启动（约 30-60 秒）...${NC}"
sleep 30

# 检查服务状态
echo -e "${GREEN}[7/7] 检查服务状态...${NC}"
echo ""
docker-compose -f docker-compose.aliyun.yml ps

echo ""
echo -e "${GREEN}============================================${NC}"
echo -e "${GREEN}   🎉 部署完成！${NC}"
echo -e "${GREEN}============================================${NC}"
echo ""

# 获取公网 IP
PUBLIC_IP=$(curl -s http://ipv4.icanhazip.com 2>/dev/null || echo "YOUR_SERVER_IP")

echo -e "📌 ${YELLOW}访问地址：${NC}"
echo ""
echo "  网关入口：     http://${PUBLIC_IP}:8000"
echo "  Nacos 控制台： http://${PUBLIC_IP}:8848/nacos"
echo "                 用户名/密码：nacos/nacos"
echo "  Sentinel：     http://${PUBLIC_IP}:8858"
echo "                 用户名/密码：sentinel/sentinel"
echo ""
echo -e "📌 ${YELLOW}服务端口：${NC}"
echo "  网关: 8000, 用户: 8010, 商品: 8030, 订单: 8060"
echo "  库存: 8040, 通知: 8050, 购物车: 8070"
echo ""
echo -e "📌 ${YELLOW}常用命令：${NC}"
echo "  查看日志：     docker-compose -f docker-compose.aliyun.yml logs -f"
echo "  查看状态：     docker-compose -f docker-compose.aliyun.yml ps"
echo "  重启服务：     docker-compose -f docker-compose.aliyun.yml restart"
echo "  停止服务：     docker-compose -f docker-compose.aliyun.yml down"
echo "  进入容器：     docker exec -it mall-order sh"
echo ""
echo -e "⚠️  ${YELLOW}安全提醒：${NC}"
echo "  1. 生产环境请修改默认密码（MySQL/Nacos）"
echo "  2. 建议配置阿里云安全组，限制 8848/8858 等管理端口只允许特定 IP 访问"
echo "  3. 数据库和缓存端口不建议开放公网"
echo ""

# 检查阿里云环境提示
if curl -s http://100.100.100.200/latest/meta-data/instance-id &>/dev/null; then
    echo -e "${GREEN}✓ 检测到阿里云 ECS 环境${NC}"
    echo "建议配置："
    echo "  - 使用阿里云镜像加速器加速拉取"
    echo "  - 数据目录挂载到云盘而非系统盘"
    echo "  - 配置阿里云云监控和日志服务"
fi
