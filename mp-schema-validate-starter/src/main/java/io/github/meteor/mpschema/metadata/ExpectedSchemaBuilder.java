package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 MyBatis-Plus 的 {@link TableInfo} 翻译成本项目的期望结构。
 *
 * <p>纯函数，不访问数据库、不写 MyBatis-Plus 的全局缓存。
 */
public class ExpectedSchemaBuilder {

    /** 原始类型 → 包装类型。MyBatis-Plus 对原始类型属性会保留原始 Class。 */
    private static final Map<Class<?>, Class<?>> BOXED = Map.of(
            long.class, Long.class,
            int.class, Integer.class,
            short.class, Short.class,
            byte.class, Byte.class,
            boolean.class, Boolean.class,
            double.class, Double.class,
            float.class, Float.class,
            char.class, Character.class);

    public ExpectedSchema build(String datasource, List<TableInfo> tableInfos, List<String> skippedEntities) {
        List<ExpectedTable> tables = new ArrayList<>(tableInfos.size());
        for (TableInfo info : tableInfos) {
            tables.add(toExpectedTable(info));
        }
        return new ExpectedSchema(datasource, List.copyOf(tables), List.copyOf(skippedEntities));
    }

    private ExpectedTable toExpectedTable(TableInfo info) {
        Map<String, ExpectedColumn> columns = new LinkedHashMap<>();

        // 主键单独取：TableInfo#getFieldList() 不含主键字段
        String keyColumn = info.getKeyColumn();
        if (keyColumn != null && !keyColumn.isBlank()) {
            columns.put(keyColumn, new ExpectedColumn(keyColumn, box(info.getKeyType()), true));
        }

        for (TableFieldInfo fieldInfo : info.getFieldList()) {
            String column = fieldInfo.getColumn();
            if (column == null || column.isBlank()) {
                continue;
            }
            // 自定义 typeHandler（如 JacksonTypeHandler）的列通常是 JSON，
            // 无法从 Java 类型可靠反推 MySQL 类型，故只校验存在性
            boolean typeCheckable = fieldInfo.getTypeHandler() == null;
            columns.putIfAbsent(column, new ExpectedColumn(column, box(fieldInfo.getPropertyType()), typeCheckable));
        }

        TableKey key = TableKey.parse(info.getTableName());
        String entityClass = info.getEntityType() == null ? null : info.getEntityType().getName();
        return new ExpectedTable(key, entityClass, List.copyOf(columns.values()));
    }

    private static Class<?> box(Class<?> type) {
        if (type == null) {
            return null;
        }
        return BOXED.getOrDefault(type, type);
    }
}
