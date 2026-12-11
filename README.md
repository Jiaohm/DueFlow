<div align="center">

# DueFlow

**分布式履约与延迟任务调度系统**

让每一个到期任务，在正确的时间被正确推进。

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F?logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1?logo=mysql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)
![RabbitMQ](https://img.shields.io/badge/RabbitMQ-4-FF6600?logo=rabbitmq&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)

</div>

DueFlow 是一个面向生活履约场景的延迟任务引擎。它把「未支付自动取消」「商家超时自动退款」「预约提醒」「优惠券到期」这些时间约束，抽象成一套可复用的延迟任务调度与执行能力。

> 核心：**任务不丢、业务副作用不重、失败可审计、可补偿。**

## 目录

- [为什么做这个项目](#为什么做这个项目)
- [核心能力](#核心能力)
- [项目结构](#项目结构) 
- [系统架构](#系统架构)
- [技术栈](#技术栈)
- [快速开始](#快速开始)
- [一键验收](#一键验收)
- [内置履约工作台](#内置履约工作台)
- [可靠性验证](#可靠性验证)
- [结语](#结语)

## 为什么做这个项目

订单、优惠券、预约都是带时间约束的业务状态机。它们看起来像定时任务，但到点不能无脑执行——用户可能已经支付、商家可能已经接单，任务必须先检查业务当前状态。

大多数实现止步于 `@Scheduled` 扫表。真实系统还要面对：

- 业务成功，但任务没写进去；
- 消息重复、worker 崩溃、scheduler 崩溃；
- Redis 丢数据、RabbitMQ 停机；
- 该取消没取消、该退款没退款，事后无法审计。

DueFlow 把这些失败模式当作主要问题：**MySQL 做真相源，Redis 做近窗口加速，RabbitMQ 做可靠执行，业务状态机做最终裁决。**

## 核心能力

### 业务闭环

- 下单 → 锁券 → 支付 → 商家接单 → 完成
- 未支付超时取消、支付后商家超时退款
- 用户取消、已取消后晚到支付自动退款
- 预约到店提醒、优惠券到期

### 延迟任务引擎

- 业务与任务同一事务写入（outbox），业务成功任务不丢
- Redis ZSet 近窗调度 + DB 兜底扫描，Redis 丢了也能恢复
- 多实例 CAS 认领，RabbitMQ 手动 ack
- 至少一次 + 业务幂等，重复执行不产生第二次副作用

### 工程与可观测

- traceId 贯穿 HTTP → 任务 → MQ → Worker
- 任务状态、lag、重试、死信指标
- 内置履约工作台：客户 / 商家 / 订单任务线 / 引擎状态
- Docker Compose 一键启动，13 组 HTTP 验收脚本

## 项目结构

```text
dueflow
├── src/main/java/com/dueflow
│   ├── order         订单、支付回调、状态机
│   ├── coupon        优惠券
│   ├── appointment   预约
│   ├── delay         延迟任务引擎：调度 / worker / 重试 / 补偿 / 对账
│   ├── admin         指标、任务管理、对账
│   ├── auth          登录态与拦截器
│   └── config        RabbitMQ、traceId、演示配置
├── src/main/resources/static   内置履约工作台
├── sql               建表与迁移
├── scripts           一键验收
└── .mvn/wrapper      Maven Wrapper
```

## 系统架构

```text
HTTP ── 业务写 + delay_tasks（同一事务，outbox）
          │
   ┌──────▼──────┐     ┌──────────────┐
   │ Redis ZSet  │◄────│ refill 5s    │◄── MySQL delay_tasks（真相源）
   │ 近 24h 任务  │     └──────────────┘
   └──────┬──────┘
          │ pollDue 200ms：DB CAS claim PENDING → CLAIMED
          ▼
     RabbitMQ（持久化、手动 ack、DLX）
          │
          ▼
     Worker ── 回读 DB ── 业务状态机 CAS ── 写执行日志
          ▲
     fallbackScan 5s（Redis 丢失时兜底）
```

三个设计原则：

1. **DB 是真相源**：Redis / MQ 只是加速与执行通道，丢了可以从 DB 恢复。
2. **延迟任务不是命令，是检查条件的机会**：handler 先检查业务状态，已支付、已接单、已取消就拒绝。
3. **至少一次 + 幂等**：不追求 exactly-once，用业务 CAS 保证副作用只发生一次。

## 技术栈

| 层 | 技术                      |
|---|-------------------------|
| 应用 | Java 21 · Spring Boot 3.5 |
| 数据 | MySQL 8 · MyBatis-Plus  |
| 缓存 / 调度 | Redis 7 · ZSet          |
| 消息 | RabbitMQ 4 |
| 交付 | Docker Compose          |
| 验证 | 13 组 HTTP 验收脚本 |


## 快速开始

环境要求：Docker Desktop / Docker Engine + Docker Compose。

```bash
git clone https://github.com/Jiaohm/DueFlow.git
cd DueFlow

docker compose up -d --build
docker compose ps
```

首次构建需要下载 Maven 依赖，几分钟；等所有服务 healthy 后：

```bash
# 已有数据卷时执行迁移（可重复执行；首次空卷可跳过）
docker exec -i dueflow-mysql mysql -uroot -proot dueflow < sql/w6-tier-a-migration.sql

# 健康检查
curl http://localhost:8081/api/admin/metrics
```

打开 **http://localhost:8081/** 进入履约工作台。

| 服务 | 地址 |
|---|---|
| 应用 / 工作台 | http://localhost:8081 |
| MySQL | localhost:3308 |
| Redis | localhost:6380 |
| RabbitMQ | localhost:5673（管理台 15673） |

## 一键验收

```bash
bash scripts/w1-demo.sh
# Windows
.\scripts\w1-demo.bat
```

覆盖登录鉴权、服务端计价、下单幂等（含并发）、券抵扣 / 释放、支付回调、晚到支付退款、用户取消、预约提醒、券过期、商家超时退款、回调金额校验、管理接口等 13 组检查。

全部通过会输出：

```text
ALL ACCEPTANCE CHECKS PASSED
```

## 内置履约工作台

打开 http://localhost:8081/ 即可演示，不需要命令行：

- **客户工作台**：选商品 / 用券下单、支付、取消、确认完成；
- **履约订单看板**：每笔订单一条任务线（下单 → 支付 → 接单 → 完成），显示看门狗倒计时和超时分支；
- **商家工作台**：待接单队列、履约中、本次接单 / 退款 / 营收；
- **引擎状态条**：延迟任务流水线、各状态任务数、最近一次任务事件。

## 可靠性验证

| 场景 | 结果 |
|---|---|
| 1 万任务同秒到期 | 双实例 27.85s 排空，0 丢失 / 0 重复；稳态 P99 触发延迟 217ms |
| 中途 kill 实例 | 另一实例接手，0 丢失 / 0 重复 |
| Redis FLUSHDB | 秒级恢复，0 丢失 |
| RabbitMQ 暂停 33s | 恢复后全部执行，0 丢失 / 0 重复 |

> 压测在开发笔记本上完成，数字用于相对优化对比，不代表生产容量。


## 边界说明

- 登录为演示级（不校验密码）；管理接口未鉴权；仅本地演示，不要暴露公网。
- 1 万任务为实测规模；更大规模的分片方案是设计推演。
- 本项目用于学习与演示，未接入真实资金链路。

## 结语

如果这个项目对你有帮助，欢迎 Star。
