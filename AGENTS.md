# AGENTS.md

This file provides guidance to Codex (Codex.ai/code) when working with code in this repository.

## Project Overview

This is a Spring Cloud microservices-based seckill (flash sale) e-commerce system. The architecture uses distributed transaction messages (RocketMQ) to ensure order-stock consistency and prevent overselling.

## Tech Stack

- Java 11
- Spring Boot 2.7.18
- Spring Cloud 2021.0.5
- Spring Cloud Alibaba 2021.0.5
- MyBatis-Plus 3.5.3.1
- MySQL 8.0.33
- Redis
- RocketMQ
- Nacos (service discovery & config; also the Dubbo registry)
- Apache Dubbo 3.2.12 (mall-side providers + inter-service RPC, interfaces in `seckill-rpc-api`)

## Microservices Architecture

```
mall-seckill/
├── seckill-common/          # Shared utilities, DTOs, exceptions
├── seckill-rpc-api/         # Dubbo interfaces + shared DTOs for RPC consumers
├── seckill-gateway/         # API Gateway (port 8025 — NOT 8000)
├── seckill-user/            # User service (port 8110)
├── seckill-product/         # Product service (port 8030)
├── seckill-order/           # Order service (port 8060)
├── seckill-stock/           # Stock service (port 8040)
├── seckill-notice/          # Notice service (port 8050)
├── seckill-cart/            # Cart service
└── seckill-vue/             # Vue 3 frontend
```

## Infrastructure Requirements

Before running services, ensure these are running:
- **Nacos**: 127.0.0.1:8848 (service discovery & config center)
- **MySQL**: localhost:3306 (database: seckill_cloud)
- **Redis**: localhost:6379
- **RocketMQ**: 127.0.0.1:9876 (name server)

> **Docker deployment reuses external infrastructure**: `docker-compose.yml` only manages Redis
> (`mall-redis`, host port 6380) plus the mall services. MySQL / Nacos / RocketMQ are the host's
> pre-existing containers (`mysql` / `nacos` / `rocketmq-namesrv` / `rocketmq-broker`).
> `docker/deploy.sh` attaches them to `mall-seckill-net` at fixed IPs `.10 / .12 / .13 / .14`
> (subnet from `.env` `MALL_NET_PREFIX`, currently `172.28.99`). The broker config lives outside
> the repo: `D:\docker\MQ\rocketmq\conf\broker.conf`, whose `brokerIP1` must match the subnet.
> See `docker/README.md`.

## Build & Run Commands

```bash
# Build entire project
mvn clean install

# Run specific service (from service directory)
mvn spring-boot:run

# Package for deployment
mvn clean package
```

## Database Setup

```bash
# Import schema and data
mysql -u root -p < secill_cloud.sql
```

Database: `seckill_cloud`
Tables: sys_user, product, stock, `order`, sys_admin, sys_notice, sys_operation_log

## Core Business Flow

### Order Creation (Distributed Transaction)

1. **Order Service** creates order with status=-1 (pending)
2. Sends RocketMQ transaction message to `stock-deduct-topic`
3. **Stock Service** consumes message:
   - Checks idempotency via order status
   - Attempts stock deduction
   - If success: calls `/order/confirm` (status=0, pending payment)
   - If fail: calls `/order/delete` (removes order)
4. **Order Task** scheduled job runs every minute:
   - Finds orders with status=0 older than 30 minutes
   - Cancels order (status=2) and returns stock

### Key Design Patterns

- **Transaction Message**: RocketMQ ensures order-stock consistency
- **Idempotency**: Stock consumer checks order status before processing
- **Optimistic Locking**: Stock table has VERSION field (currently using serial deduction)
- **Auto-fill Timestamps**: BaseEntity with MyBatisPlusMetaObjectHandler
- **Unified Response**: Result<T> wrapper for all API responses

## Common Module (seckill-common)

Shared across all services:

- **RedisUtil**: Redis operations (set, get, delete, decrement)
- **JwtUtil**: JWT token generation/parsing
- **IdUtil**: Order number generation
- **ServletUtil**: HTTP request utilities
- **Result<T>**: Unified API response (code, msg, data)
- **BaseEntity**: Auto-fill createTime/updateTime
- **RedisConstant**: Centralized Redis key management
- **ServiceException**: Business exception handling
- **GlobalExceptionHandler**: Global exception interceptor
- **dto/**: `ProductDTO`, `OrderDetailDTO`, `OrderItemDTO`, `OrderSearchDTO`, `StockDTO` — the
  payloads shared across the Dubbo boundary. Plain `@Data` POJOs
  (not records — the mall compiles at `source/target=11`). Time fields are **`String`**
  (`yyyy-MM-dd HH:mm:ss`): `BeanUtils.copyProperties` silently skips `LocalDateTime → String`
  (no exception, value stays null), so those must be set by hand.

## Service Communication

- **OpenFeign** for inter-service HTTP calls
- **Apache Dubbo** for RPC: mall services expose `@DubboService` (product/order/stock/notice/cart),
  consumers reference them via `@DubboReference`. Interfaces live in `seckill-rpc-api`, DTOs in
  `seckill-common`. Registry is Nacos, `register-mode: interface`.
- **LoadBalancer** for client-side load balancing
- Services register with Nacos for discovery
- Gateway routes by path prefix:
  - `/user/**` → seckill-user
  - `/product/**` → seckill-product
  - `/order/**` → seckill-order
  - `/stock/**` → seckill-stock

> ⚠ **Gateway port is 8025**, hardcoded in `seckill-gateway/.../application.yml:2`.
> Some older docs/scripts (`nginx.conf`, `deploy-aliyun-guide.md`, the vite `/api` proxy) still say
> 8000 — that is a known, unfixed inconsistency. Use **8025**.
>
> ⚠ The per-service ports in the tree above (user 8110 / product 8030 / order 8060 / stock 8040 /
> notice 8050) are read from each service's `application.yml` line 2. They look out of sequence
> (8060 after 8040) but they are the real values — verified 2026-09-24. Two other lists exist and
> are both wrong: `技术报告.md` §五 says 8080–8085, and the deployment guides say 8000 because
> `docker-compose.aliyun.yml` overrides the gateway with `SERVER_PORT=8000`. Never guess a port —
> read the `application.yml` of the service concerned.

## Configuration Files

Each service has:
- `bootstrap.yml`: Nacos connection config (loaded first)
- `application.yml`: Service-specific config (port, datasource, redis, etc.)

## Important Notes

- All services depend on `seckill-common` module
- Bootstrap config loading requires `spring-cloud-starter-bootstrap` dependency
- RocketMQ transaction listener in order service always returns COMMIT
- Stock deduction currently uses serial method (no version check) - optimistic locking code commented out
- Order timeout is `seckill.order.timeout-minutes` (default 30; only 1-10/20/30/60/120 are valid — RocketMQ delay levels, validated at startup) via a RocketMQ delay message: `OrderTransactionListener.sendDelayCancelMessage` sends to
  `order-delay-topic` after the order row is saved (single-item seckill AND cart orders, both via `OrderTimeoutScheduler`);
  `OrderDelayConsumer` then calls `autoCancelOrder`. The old `OrderTask` poller was removed.
- Stock DB deduction has two mutually exclusive consume strategies on `stock-deduct-topic`, chosen by
  `seckill.stock.consume-mode` in seckill-stock `application.yml` (restart to switch):
  `batch` (default) = `StockConsumer` enqueues to a Redis list and acks, a 50ms scheduler aggregates per product;
  `ack` = `StockAckConsumer`, per-message `@RocketMQMessageListener`, acks after deduct, throws to retry / `%DLQ%`.
  Both (and the cart consumer) go through `StockReservation` (`reserve` / `release`; per-order ledger mark in
  `ORDER_STOCK_SYNC_PROCESSED`: `1` deducted / `0` compensated / `R` released, guarded by a per-order lock).
  Cancelling an order calls `StockRpcService.releaseStock` FIRST and only then sets status=2.
- Database uses `status` field for order states: -1=pending, 0=unpaid, 1=paid, 2=cancelled, 3=completed

## Testing

Access services via Gateway (**port 8025**):
```
http://localhost:8025/order/create?userId=1&productId=1&num=1
http://localhost:8025/product/...
http://localhost:8025/user/...
```

Or directly via service ports (8010, 8020, 8030, 8040, 8050).
