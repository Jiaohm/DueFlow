-- W5-B 迁移：可重复执行
-- 已用 Docker 全栈的，直接 docker compose down -v 重建即可，不需要本文件。

SET @exists := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'orders' AND column_name = 'pay_no');
SET @sql := IF(@exists = 0,
    'ALTER TABLE orders ADD COLUMN pay_no VARCHAR(64) NULL AFTER status', 'SELECT 1');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

SET @exists := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'coupons' AND column_name = 'discount');
SET @sql := IF(@exists = 0,
    'ALTER TABLE coupons ADD COLUMN discount DECIMAL(10,2) NOT NULL DEFAULT 0 AFTER status', 'SELECT 1');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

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
