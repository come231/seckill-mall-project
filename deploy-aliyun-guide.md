# 阿里云 ECS 部署指南

## 一、阿里云环境准备

### 1. 购买/配置 ECS 实例

**推荐配置：**
| 配置项 | 开发测试 | 生产环境 |
|--------|---------|---------|
| **实例规格** | 2核8G (ecs.c7.large) | 4核16G (ecs.c7.xlarge) |
| **操作系统** | CentOS 7.9 / Ubuntu 22.04 | CentOS 7.9 / Ubuntu 22.04 |
| **系统盘** | 100GB SSD | 200GB SSD |
| **数据盘** | 可选 | 500GB+ ESSD |
| **带宽** | 5Mbps 按流量 | 10Mbps+ 固定带宽 |
| **公网 IP** | 需要 | 需要 + 弹性 IP |

### 2. 配置安全组（重要）

登录阿里云控制台 → ECS → 安全组 → 配置规则，添加以下**入方向**规则：

| 端口 | 协议 | 授权对象 | 说明 |
|------|------|---------|------|
| 22 | TCP | 你的 IP/0.0.0.0/0 | SSH 远程连接 |
| 80 | TCP | 0.0.0.0/0 | HTTP 访问 |
| 443 | TCP | 0.0.0.0/0 | HTTPS 访问（可选） |
| 8000 | TCP | 0.0.0.0/0 | API 网关 |
| 8848 | TCP | 你的 IP | Nacos 控制台（限制访问） |
| 8858 | TCP | 你的 IP | Sentinel 控制台 |
| 3306 | TCP | 内网/你的 IP | MySQL（不建议开放公网） |
| 6379 | TCP | 内网/你的 IP | Redis（不建议开放公网） |
| 9876 | TCP | 内网 | RocketMQ NameServer |

⚠️ **安全建议**：
- 数据库端口（3306/6379）只开放给内网或指定 IP
- Nacos/Sentinel 控制台限制只有你的 IP 能访问
- 生产环境使用 VPN/堡垒机管理后台服务

---

## 二、连接阿里云 ECS

### 1. 获取连接信息
- 公网 IP：`xx.xx.xx.xx`
- 用户名：`root`（CentOS）或 `ubuntu`（Ubuntu）
- 密码或密钥对

### 2. SSH 连接

```bash
# 密码方式
ssh root@xx.xx.xx.xx

# 密钥方式（推荐）
chmod 600 your-key.pem
ssh -i your-key.pem root@xx.xx.xx.xx
```

### 3. Windows 用户
使用 **PuTTY** 或 **MobaXterm** 或 **Terminal（Windows 11）**

---

## 三、安装 Docker 环境

### CentOS 7/8

```bash
# 更新系统
sudo yum update -y

# 安装 Docker
sudo yum install -y yum-utils
sudo yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
sudo yum install -y docker-ce docker-ce-cli containerd.io

# 启动 Docker
sudo systemctl start docker
sudo systemctl enable docker

# 验证
docker --version
```

### Ubuntu 20.04/22.04

```bash
# 更新系统
sudo apt update && sudo apt upgrade -y

# 安装 Docker
sudo apt install -y docker.io
sudo systemctl start docker
sudo systemctl enable docker

# 验证
docker --version
```

### 配置 Docker 镜像加速（阿里云专属）

**获取阿里云镜像加速器地址：**
1. 登录阿里云控制台
2. 搜索 "容器镜像服务 ACR"
3. 左侧菜单 "镜像工具" → "镜像加速器"
4. 复制专属加速器地址（如 `https://xxxxx.mirror.aliyuncs.com`）

```bash
# 配置镜像加速
sudo tee /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://xxxxx.mirror.aliyuncs.com",
    "https://docker.m.daocloud.io",
    "https://docker.1panel.live"
  ],
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "100m",
    "max-file": "3"
  }
}
EOF

# 重启 Docker
sudo systemctl daemon-reload
sudo systemctl restart docker
```

### 安装 Docker Compose

```bash
# 安装 Docker Compose
sudo curl -L "https://github.com/docker/compose/releases/download/v2.20.0/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose

# 添加执行权限
sudo chmod +x /usr/local/bin/docker-compose

# 创建软链接
sudo ln -s /usr/local/bin/docker-compose /usr/bin/docker-compose

# 验证
docker-compose --version
```

---

## 四、部署项目

### 1. 上传项目文件

**方式 A：scp 命令上传**

```bash
# 在本地 Windows PowerShell 或 CMD 执行
# 打包项目
cd C:\Users\lenovo\Desktop\mall-seckill
mvn clean package -DskipTests

# 上传到阿里云 ECS（将 xx.xx.xx.xx 替换为你的公网 IP）
scp -r . root@xx.xx.xx.xx:/opt/mall-seckill
```

**方式 B：使用 FileZilla 或 WinSCP**
- 主机：`xx.xx.xx.xx`
- 协议：SFTP
- 用户名：`root`
- 密码或密钥文件

**方式 C：Git 克隆**

```bash
# 在 ECS 上执行
sudo yum install -y git  # CentOS
sudo apt install -y git   # Ubuntu

cd /opt
sudo git clone https://github.com/your-repo/mall-seckill.git
sudo chown -R $USER:$USER mall-seckill
```

### 2. 启动部署

```bash
cd /opt/mall-seckill

# 如果没有构建，先构建
mvn clean package -DskipTests

# 启动基础设施（MySQL/Redis/Nacos/RocketMQ）
docker-compose -f docker-compose.yml up -d

# 等待基础设施启动（约 60-90 秒）
sleep 90

# 查看基础设施状态
docker-compose -f docker-compose.yml ps

# 启动所有微服务
docker-compose -f docker-compose.full.yml up -d

# 查看所有服务状态
docker-compose -f docker-compose.full.yml ps
```

---

## 五、阿里云特有配置

### 1. 使用阿里云 RDS（可选，生产推荐）

如果使用阿里云 RDS 替代自建 MySQL，修改 `docker-compose.full.yml`：

```yaml
# 删除或注释掉 mysql 服务
# 修改各微服务环境变量
environment:
  - SPRING_DATASOURCE_URL=jdbc:mysql://rm-xxxxx.mysql.rds.aliyuncs.com:3306/seckill_cloud?useUnicode=true&characterEncoding=utf-8
  - SPRING_DATASOURCE_USERNAME=your_rds_user
  - SPRING_DATASOURCE_PASSWORD=your_rds_password
```

### 2. 使用阿里云 Redis（可选）

```yaml
environment:
  - SPRING_REDIS_HOST=xxxxx.redis.rds.aliyuncs.com
  - SPRING_REDIS_PORT=6379
  - SPRING_REDIS_PASSWORD=your_redis_password
```

### 3. 数据持久化到云盘

```bash
# 查看数据盘
lsblk

# 格式化（首次）
sudo mkfs.ext4 /dev/vdb

# 挂载
sudo mkdir -p /data
sudo mount /dev/vdb /data

# 配置开机自动挂载
echo '/dev/vdb /data ext4 defaults 0 0' | sudo tee -a /etc/fstab

# 修改 docker-compose 数据卷路径
# 编辑 docker-compose.yml，将 volumes 指向 /data
volumes:
  mysql-data:
    driver: local
    driver_opts:
      type: none
      o: bind
      device: /data/mysql
```

---

## 六、域名和 HTTPS（可选）

### 1. 配置域名解析

在阿里云域名控制台添加 A 记录：
- 主机记录：`api`（或 `@`）
- 记录值：你的 ECS 公网 IP
- 访问地址：`http://api.yourdomain.com:8000`

### 2. 使用 Nginx 反向代理 + HTTPS

创建 `nginx.conf`：

```nginx
server {
    listen 80;
    server_name api.yourdomain.com;
    
    # 重定向到 HTTPS
    return 301 https://$server_name$request_uri;
}

server {
    listen 443 ssl;
    server_name api.yourdomain.com;
    
    # SSL 证书（使用阿里云免费证书或 Let's Encrypt）
    ssl_certificate /etc/nginx/ssl/yourdomain.crt;
    ssl_certificate_key /etc/nginx/ssl/yourdomain.key;
    
    location / {
        proxy_pass http://localhost:8000;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}
```

### 3. 申请阿里云免费 SSL 证书

1. 登录阿里云控制台 → SSL 证书
2. 购买免费证书（每年 20 个）
3. 域名验证（DNS 或文件验证）
4. 下载 Nginx 格式证书
5. 上传到 ECS `/etc/nginx/ssl/`

---

## 七、监控和运维

### 1. 安装阿里云云监控插件（可选）

```bash
# 在阿里云控制台安装云监控插件
# 或使用阿里云 Prometheus 监控
```

### 2. 配置日志收集

```bash
# 查看 Docker 日志
docker-compose -f docker-compose.full.yml logs -f --tail=100

# 导出日志到文件
docker-compose -f docker-compose.full.yml logs > /data/logs/mall-$(date +%Y%m%d).log 2>&1

# 配置日志轮转
sudo tee /etc/logrotate.d/mall-seckill <<EOF
/data/logs/*.log {
    daily
    rotate 30
    compress
    delaycompress
    missingok
    notifempty
    create 0644 root root
}
EOF
```

### 3. 设置系统定时任务

```bash
# 编辑 crontab
crontab -e

# 添加定时任务
# 每天凌晨 2 点备份数据库
0 2 * * * docker exec mall-mysqldump -uroot -proot seckill_cloud > /data/backup/db-$(date +\%Y\%m\%d).sql

# 每周清理旧日志
0 3 * * 0 find /data/logs -name "*.log" -mtime +7 -delete

# 每分钟检查服务健康
*/1 * * * * cd /opt/mall-seckill && docker-compose -f docker-compose.full.yml ps | grep -q "Up" || docker-compose -f docker-compose.full.yml restart
```

---

## 八、常见问题

### Q1: 安全组配置后仍无法访问
```bash
# 检查 ECS 防火墙
sudo systemctl status firewalld  # CentOS
sudo ufw status                 # Ubuntu

# 关闭防火墙（仅测试环境）
sudo systemctl stop firewalld
sudo systemctl disable firewalld
```

### Q2: 公网 IP 访问不通
- 检查 ECS 是否有公网 IP（经典网络或 VPC）
- 检查安全组规则是否生效
- 检查服务是否真的启动：`docker ps`

### Q3: 带宽不足/访问慢
- 升级 ECS 带宽
- 开启 CDN 加速（静态资源）
- 使用 OSS 存储图片等静态资源

### Q4: 费用优化
- 使用抢占式实例（开发测试）
- 定时任务自动启停 ECS（非工作时间关机）
- 使用 Serverless Kubernetes（ASK）替代 ECS

---

## 九、生产环境建议

| 组件 | 建议方案 |
|------|---------|
| **数据库** | 阿里云 RDS MySQL（主从版） |
| **缓存** | 阿里云 Redis（主从或集群） |
| **消息队列** | 阿里云 RocketMQ（托管版） |
| **注册中心** | 自建 Nacos 集群 或 MSE Nacos |
| **网关** | SLB + 多台 ECS + Nginx |
| **监控** | 阿里云 ARMS + 云监控 |
| **日志** | 阿里云 SLS 日志服务 |
| **安全** | WAF + 安骑士 + 定期快照 |

---

## 十、快速命令速查

```bash
# 查看所有容器
docker ps -a

# 查看资源使用
docker stats

# 重启所有服务
docker-compose -f docker-compose.full.yml restart

# 停止所有服务
docker-compose -f docker-compose.full.yml down

# 查看某服务日志
docker-compose -f docker-compose.full.yml logs -f seckill-order

# 进入容器调试
docker exec -it mall-order sh

# 查看网络
docker network ls
docker network inspect mall-seckill_mall-network

# 清理无用资源
docker system prune -a
```

---

**阿里云客服支持：**
- 工单系统：https://workorder.console.aliyun.com/
- 电话：95187
- 钉钉群：阿里云开发者社区
