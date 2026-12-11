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

class ColumnExistsValidatorTest {

    private final ColumnExistsValidator validator = new ColumnExistsValidator();

    @Test
    void typeIsColumnExists() {
        assertThat(validator.type()).isEqualTo("column-exists");
    }

    @Test
    void reportsEachMissingColumn() {
        ExpectedTable expected = expectedTable("t_order",
                expected("id", Long.class), expected("user_name", String.class), expected("status", Integer.class));
        TableKey key = TableKey.parse("t_order");

        // 实际只有 id，user_name 与 status 都缺
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).hasSize(2);
        assertThat(issues).allMatch(i -> i.kind() == IssueKind.COLUMN_MISSING);
        assertThat(issues).extracting(SchemaIssue::column).containsExactlyInAnyOrder("user_name", "status");
        assertThat(issues).allMatch(i -> "t_order".equals(i.table()));
    }

    @Test
    void passesWhenAllColumnsPresent() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void extraDatabaseColumnsAreNotReported() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        // 数据库多出一列 legacy_flag —— 不报
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint", "legacy_flag", "tinyint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingTableProducesNoColumnIssues() {
        ExpectedTable expected = expectedTable("t_gone", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        // 表都不存在，报缺列没有意义；由 TableExistsValidator 负责
        assertThat(issues).isEmpty();
    }

    @Test
    void primaryKeyColumnIsValidatedToo() {
        // 实测事实：getFieldList() 不含主键，主键丢失是真实故障场景
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class), expected("name", String.class));
        TableKey key = TableKey.parse("t_order");

        // 实际表缺主键列 id
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "name", "varchar")));

        assertThat(issues).extracting(SchemaIssue::column).containsExactly("id");
    }
}
