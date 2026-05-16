# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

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
- Nacos (service discovery & config)

## Microservices Architecture

```
mall-seckill/
├── seckill-common/          # Shared utilities, DTOs, exceptions
├── seckill-gateway/         # API Gateway (port 8000)
├── seckill-user/            # User service (port 8010)
├── seckill-product/         # Product service (port 8020)
├── seckill-order/           # Order service (port 8030)
├── seckill-stock/           # Stock service (port 8040)
└── seckill-notice/          # Notice service (port 8050)
```

## Infrastructure Requirements

Before running services, ensure these are running:
- **Nacos**: 127.0.0.1:8848 (service discovery & config center)
- **MySQL**: localhost:3306 (database: seckill_cloud)
- **Redis**: localhost:6379
- **RocketMQ**: 127.0.0.1:9876 (name server)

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
Tables: sys_user, product, stock, order, sys_admin, sys_notice, gateway_log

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

## Service Communication

- **OpenFeign** for inter-service calls
- **LoadBalancer** for client-side load balancing
- Services register with Nacos for discovery
- Gateway routes by path prefix:
  - `/user/**` → seckill-user
  - `/product/**` → seckill-product
  - `/order/**` → seckill-order
  - `/stock/**` → seckill-stock

## Configuration Files

Each service has:
- `bootstrap.yml`: Nacos connection config (loaded first)
- `application.yml`: Service-specific config (port, datasource, redis, etc.)

## Important Notes

- All services depend on `seckill-common` module
- Bootstrap config loading requires `spring-cloud-starter-bootstrap` dependency
- RocketMQ transaction listener in order service always returns COMMIT
- Stock deduction currently uses serial method (no version check) - optimistic locking code commented out
- Order timeout is 30 minutes (configurable in OrderTask)
- Database uses `status` field for order states: -1=pending, 0=unpaid, 1=paid, 2=cancelled, 3=completed

## Testing

Access services via Gateway:
```
http://localhost:8000/order/create?userId=1&productId=1&num=1
http://localhost:8000/product/...
http://localhost:8000/user/...
```

Or directly via service ports (8010, 8020, 8030, 8040, 8050).
