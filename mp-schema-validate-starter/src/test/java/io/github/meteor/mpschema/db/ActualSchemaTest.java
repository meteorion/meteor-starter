package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActualSchemaTest {

    private static final TableKey QUALIFIED = new TableKey("mp_schema_demo", "t_order");

    private static ActualSchema schemaOf(TableKey key) {
        Map<TableKey, ActualTable> tables = new LinkedHashMap<>();
        tables.put(key, new ActualTable(key, List.of(new ActualColumn("id", "bigint"))));
        return new ActualSchema("default", tables);
    }

    @Test
    void exactKeyMatches() {
        ActualSchema schema = schemaOf(QUALIFIED);

        assertThat(schema.hasTable(QUALIFIED)).isTrue();
        assertThat(schema.table(QUALIFIED).key()).isEqualTo(QUALIFIED);
    }

    @Test
    void unqualifiedKeyMatchesTableReadFromCurrentDatabase() {
        // 回归（demo 实测发现的缺陷）：实体只写 @TableName("t_order")、未写 schema 时，
        // 期望键是 TableKey(null, "t_order")，而 information_schema 读回来的实际键一定带
        // 具体 schema —— 两者指向同一张表，不能判为「表不存在」。
        ActualSchema schema = schemaOf(QUALIFIED);
        TableKey expected = new TableKey(null, "t_order");

        assertThat(schema.hasTable(expected)).isTrue();
        assertThat(schema.table(expected).key()).isEqualTo(QUALIFIED);
    }

    @Test
    void qualifiedKeyDoesNotMatchAnotherSchema() {
        ActualSchema schema = schemaOf(QUALIFIED);

        assertThat(schema.hasTable(new TableKey("other_db", "t_order"))).isFalse();
        assertThat(schema.table(new TableKey("other_db", "t_order"))).isNull();
    }

    @Test
    void unknownTableIsAbsent() {
        ActualSchema schema = schemaOf(QUALIFIED);

        assertThat(schema.hasTable(new TableKey(null, "t_ghost"))).isFalse();
        assertThat(schema.hasTable(null)).isFalse();
        assertThat(schema.table(null)).isNull();
    }
}
