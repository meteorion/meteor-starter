package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaSnapshotTest {

    @Test
    void delegatesLookupsToBothSides() {
        TableKey key = new TableKey(null, "t_order");
        ExpectedSchema expected = new ExpectedSchema("default",
                List.of(new ExpectedTable(key, "com.x.Order",
                        List.of(new ExpectedColumn("id", Long.class, true)))), List.of());
        ActualSchema actual = new ActualSchema("default", Map.of(key,
                new ActualTable(key, List.of(new ActualColumn("id", "bigint")))));

        SchemaSnapshot snapshot = new SchemaSnapshot("default", expected, actual);

        assertThat(snapshot.datasource()).isEqualTo("default");
        assertThat(snapshot.expected().tables()).hasSize(1);
        assertThat(snapshot.actual().hasTable(key)).isTrue();
        assertThat(snapshot.actual().table(key).hasColumn("id")).isTrue();
    }
}
