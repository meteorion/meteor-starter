package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 用 JDBC 直读 {@code information_schema.COLUMNS} 获取实际表结构。
 *
 * <p>只读 {@code DATA_TYPE}（如 {@code bigint}），不读 {@code COLUMN_TYPE}：
 * 本设计不校验长度与精度，读它也无人使用。
 */
public class DatabaseSchemaReader {

    /** 单条 SQL 的 IN 列表上限，避免超长语句。 */
    static final int IN_BATCH_SIZE = 500;

    /** 读取指定数据源中这些表的实际结构。表名集合为空时不做任何查询。 */
    public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys)
            throws SQLException {
        if (keys == null || keys.isEmpty()) {
            return new ActualSchema(datasourceName, Map.of());
        }

        Map<TableKey, ActualTable> collected = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection()) {
            String defaultSchema = currentDatabase(connection);
            // 按解析出的 schema 分组；未指定 schema 的用当前库
            Map<String, Set<String>> bySchema = new LinkedHashMap<>();
            for (TableKey key : keys) {
                String schema = key.schema() == null ? defaultSchema : key.schema();
                bySchema.computeIfAbsent(schema, k -> new LinkedHashSet<>()).add(key.table());
            }

            for (Map.Entry<String, Set<String>> entry : bySchema.entrySet()) {
                String schema = entry.getKey();
                if (schema == null) {
                    continue;
                }
                for (List<String> batch : batch(List.copyOf(entry.getValue()), IN_BATCH_SIZE)) {
                    collected.putAll(mapRows(queryColumns(connection, schema, batch)));
                }
            }
        }
        return new ActualSchema(datasourceName, Map.copyOf(collected));
    }

    /** 取当前库名；部分驱动/模式不支持时返回 null。 */
    private static String currentDatabase(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT DATABASE()")) {
            return rs.next() ? rs.getString(1) : null;
        } catch (SQLException e) {
            return null;
        }
    }

    private static List<Map<String, Object>> queryColumns(Connection connection,
                                                         String schema,
                                                         List<String> tables) throws SQLException {
        String placeholders = tables.stream().map(t -> "?").collect(Collectors.joining(", "));
        String sql = "SELECT TABLE_SCHEMA, TABLE_NAME, COLUMN_NAME, DATA_TYPE "
                + "FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME IN (" + placeholders + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, schema);
            for (int i = 0; i < tables.size(); i++) {
                statement.setString(i + 2, tables.get(i));
            }
            try (ResultSet rs = statement.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("TABLE_SCHEMA", rs.getString("TABLE_SCHEMA"));
                    row.put("TABLE_NAME", rs.getString("TABLE_NAME"));
                    row.put("COLUMN_NAME", rs.getString("COLUMN_NAME"));
                    row.put("DATA_TYPE", rs.getString("DATA_TYPE"));
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    /** 行 → 表结构。纯函数，便于无数据库单测。 */
    public static Map<TableKey, ActualTable> mapRows(List<Map<String, Object>> rows) {
        Map<TableKey, ActualTable> result = new LinkedHashMap<>();
        if (rows == null) {
            return result;
        }
        Map<TableKey, List<ActualColumn>> buffer = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String tableName = asString(row.get("TABLE_NAME"));
            String columnName = asString(row.get("COLUMN_NAME"));
            if (tableName == null || columnName == null) {
                continue;
            }
            String schema = asString(row.get("TABLE_SCHEMA"));
            String dataType = asString(row.get("DATA_TYPE"));
            TableKey key = new TableKey(schema == null || schema.isBlank() ? null : schema, tableName);
            buffer.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new ActualColumn(columnName, dataType == null ? "" : dataType.toLowerCase()));
        }
        for (Map.Entry<TableKey, List<ActualColumn>> entry : buffer.entrySet()) {
            result.put(entry.getKey(), new ActualTable(entry.getKey(), List.copyOf(entry.getValue())));
        }
        return result;
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    /** 把列表切成每片最多 {@code size} 个元素。 */
    public static <T> List<List<T>> batch(List<T> source, int size) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < source.size(); i += size) {
            batches.add(List.copyOf(source.subList(i, Math.min(source.size(), i + size))));
        }
        return batches;
    }
}
