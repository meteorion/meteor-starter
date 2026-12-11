package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseSchemaReaderTest {

    private static Map<String, Object> row(String schema, String table, String column, String dataType) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("TABLE_SCHEMA", schema);
        row.put("TABLE_NAME", table);
        row.put("COLUMN_NAME", column);
        row.put("DATA_TYPE", dataType);
        return row;
    }

    @Test
    void groupsRowsByTable() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", "t_order", "id", "bigint"),
                row("app", "t_order", "user_name", "varchar"),
                row("app", "t_user", "id", "bigint")));

        assertThat(tables).hasSize(2);
        assertThat(tables.get(new TableKey("app", "t_order")).columns())
                .extracting(ActualColumn::name).containsExactly("id", "user_name");
        assertThat(tables.get(new TableKey("app", "t_user")).columns()).hasSize(1);
    }

    @Test
    void dataTypeIsLowerCased() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", "t_order", "id", "BIGINT")));

        assertThat(tables.get(new TableKey("app", "t_order")).columns().get(0).dataType())
                .isEqualTo("bigint");
    }

    @Test
    void nullSchemaBecomesNullKeyComponent() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row(null, "t_order", "id", "bigint")));

        assertThat(tables).containsKey(new TableKey(null, "t_order"));
    }

    @Test
    void emptyRowsYieldEmptyMap() {
        assertThat(DatabaseSchemaReader.mapRows(List.of())).isEmpty();
        assertThat(DatabaseSchemaReader.mapRows(null)).isEmpty();
    }

    @Test
    void rowsWithMissingNamesAreSkipped() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", null, "id", "bigint"),
                row("app", "t_order", null, "bigint"),
                row("app", "t_order", "id", "bigint")));

        assertThat(tables).hasSize(1);
        assertThat(tables.get(new TableKey("app", "t_order")).columns()).hasSize(1);
    }

    @Test
    void batchesSplitAtThreshold() {
        List<List<String>> batches = DatabaseSchemaReader.batch(java.util.stream.IntStream.range(0, 1200)
                .mapToObj(i -> "t" + i).toList(), 500);

        assertThat(batches).hasSize(3);
        assertThat(batches.get(0)).hasSize(500);
        assertThat(batches.get(1)).hasSize(500);
        assertThat(batches.get(2)).hasSize(200);
    }

    @Test
    void batchOfEmptyInputIsEmpty() {
        assertThat(DatabaseSchemaReader.batch(List.of(), 500)).isEmpty();
        assertThat(DatabaseSchemaReader.batch(null, 500)).isEmpty();
    }
}
