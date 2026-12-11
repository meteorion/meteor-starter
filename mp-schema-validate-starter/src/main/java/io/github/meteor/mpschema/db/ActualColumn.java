package io.github.meteor.mpschema.db;

/**
 * 数据库中实际存在的一个列。
 *
 * @param name     列名
 * @param dataType {@code information_schema.COLUMNS.DATA_TYPE}，已转小写
 *                 （如 {@code bigint} / {@code varchar} / {@code decimal}）
 */
public record ActualColumn(String name, String dataType) {
}
