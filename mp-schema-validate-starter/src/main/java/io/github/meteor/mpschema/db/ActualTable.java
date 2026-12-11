package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import java.util.List;

/**
 * 数据库中实际存在的一张表。
 *
 * <p>MySQL 的表至少有一列，因此「表出现在本结构中」等价于「表存在」，
 * 无需额外查询 {@code information_schema.TABLES}。
 */
public record ActualTable(TableKey key, List<ActualColumn> columns) {

    public boolean hasColumn(String columnName) {
        return columns.stream().anyMatch(c -> c.name().equals(columnName));
    }

    public ActualColumn column(String columnName) {
        return columns.stream()
                .filter(c -> c.name().equals(columnName))
                .findFirst()
                .orElse(null);
    }
}
