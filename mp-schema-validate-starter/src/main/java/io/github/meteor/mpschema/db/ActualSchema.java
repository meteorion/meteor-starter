package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import java.util.Map;

/** 一个数据源实际读到的结构。 */
public record ActualSchema(String datasource, Map<TableKey, ActualTable> tables) {

    /**
     * 按键取表。
     *
     * <p>期望侧的键来自 MyBatis-Plus 的 {@code @TableName}：实体没写 schema 时是
     * {@code TableKey(null, "t_order")}；而本结构是 {@code information_schema} 读回来的，
     * 键必然带具体 schema（如 {@code TableKey("mp_schema_demo", "t_order")}）。两者指向同一张表，
     * 故未限定的键按表名回退匹配（这正是 {@code DatabaseSchemaReader} 用 {@code DATABASE()}
     * 解析未限定键的语义）。限定的键仍要求精确匹配，避免跨库误判。
     *
     * <p>回退匹配在多库同名表时取先命中者（读者对未限定键只查当前库，实际不会产生歧义）。
     */
    public ActualTable table(TableKey key) {
        if (key == null) {
            return null;
        }
        ActualTable exact = tables.get(key);
        if (exact != null || key.schema() != null || key.table() == null) {
            return exact;
        }
        return tables.entrySet().stream()
                .filter(entry -> key.table().equals(entry.getKey().table()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    public boolean hasTable(TableKey key) {
        return table(key) != null;
    }
}
