package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 一个实体推导出的期望表结构。
 *
 * @param key          表定位
 * @param entityClass  实体类全名，仅用于日志
 * @param columns      期望列；<b>已包含主键列</b>（TableInfo#getFieldList() 不含主键）
 */
public record ExpectedTable(TableKey key, String entityClass, List<ExpectedColumn> columns) {
}
