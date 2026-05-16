# 商城秒杀系统安装教程与使用说明

## 项目简介

本项目是一个基于Spring Cloud和Vue 3的商城秒杀系统，包含以下核心功能：
- 商品展示与分类
- 限时秒杀活动
- 订单管理
- 用户管理
- 消息通知
- 管理员后台

## 技术栈

### 后端技术
- Spring Boot 2.7+
- Spring Cloud (Gateway, Nacos)
- MyBatis-Plus
- Redis
- RocketMQ
- MySQL 8.0+

### 前端技术
- Vue 3
- Element Plus
- Pinia (状态管理)
- Vue Router
- Axios
- Vite

## 安装教程

### 环境准备

1. **JDK 1.8+**
   - 下载地址：https://www.oracle.com/java/technologies/javase/javase-jdk8-downloads.html
   - 配置环境变量：`JAVA_HOME` 指向JDK安装目录

2. **Maven 3.6+**
   - 下载地址：https://maven.apache.org/download.cgi
   - 配置环境变量：`MAVEN_HOME` 指向Maven安装目录

3. **MySQL 8.0+**
   - 下载地址：https://dev.mysql.com/downloads/mysql/
   - 安装并启动MySQL服务

4. **Redis 6.0+**
   - 下载地址：https://redis.io/download
   - 安装并启动Redis服务

5. **RocketMQ 4.x+（NameServer + Broker）**
   - 下载地址：https://rocketmq.apache.org/download/
   - 启动 NameServer 与 Broker；各服务 `application.yml` 中 `rocketmq.name-server` 需指向可访问地址

6. **Node.js 16+**
   - 下载地址：https://nodejs.org/en/download/
   - 安装Node.js和npm

7. **Nacos 2.0+**
   - 下载地址：https://github.com/alibaba/nacos/releases
   - 解压并启动Nacos服务

### 数据库配置

1. **创建数据库**
   - 登录MySQL：`mysql -u root -p`
   - 创建数据库：`CREATE DATABASE seckill_cloud CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   - 切换数据库：`USE seckill_cloud;

2. **导入数据**
   - 执行数据库脚本：`source c:\Users\lenovo\Desktop\mall-seckill\database\secill_cloud.sql;

### 后端服务启动

1. **修改配置文件**
   - 进入各个微服务模块的 `src/main/resources` 目录
   - 修改 `application.yml` 和 `bootstrap.yml` 中的数据库连接、Redis、RocketMQ、Nacos 等配置

2. **编译项目**
   - 进入项目根目录：`cd c:\Users\lenovo\Desktop\mall-seckill`
   - 执行编译命令：`mvn clean install -DskipTests`

3. **启动服务（按顺序）**
   1. **Nacos服务**：进入Nacos目录，执行 `startup.cmd -m standalone`
   2. **网关服务**：进入 `seckill-gateway` 目录，执行 `mvn spring-boot:run`
   3. **用户服务**：进入 `seckill-user` 目录，执行 `mvn spring-boot:run`
   4. **商品服务**：进入 `seckill-product` 目录，执行 `mvn spring-boot:run`
   5. **库存服务**：进入 `seckill-stock` 目录，执行 `mvn spring-boot:run`
   6. **订单服务**：进入 `seckill-order` 目录，执行 `mvn spring-boot:run`
   7. **通知服务**：进入 `seckill-notice` 目录，执行 `mvn spring-boot:run`

### 前端项目启动

1. **安装依赖**
   - 进入前端目录：`cd c:\Users\lenovo\Desktop\mall-seckill\seckill-vue`
   - 执行命令：`npm install`

2. **启动开发服务**
   - 执行命令：`npm run dev`
   - 访问地址：http://localhost:3003

3. **构建生产版本**
   - 执行命令：`npm run build`
   - 构建产物位于 `dist` 目录

## 使用说明

### 系统功能

1. **前台功能**
   - 首页商品展示
   - 商品分类浏览
   - 销量排行榜
   - 限时秒杀活动
   - 商品详情查看
   - 购物车管理
   - 订单创建与管理
   - 消息通知
   - 用户登录/注册

2. **后台功能**
   - 商品管理
   - 分类管理
   - 订单管理
   - 用户管理
   - 通知管理
   - 系统设置

### 测试账号

1. **用户账号**
   - 用户名：user001
   - 密码：123456

2. **管理员账号**
   - 用户名：admin
   - 密码：123456

### 主要操作流程

1. **用户注册/登录**
   - 访问登录页面：http://localhost:3003/login
   - 输入账号密码登录
   - 新用户可点击注册按钮创建账号

2. **浏览商品**
   - 首页查看推荐商品
   - 点击分类标签筛选商品
   - 查看销量排行榜

3. **秒杀活动**
   - 首页查看秒杀活动商品
   - 点击商品进入详情页
   - 在秒杀时间内点击"立即秒杀"按钮

4. **购买商品**
   - 进入商品详情页
   - 点击"立即购买"按钮
   - 确认订单信息
   - 完成支付

5. **查看订单**
   - 点击顶部导航栏"我的订单"
   - 查看订单列表和详情

6. **查看消息**
   - 点击顶部导航栏"消息通知"
   - 查看系统通知和个人消息
   - 点击消息查看详情

7. **后台管理**
   - 访问后台登录页面：http://localhost:3003/admin/login
   - 输入管理员账号密码登录
   - 进入管理控制台进行各项操作

### 常见问题处理

1. **401错误**
   - 原因：JWT令牌过期或无效
   - 解决：重新登录获取新令牌

2. **商品不显示**
   - 原因：商品服务未启动或数据库连接失败
   - 解决：检查商品服务状态和数据库连接

3. **秒杀失败**
   - 原因：库存不足或秒杀时间未到
   - 解决：确认秒杀时间和库存状态

4. **订单创建失败**
   - 原因：库存不足或系统繁忙
   - 解决：稍后重试或选择其他商品

5. **消息通知不更新**
   - 原因：通知服务未启动或 RocketMQ（NameServer/Broker）不可用
   - 解决：检查通知服务状态与 `rocketmq.name-server` 配置

### 项目结构

```
mall-seckill/
├── database/           # 数据库脚本
├── seckill-common/     # 公共模块
├── seckill-gateway/    # 网关服务
├── seckill-user/       # 用户服务
├── seckill-product/    # 商品服务
├── seckill-stock/      # 库存服务
├── seckill-order/      # 订单服务
├── seckill-notice/     # 通知服务
├── seckill-vue/        # 前端项目
└── nginx-1.26.3/       # Nginx服务器（可选）
```

## 注意事项

1. **环境配置**
   - 确保所有依赖服务（MySQL、Redis、RocketMQ、Nacos）都已启动
   - 确保配置文件中的连接信息正确

2. **端口占用**
   - 网关服务默认端口：8000
   - 前端服务默认端口：3003
   - 确保这些端口未被其他服务占用

3. **数据安全**
   - 生产环境中请修改默认密码
   - 配置JWT密钥和其他敏感信息

4. **性能优化**
   - 生产环境中建议使用连接池和缓存
   - 配置合适的线程池大小

5. **日志管理**
   - 查看各服务的日志文件以排查问题
   - 生产环境中建议配置日志收集系统

## 联系方式

如有问题或建议，请联系项目维护者。

---

**版本：1.0.0**
**更新时间：2026-03-30**