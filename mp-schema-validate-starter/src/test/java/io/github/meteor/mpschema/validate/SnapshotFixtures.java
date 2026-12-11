package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 手工构造 snapshot，用于纯逻辑校验器测试。 */
public final class SnapshotFixtures {

    private SnapshotFixtures() {
    }

    /** 期望列简写：name:javaType，typeCheckable 默认 true。 */
    public static ExpectedColumn expected(String name, Class<?> javaType) {
        return new ExpectedColumn(name, javaType, true);
    }

    /** 期望列简写：不可做类型校验。 */
    public static ExpectedColumn expectedNoTypeCheck(String name, Class<?> javaType) {
        return new ExpectedColumn(name, javaType, false);
    }

    /** 用简写构造一个期望表。 */
    public static ExpectedTable expectedTable(String table, ExpectedColumn... columns) {
        return new ExpectedTable(TableKey.parse(table), "com.x." + table, List.of(columns));
    }

    /** 用简写构造一个实际表。 */
    public static ActualTable actualTable(TableKey key, String... nameTypePairs) {
        List<ActualColumn> columns = new ArrayList<>();
        for (int i = 0; i < nameTypePairs.length; i += 2) {
            columns.add(new ActualColumn(nameTypePairs[i], nameTypePairs[i + 1]));
        }
        return new ActualTable(key, List.copyOf(columns));
    }

    /**
     * 构造 snapshot。
     *
     * @param expectedTables 期望表（实际侧按同名建表由 actualTables 指定）
     * @param actualTables   实际表，键为表名字符串
     */
    public static SchemaSnapshot snapshot(List<ExpectedTable> expectedTables,
                                         Map<String, ActualTable> actualTables) {
        ExpectedSchema expected = new ExpectedSchema("default", expectedTables, List.of());
        Map<TableKey, ActualTable> actual = new LinkedHashMap<>(actualTables.size());
        for (Map.Entry<String, ActualTable> entry : actualTables.entrySet()) {
            actual.put(TableKey.parse(entry.getKey()), entry.getValue());
        }
        return new SchemaSnapshot("default", expected, new ActualSchema("default", Map.copyOf(actual)));
    }

    /** 单表 snapshot 的便捷构造。 */
    public static SchemaSnapshot single(ExpectedTable expectedTable, ActualTable actualTableOrNull) {
        Map<String, ActualTable> actuals = new LinkedHashMap<>();
        if (actualTableOrNull != null) {
            actuals.put(expectedTable.key().display(), actualTableOrNull);
        }
        return snapshot(List.of(expectedTable), actuals);
    }
}
