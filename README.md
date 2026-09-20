

# 秒杀商城系统 (Seckill Mall Project)

基于 Spring Cloud 和 Vue 3 的高并发秒杀商城系统，支持商品展示、限时秒杀、订单管理、用户管理、消息通知等功能。

## 🎯 项目简介

本项目是一个完整的分布式电商秒杀系统，采用微服务架构设计，能够处理高并发场景下的秒杀请求。系统包含前台用户界面和后台管理界面，提供完整的购物流程体验。

## 🏗️ 系统架构

```
┌─────────────────────────────────────────────────────────────────┐
│                        前端 (Vue 3)                              │
│    Element Plus + Vue Router + Pinia + Axios + Vite             │
└─────────────────────────────────┬───────────────────────────────┘
                                  │ HTTP/REST API
┌─────────────────────────────────▼───────────────────────────────┐
│                      API 网关 (Gateway)                          │
│         Spring Cloud Gateway + Sentinel + JWT                   │
└─────────────────────────────────┬───────────────────────────────┘
                                  │
        ┌───────────┬─────────────┼─────────────┬───────────┐
        ▼           ▼             ▼             ▼           ▼
   ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌─────────┐ ┌─────────┐
   │ 用户服务 │ │商品服务  │ │ 订单服务 │ │ 库存服务 │ │通知服务  │
   │seckill- │ │seckill- │ │seckill- │ │seckill- │ │seckill- │
   │  user   │ │product  │ │  order  │ │  stock  │ │ notice  │
   └─────────┘ └─────────┘ └─────────┘ └─────────┘ └─────────┘
        │           │             │             │           │
        └───────────┴─────────────┼─────────────┴───────────┘
                                  │
                    ┌─────────────┼─────────────┐
                    ▼             ▼             ▼
               ┌────────┐    ┌────────┐   ┌────────┐
               │ MySQL  │    │ Redis  │   │RocketMQ│
               │ 8.0+   │    │        │   │        │
               └────────┘    └────────┘   └────────┘
```

## ✨ 核心功能

### 前台功能
- **商品展示**: 首页推荐、分类浏览、商品搜索、详情查看
- **限时秒杀**: 倒计时秒杀、库存限制、价格优惠
- **购物车**: 商品添加、数量修改、全选结算、购物车合并
- **订单管理**: 下单、支付、取消、确认收货、订单查询
- **用户中心**: 个人信息管理、订单历史、密码修改
- **消息通知**: 系统通知、订单状态变更提醒

### 后台管理
- **商品管理**: 商品上架/下架、信息编辑、库存管理
- **分类管理**: 商品分类增删改
- **订单管理**: 订单列表、发货操作、订单统计
- **用户管理**: 用户列表、状态管理
- **通知管理**: 系统公告发布
- **库存管理**: 库存监控、预警设置

## 🛠️ 技术栈

### 后端技术
| 技术 | 版本 | 用途 |
|------|------|------|
| Spring Boot | 2.7+ | 基础框架 |
| Spring Cloud | 2021+ | 微服务治理 |
| Spring Cloud Gateway | - | API 网关 |
| Nacos | 2.x | 服务发现与配置 |
| MyBatis-Plus | 3.5+ | ORM 框架 |
| Redis | 6.x+ | 缓存与分布式锁 |
| RocketMQ | 4.9+ | 消息队列 |
| MySQL | 8.0+ | 主数据库 |
| Dubbo | 3.x | RPC 框架 |
| Redisson | - | 分布式锁 |

### 前端技术
| 技术 | 版本 | 用途 |
|------|------|------|
| Vue | 3.x | 核心框架 |
| Element Plus | 2.x | UI 组件库 |
| Pinia | 2.x | 状态管理 |
| Vue Router | 4.x | 路由管理 |
| Axios | 1.x | HTTP 客户端 |
| Vite | 4.x | 构建工具 |

## 📦 项目结构

```
seckill-mall-project/
├── ai-customer-service/          # AI 智能客服服务
├── database/                     # 数据库脚本
├── deploy-aliyun.sh              # 阿里云部署脚本
├── deploy.sh                     # 通用部署脚本
├── docker-compose.aliyun.yml     # 阿里云 Docker Compose
├── nginx-1.26.3/                 # Nginx 前端服务
├── seckill-cart/                 # 购物车服务
├── seckill-common/               # 公共模块
├── seckill-gateway/              # API 网关
├── seckill-notice/               # 消息通知服务
├── seckill-order/                # 订单服务
├── seckill-product/              # 商品服务
├── seckill-stock/                # 库存服务
├── seckill-user/                 # 用户服务 (代码库中未显示)
├── INSTALL.md                    # 安装教程
├── DEPLOY-README.md              # 部署文档
├── deploy-aliyun-guide.md        # 阿里云部署指南
└── deploy-vm-guide.md            # VM 部署指南
```

## 🚀 快速开始

### 环境要求

| 组件 | 最低要求 | 推荐配置 |
|------|----------|----------|
| JDK | 11 | 17 |
| Node.js | 16 | 18 |
| MySQL | 8.0 | 8.0+ |
| Redis | 6.0 | 6.2+ |
| RocketMQ | 4.9 | 4.9+ |
| Docker | 20.x | 24.x |

### 数据库配置

1. 创建数据库：
```sql
CREATE DATABASE seckill_mall DEFAULT CHARACTER SET utf8mb4;
```

2. 导入初始化脚本：
```bash
mysql -u root -p seckill_mall < database/seckill_cloud.sql
```

### 后端服务启动

```bash
# 1. 编译项目
mvn clean install -DskipTests

# 2. 启动基础设施 (MySQL, Redis, Nacos, RocketMQ)
docker-compose up -d mysql redis nacos rocketmq

# 3. 启动各微服务 (按顺序)
cd seckill-gateway && mvn spring-boot:run
cd seckill-user && mvn spring-boot:run
cd seckill-product && mvn spring-boot:run
cd seckill-stock && mvn spring-boot:run
cd seckill-order && mvn spring-boot:run
cd seckill-cart && mvn spring-boot:run
cd seckill-notice && mvn spring-boot:run
```

### 前端项目启动

```bash
# 安装依赖
cd nginx-1.26.3/html
npm install

# 启动开发服务器
npm run dev

# 构建生产版本
npm run build
```

### 使用 Docker 部署

```bash
# 方式一：快速部署
./deploy.sh

# 方式二：阿里云部署
./deploy-aliyun.sh
```

## 📖 使用说明

### 测试账号

| 角色 | 用户名 | 密码 |
|------|--------|------|
| 普通用户 | user001 | 123456 |
| 管理员 | admin | 123456 |

### 主要操作流程

1. **用户注册/登录** → 访问 `/login` 或 `/register`
2. **浏览商品** → 首页展示推荐商品，点击查看详情
3. **加入购物车** → 商品详情页点击"加入购物车"
4. **提交订单** → 购物车页面点击"去结算"
5. **支付订单** → 订单列表点击"支付"
6. **查看物流** → 订单详情查看物流信息

## 🔧 配置说明

### 核心配置项

```yaml
# application.yml 主要配置
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/seckill_mall
    driver-class-name: com.mysql.cj.jdbc.Driver
  redis:
    host: localhost
    port: 6379

rocketmq:
  name-server: localhost:9876
  producer:
    group: seckill-producer-group

# 网关配置
gateway:
  routes:
    - id: order-service
      uri: lb://seckill-order
      predicates:
        - Path=/order/**
```

### Docker 环境变量

| 变量 | 说明 | 默认值 |
|------|------|--------|
| MYSQL_ROOT_PASSWORD | MySQL root 密码 | root |
| MYSQL_DATABASE | 数据库名 | seckill_mall |
| REDIS_PASSWORD | Redis 密码 | - |
| NACOS_PASSWORD | Nacos 密码 | nacos |

## 🔐 安全特性

- **JWT 认证**: 采用 JWT 进行用户身份验证
- **接口限流**: 基于 Sentinel 的流量控制
- **分布式锁**: 使用 Redisson 实现分布式锁
- **幂等设计**: 订单创建的幂等性保证
- **消息队列**: RocketMQ 实现异步解耦

## 📊 性能优化

- **多级缓存**: 本地缓存 + Redis 分布式缓存
- **库存预热**: 秒杀库存提前加载到 Redis
- **Lua 脚本**: 原子性库存扣减
- **消息队列**: 异步订单处理
- **连接池**: 数据库连接池优化

## 🐛 常见问题

### Q: 秒杀接口返回"库存不足"但实际有库存？
A: 可能的原因：
1. 缓存与数据库不一致，请检查同步机制
2. 并发过高导致超卖，请确保使用 Lua 脚本原子操作

### Q: 订单创建失败但扣减了库存？
A: 系统使用 RocketMQ 事务消息保证最终一致性，请检查：
1. RocketMQ 服务是否正常运行
2. 本地事务执行是否抛出异常
3. 检查订单服务日志

### Q: 前端页面无法加载？
A: 请检查：
1. Nginx 服务是否启动
2. API 网关是否正常运行
3. 浏览器控制台查看具体错误信息

## 📄 许可证

本项目基于 [MIT License](LICENSE) 开源。

## 🤝 贡献指南

1. Fork 本仓库
2. 创建新分支：`git checkout -b feature/xxx`
3. 提交更改：`git commit -m 'Add xxx feature'`
4. 推送分支：`git push origin feature/xxx`
5. 创建 Pull Request

## 📞 技术支持

- 项目地址: https://gitee.com/wsnkl/seckill-mall-project
- 文档: 查看 `INSTALL.md` 和 `DEPLOY-README.md`
- 阿里云部署: 查看 `deploy-aliyun-guide.md`

---

**感谢您的关注和支持！** ⭐