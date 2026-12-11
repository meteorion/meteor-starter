-- 与实体完全一致的表结构，用于演示「校验通过」。
DROP TABLE IF EXISTS t_order;
CREATE TABLE t_order (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    user_id     BIGINT         NOT NULL,
    amount      DECIMAL(10,2)  NOT NULL,
    coupon_code VARCHAR(32)    NULL,
    create_time DATETIME       NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_user;
CREATE TABLE t_user (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_name   VARCHAR(64) NOT NULL,
    create_time DATETIME    NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_ghost;
CREATE TABLE t_ghost (
    id BIGINT NOT NULL AUTO_INCREMENT,
    PRIMARY KEY (id)
);
