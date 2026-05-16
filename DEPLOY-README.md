# Mall-Seckill 部署文档索引

## 📦 部署方式总览

| 部署方式 | 适用场景 | 文档 |
|---------|---------|------|
| **本地开发** | Windows 本机开发 | `INSTALL.md` |
| **VM 虚拟机** | 本地 Linux 虚拟机测试 | `deploy-vm-guide.md` |
| **阿里云 ECS** | 云服务器生产/测试环境 | `deploy-aliyun-guide.md` (本文档) |

---

## 🚀 阿里云 ECS 快速部署（5分钟）

### 1. 准备阿里云 ECS
- 规格：2核8G 或更高
- 系统：CentOS 7.9 / Ubuntu 22.04
- 带宽：5Mbps+
- 安全组：开放 8000, 8848, 8858, 22 端口

### 2. 连接服务器并安装 Docker
```bash
ssh root@YOUR_ALIYUN_IP

# CentOS
sudo yum install -y docker-ce
sudo systemctl start docker

# 安装 Docker Compose
sudo curl -L "https://github.com/docker/compose/releases/download/v2.20.0/docker-compose-linux-x86_64" -o /usr/local/bin/docker-compose
sudo chmod +x /usr/local/bin/docker-compose
```

### 3. 上传项目
```bash
# 在本地执行，上传项目到阿里云
scp -r mall-seckill root@YOUR_ALIYUN_IP:/opt/
```

### 4. 一键部署
```bash
cd /opt/mall-seckill

# 复制环境变量模板
cp .env.aliyun.example .env

# 编辑 .env 文件（可选，修改密码和内存配置）
vim .env

# 执行部署脚本
chmod +x deploy-aliyun.sh
./deploy-aliyun.sh
```

### 5. 访问服务
```
网关入口：    http://YOUR_ALIYUN_IP:8000
Nacos 控制台：http://YOUR_ALIYUN_IP:8848/nacos (nacos/nacos)
Sentinel：   http://YOUR_ALIYUN_IP:8858 (sentinel/sentinel)
```

---

## 📁 部署文件清单

### 配置文件
- `.env.aliyun.example` - 阿里云环境变量模板
- `docker-compose.yml` - 基础设施（MySQL/Redis/Nacos/RocketMQ）
- `docker-compose.full.yml` - 完整部署（基础设施+微服务）
- `docker-compose.aliyun.yml` - 阿里云优化版（支持环境变量灵活配置）
- `deploy-aliyun.sh` - 阿里云一键部署脚本

### 构建文件
- `*/Dockerfile` - 7个微服务的 Dockerfile

### Nginx 配置（可选）
- `nginx/nginx.conf` - Nginx 反向代理配置
- `nginx/html/index.html` - 默认首页

### 文档
- `deploy-vm-guide.md` - VM 虚拟机部署指南
- `deploy-aliyun-guide.md` - 阿里云 ECS 详细部署指南

---

## 🔧 常用命令速查

```bash
# 查看所有容器
docker ps

# 查看资源使用
docker stats

# 查看服务日志
docker-compose -f docker-compose.aliyun.yml logs -f

# 查看特定服务日志
docker-compose -f docker-compose.aliyun.yml logs -f seckill-order

# 重启所有服务
docker-compose -f docker-compose.aliyun.yml restart

# 停止所有服务
docker-compose -f docker-compose.aliyun.yml down

# 停止并删除数据卷（彻底清理）
docker-compose -f docker-compose.aliyun.yml down -v

# 进入容器调试
docker exec -it mall-order sh

# 查看 Nacos 服务列表
curl http://localhost:8848/nacos/v1/ns/service/list?pageNo=1&pageSize=10
```

---

## 🔒 安全建议

1. **修改默认密码**
   - MySQL: 编辑 `.env` 文件修改 `MYSQL_PASSWORD`
   - Nacos: 登录后修改默认密码

2. **安全组配置**
   - 3306(MySQL), 6379(Redis) 只允许内网访问
   - 8848(Nacos), 8858(Sentinel) 只允许你的 IP 访问
   - 8000(网关) 可开放公网访问

3. **使用 HTTPS**
   - 申请阿里云免费 SSL 证书
   - 配置 Nginx 反向代理
   - 参考 `deploy-aliyun-guide.md` HTTPS 章节

4. **定期备份**
   - MySQL 数据挂载在 `./data/mysql`
   - 定期执行：`docker exec mall-mysql mysqldump -uroot -p seckill_cloud > backup.sql`

---

## 📊 资源占用参考

| 组件 | 内存占用 | CPU占用 |
|------|---------|---------|
| MySQL | 512MB-1GB | 低 |
| Redis | 128MB | 低 |
| Nacos | 512MB-1GB | 中 |
| RocketMQ | 1-2GB | 中 |
| 网关 | 256MB | 低 |
| 业务服务 | 256-512MB/个 | 中 |
| **总计** | **6-8GB** | **2核够用** |

---

## 🆘 常见问题

### Q: 部署后无法访问？
1. 检查安全组是否开放对应端口
2. 检查 ECS 防火墙：`systemctl status firewalld`
3. 检查服务状态：`docker ps`

### Q: 内存不足？
编辑 `.env` 文件降低内存配置：
```bash
GATEWAY_MEMORY=128m
ORDER_MEMORY=256m
# 其他服务同理
```

### Q: 使用阿里云 RDS/Redis？
编辑 `.env` 文件配置外部地址：
```bash
MYSQL_HOST=rm-xxxxx.mysql.rds.aliyuncs.com
REDIS_HOST=xxxxx.redis.rds.aliyuncs.com
```

---

## 📞 技术支持

- **Dubbo 问题**：查看 `deploy-aliyun-guide.md` Dubbo 章节
- **性能优化**：参考阿里云 ARMS 监控
- **日志排查**：`docker-compose -f docker-compose.aliyun.yml logs`

---

## 🎯 生产环境建议

| 组件 | 开发/测试 | 生产环境 |
|------|----------|---------|
| **数据库** | Docker MySQL | 阿里云 RDS MySQL |
| **缓存** | Docker Redis | 阿里云 Redis |
| **消息队列** | Docker RocketMQ | 阿里云 RocketMQ |
| **注册中心** | Docker Nacos | MSE Nacos (托管) |
| **部署方式** | 单机 Docker | K8s / 多机集群 |
| **监控** | Sentinel | 阿里云 ARMS |
| **日志** | Docker logs | 阿里云 SLS |

---

**Happy Deploying! 🚀**
