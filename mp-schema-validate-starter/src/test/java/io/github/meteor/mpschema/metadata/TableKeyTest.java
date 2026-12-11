package io.github.meteor.mpschema.metadata;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TableKeyTest {

    @Test
    void plainTableNameHasNullSchema() {
        TableKey key = TableKey.parse("t_order");

        assertThat(key.schema()).isNull();
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void schemaPrefixIsSplitAtFirstDot() {
        TableKey key = TableKey.parse("other_db.t_order");

        assertThat(key.schema()).isEqualTo("other_db");
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void backtickQuotedSegmentsAreUnquoted() {
        TableKey key = TableKey.parse("`other_db`.`t_order`");

        assertThat(key.schema()).isEqualTo("other_db");
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void blankSchemaPrefixTreatedAsAbsent() {
        TableKey key = TableKey.parse(".t_order");

        assertThat(key.schema()).isNull();
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void nullAndBlankInputsAreTolerated() {
        assertThat(TableKey.parse(null).table()).isNull();
        assertThat(TableKey.parse("  ").table()).isEmpty();
    }

    @Test
    void equalityIsBySchemaAndTable() {
        assertThat(TableKey.parse("a.t")).isEqualTo(TableKey.parse("a.t"));
        assertThat(TableKey.parse("a.t")).isNotEqualTo(TableKey.parse("b.t"));
    }
}
