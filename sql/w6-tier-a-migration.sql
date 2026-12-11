
-- 客户端双击或超时重试会产生多张订单、重复锁券；现在用 request_id 唯一索引兜底。
SET @exists := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'orders' AND column_name = 'client_request_id');
SET @sql := IF(@exists = 0,
    'ALTER TABLE orders ADD COLUMN client_request_id VARCHAR(64) NULL AFTER coupon_id', 'SELECT 1');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

SET @exists := (SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'orders' AND index_name = 'uk_orders_request');
SET @sql := IF(@exists = 0,
    'ALTER TABLE orders ADD UNIQUE KEY uk_orders_request (user_id, client_request_id)', 'SELECT 1');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
