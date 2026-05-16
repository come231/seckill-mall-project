#!/bin/bash
# VM Linux Docker Compose 部署脚本
# 适用于 CentOS/Ubuntu 虚拟机

set -e

echo "================================"
echo "  Mall-Seckill 部署脚本"
echo "================================"

# 检查命令是否存在
command_exists() {
    command -v "$1" >/dev/null 2>&1
}

# 1. 环境检查
echo "[1/5] 检查环境..."
if ! command_exists docker; then
    echo "❌ Docker 未安装，请先安装 Docker"
    echo "   CentOS: sudo yum install -y docker"
    echo "   Ubuntu: sudo apt install -y docker.io"
    exit 1
fi

if ! command_exists docker-compose; then
    echo "❌ Docker Compose 未安装，正在安装..."
    sudo curl -L "https://github.com/docker/compose/releases/download/v2.20.0/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
    sudo chmod +x /usr/local/bin/docker-compose
fi

# 2. 构建微服务
echo "[2/5] 构建微服务..."
mvn clean package -DskipTests

# 3. 启动基础设施（MySQL/Redis/Nacos/RocketMQ）
echo "[3/5] 启动基础设施..."
docker-compose -f docker-compose.yml up -d

# 等待基础设施就绪
echo "⏳ 等待基础设施启动（约 60 秒）..."
sleep 60

# 4. 启动微服务
echo "[4/5] 启动微服务..."
docker-compose -f docker-compose.full.yml up -d

# 5. 检查状态
echo "[5/5] 检查服务状态..."
docker-compose -f docker-compose.full.yml ps

echo ""
echo "================================"
echo "  部署完成！"
echo "================================"
echo ""
echo "📌 访问地址："
echo "  - 网关: http://VM_IP:8000"
echo "  - Nacos: http://VM_IP:8848/nacos (nacos/nacos)"
echo "  - Sentinel: http://VM_IP:8858 (sentinel/sentinel)"
echo ""
echo "📌 常用命令："
echo "  - 查看日志: docker-compose -f docker-compose.full.yml logs -f"
echo "  - 停止服务: docker-compose -f docker-compose.full.yml down"
echo "  - 重启服务: docker-compose -f docker-compose.full.yml restart"
echo ""
