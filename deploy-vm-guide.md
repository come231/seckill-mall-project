# VM 虚拟机 Docker Compose 部署指南

## 一、准备工作

### 1. 虚拟机要求
- **系统**: CentOS 7/8 或 Ubuntu 20.04/22.04
- **内存**: 至少 **8GB**（所有服务约占用 6-7GB）
- **磁盘**: 至少 **50GB** 空闲空间
- **网络**: 能够访问外网（下载 Docker 镜像）

### 2. 安装基础软件

**CentOS:**
```bash
# 安装 Docker
sudo yum install -y yum-utils
sudo yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
sudo yum install -y docker-ce docker-ce-cli containerd.io
sudo systemctl start docker
sudo systemctl enable docker

# 安装 Docker Compose
sudo curl -L "https://github.com/docker/compose/releases/download/v2.20.0/docker-compose-linux-x86_64" -o /usr/local/bin/docker-compose
sudo chmod +x /usr/local/bin/docker-compose

# 安装 Maven
sudo yum install -y maven

# 安装 Git（可选）
sudo yum install -y git
```

**Ubuntu:**
```bash
# 安装 Docker
sudo apt update
sudo apt install -y docker.io
sudo systemctl start docker
sudo systemctl enable docker

# 安装 Docker Compose
sudo apt install -y docker-compose

# 安装 Maven
sudo apt install -y maven
```

### 3. 配置 Docker 镜像加速

```bash
sudo tee /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io",
    "https://docker.1panel.live",
    "https://hub.rat.dev"
  ]
}
EOF

sudo systemctl restart docker
```

---

## 二、项目部署

### 1. 上传项目到 VM

**方式 A：直接上传**
```bash
# 在 Windows 使用 scp 或 WinSCP 上传
scp -r mall-seckill/ user@vm-ip:/home/user/
```

**方式 B：Git 克隆**
```bash
cd /opt
git clone https://github.com/your-repo/mall-seckill.git
cd mall-seckill
```

### 2. 构建并部署

```bash
cd /path/to/mall-seckill

# 给脚本执行权限
chmod +x deploy.sh

# 执行部署脚本
./deploy.sh
```

或者手动分步执行：

```bash
# 1. 构建项目
mvn clean package -DskipTests

# 2. 启动基础设施（MySQL/Redis/Nacos/RocketMQ）
docker-compose -f docker-compose.yml up -d

# 等待 60 秒让基础设施就绪
sleep 60

# 3. 启动所有微服务
docker-compose -f docker-compose.full.yml up -d

# 4. 查看状态
docker-compose -f docker-compose.full.yml ps
```

---

## 三、验证部署

### 1. 检查服务状态
```bash
# 查看所有容器
docker ps

# 查看日志
docker-compose -f docker-compose.full.yml logs -f

# 只看某个服务
docker-compose -f docker-compose.full.yml logs -f seckill-order
```

### 2. 访问控制台

| 服务 | 地址 | 账号/密码 |
|------|------|----------|
| Nacos | http://VM_IP:8848/nacos | nacos/nacos |
| 网关 | http://VM_IP:8000 | - |
| 订单服务 | http://VM_IP:8060 | - |

### 3. 测试接口

```bash
# 测试网关
curl http://VM_IP:8000/product/list

# 测试订单创建
curl "http://VM_IP:8000/order/create?userId=1&productId=1&num=1"
```

---

## 四、常见问题

### Q1: 内存不足导致容器崩溃
**解决**: 增加 VM 内存到 8GB 以上，或修改 `docker-compose.full.yml` 中的 JVM 参数：
```yaml
environment:
  - JAVA_OPTS=-server -Xms128m -Xmx128m  # 降低内存
```

### Q2: Nacos 启动失败
**解决**: 检查 MySQL 是否先启动，Nacos 依赖 MySQL
```bash
# 重启 Nacos
docker-compose restart nacos
```

### Q3: Dubbo 连接超时
**解决**: 确保容器在同一网络，检查 Nacos 中 Dubbo 服务注册情况
```bash
# 进入容器检查
docker exec -it mall-order sh
# 查看 Nacos 服务列表
curl http://nacos:8848/nacos/v1/ns/service/list?pageNo=1&pageSize=10
```

### Q4: 端口冲突
**解决**: 修改 `docker-compose.full.yml` 中的端口映射
```yaml
ports:
  - "18060:8060"  # 主机 18060 映射到容器 8060
```

---

## 五、日常维护

```bash
# 查看资源占用
docker stats

# 重启所有服务
docker-compose -f docker-compose.full.yml restart

# 停止所有服务
docker-compose -f docker-compose.full.yml down

# 删除数据卷（彻底清理）
docker-compose -f docker-compose.full.yml down -v

# 查看服务日志
docker-compose -f docker-compose.full.yml logs -f [service-name]
```

---

## 六、网络配置说明

VM 中使用 **Docker Bridge 网络**，所有容器在同一虚拟网络 `mall-network` 中：
- 容器间通过 **服务名** 通信（如 `nacos`, `mysql`, `redis`）
- 外部访问通过 **VM IP + 映射端口**
- Dubbo 服务注册到 Nacos 时使用容器名作为 host

如果需要外部机器访问，确保：
1. VM 网络模式为 **桥接模式**（非 NAT）
2. 防火墙放行对应端口
3. 或配置端口映射到宿主机
