-- 【修改为】原 schema.sql 没有显式 SET NAMES：文件本身是 UTF-8，但容器首次初始化时
-- 客户端若按 latin1 解释，中文商品名会被双重编码，接口返回乱码（本次已修复存量数据）。
-- 该语句只影响当前导入连接，不改变服务器/表字符集。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS orders (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    shop_id     BIGINT       NOT NULL,
    coupon_id   BIGINT       NULL,
    -- 【修改为】Tier A：下单幂等键。原方案没有该字段，客户端双击/超时重试会创建多张订单并重复锁券。
    -- 同一用户 + 同一 request_id 只允许一张订单；NULL 不参与唯一约束（MySQL 唯一索引允许多个 NULL）。
    client_request_id VARCHAR(64) NULL,
    amount      DECIMAL(10, 2) NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    -- 【修改为】W5-B：支付改为“发起支付 → 第三方回调”，需要支付单号校验回调
    pay_no      VARCHAR(64)  NULL,
    pay_time    DATETIME     NULL,
    accept_time DATETIME     NULL,
    cancel_time DATETIME     NULL,
    refund_time DATETIME     NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_orders_request (user_id, client_request_id),
    KEY idx_orders_status_created (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS coupons (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    status     VARCHAR(20) NOT NULL,
    -- 【修改为】W5-B：券开始参与计价（下单时从商品总额中抵扣）
    discount   DECIMAL(10, 2) NOT NULL DEFAULT 0,
    expire_at  DATETIME    NOT NULL,
    order_id   BIGINT      NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_coupons_status_expire (status, expire_at),
    KEY idx_coupons_order (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 【修改为】W5-B：订单必须有商品明细，金额由服务端按 price*quantity 计算
CREATE TABLE IF NOT EXISTS products (
    id      BIGINT         NOT NULL AUTO_INCREMENT,
    shop_id BIGINT         NOT NULL,
    name    VARCHAR(100)   NOT NULL,
    price   DECIMAL(10, 2) NOT NULL,
    status  VARCHAR(20)    NOT NULL DEFAULT 'ON_SALE',
    PRIMARY KEY (id),
    KEY idx_products_shop (shop_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO products (id, shop_id, name, price) VALUES
    (1, 1, '招牌套餐', 50.00),
    (2, 1, '双人套餐', 99.00)
ON DUPLICATE KEY UPDATE name = VALUES(name), price = VALUES(price);

CREATE TABLE IF NOT EXISTS order_items (
    id           BIGINT         NOT NULL AUTO_INCREMENT,
    order_id     BIGINT         NOT NULL,
    product_id   BIGINT         NOT NULL,
    product_name VARCHAR(100)   NOT NULL,
    price        DECIMAL(10, 2) NOT NULL,
    quantity     INT            NOT NULL,
    PRIMARY KEY (id),
    KEY idx_order_items_order (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS appointments (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    shop_id      BIGINT      NOT NULL,
    appoint_time DATETIME    NOT NULL,
    status       VARCHAR(20) NOT NULL,
    created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_appointments_status_time (status, appoint_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS delay_tasks (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    biz_type    VARCHAR(40) NOT NULL,
    biz_key     VARCHAR(80) NOT NULL,
    execute_at  DATETIME(3) NOT NULL,
    status      VARCHAR(20) NOT NULL,
    retry_count INT         NOT NULL DEFAULT 0,
    max_retry   INT         NOT NULL DEFAULT 5,
    claim_time  DATETIME(3) NULL,
    payload     JSON        NULL,
    trace_id    VARCHAR(64) NULL,
    last_error  VARCHAR(500) NULL,
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_delay_biz (biz_type, biz_key),
    KEY idx_delay_due (status, execute_at),
    KEY idx_delay_claim (status, claim_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS delay_task_logs (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    task_id    BIGINT      NOT NULL,
    attempt    INT         NOT NULL,
    status     VARCHAR(20) NOT NULL,
    error      VARCHAR(500) NULL,
    cost_ms    BIGINT      NULL,
    trace_id   VARCHAR(64) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_task_logs_task (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
