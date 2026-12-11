package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.meteor.mpschema.validate.SnapshotFixtures.expected;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedTable;
import static org.assertj.core.api.Assertions.assertThat;

class TableExistsValidatorTest {

    private final TableExistsValidator validator = new TableExistsValidator();

    @Test
    void typeIsTableExists() {
        assertThat(validator.type()).isEqualTo("table-exists");
    }

    @Test
    void reportsMissingTable() {
        ExpectedTable expected = expectedTable("t_order_log", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).kind()).isEqualTo(IssueKind.TABLE_MISSING);
        assertThat(issues.get(0).table()).isEqualTo("t_order_log");
        assertThat(issues.get(0).datasource()).isEqualTo("default");
    }

    @Test
    void passesWhenTablePresent() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingSchemaQualifiedTableIsReportedWithDisplayName() {
        ExpectedTable expected = expectedTable("other_db.t_schema", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).table()).isEqualTo("other_db.t_schema");
    }

    @Test
    void multipleMissingTablesAllReported() {
        List<ExpectedTable> tables = List.of(
                expectedTable("t_a", expected("id", Long.class)),
                expectedTable("t_b", expected("id", Long.class)));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.snapshot(tables, java.util.Map.of()));

        assertThat(issues).extracting(SchemaIssue::table).containsExactlyInAnyOrder("t_a", "t_b");
    }
}
