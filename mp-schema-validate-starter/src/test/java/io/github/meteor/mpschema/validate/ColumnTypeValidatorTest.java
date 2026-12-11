package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.config.TypeCheckMode;
import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static io.github.meteor.mpschema.validate.SnapshotFixtures.expected;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedNoTypeCheck;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedTable;
import static org.assertj.core.api.Assertions.assertThat;

class ColumnTypeValidatorTest {

    private static ColumnTypeValidator validator(TypeCheckMode mode) {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setMode(mode);
        return new ColumnTypeValidator(props, new MySqlTypeMapper());
    }

    @Test
    void typeIsColumnType() {
        assertThat(validator(TypeCheckMode.LOOSE).type()).isEqualTo("column-type");
    }

    @Test
    void reportsMismatchWithBothTypesInDetail() {
        ExpectedTable expected = expectedTable("t_order", expected("amount", BigDecimal.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "amount", "varchar")));

        assertThat(issues).hasSize(1);
        SchemaIssue issue = issues.get(0);
        assertThat(issue.kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
        assertThat(issue.column()).isEqualTo("amount");
        assertThat(issue.detail()).contains("decimal").contains("BigDecimal").contains("varchar");
    }

    @Test
    void looseModeAcceptsWidening() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "int")));

        assertThat(issues).isEmpty();
    }

    @Test
    void strictModeRejectsWidening() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "int")));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
    }

    @Test
    void columnsNotMarkedTypeCheckableAreSkipped() {
        // 声明了自定义 typeHandler 的列（通常是 JSON）
        ExpectedTable expected = expectedTable("t_order",
                expectedNoTypeCheck("payload", String.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "payload", "json")));

        assertThat(issues).isEmpty();
    }

    @Test
    void unknownJavaTypeIsSkippedNotFlagged() {
        ExpectedTable expected = expectedTable("t_order", expected("state", Object.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "state", "varchar")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingColumnIsNotReportedHere() {
        ExpectedTable expected = expectedTable("t_order", expected("ghost", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingTableProducesNoTypeIssues() {
        ExpectedTable expected = expectedTable("t_gone", expected("id", Long.class));

        assertThat(validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(expected, null))).isEmpty();
    }

    @Test
    void matchingTypePasses() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        assertThat(validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")))).isEmpty();
    }
}
