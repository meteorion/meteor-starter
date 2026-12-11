-- Demo 用表结构。刻意与实体不一致，用于演示三类问题：
--   1) t_ghost 表在实体中存在但库里没有        → 表不存在
--   2) t_order.coupon_code 列缺失              → 字段缺失
--   3) t_order.amount 为 varchar 而非数值      → 类型不匹配

DROP TABLE IF EXISTS t_order;
CREATE TABLE t_order (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    amount      VARCHAR(32)  NOT NULL,   -- 与实体 BigDecimal 不匹配
    create_time DATETIME     NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_user;
CREATE TABLE t_user (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_name   VARCHAR(64) NOT NULL,
    create_time DATETIME    NOT NULL,
    PRIMARY KEY (id)
);

-- 故意不建 t_ghost
