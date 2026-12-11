package io.github.meteor.mpschema.issue;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaIssueTest {

    @Test
    void tableMissingCarriesKindDatasourceAndTable() {
        SchemaIssue issue = SchemaIssue.tableMissing("default", "t_order_log");

        assertThat(issue.kind()).isEqualTo(IssueKind.TABLE_MISSING);
        assertThat(issue.datasource()).isEqualTo("default");
        assertThat(issue.table()).isEqualTo("t_order_log");
        assertThat(issue.column()).isNull();
    }

    @Test
    void typeMismatchRendersExpectedAndActualInDetail() {
        SchemaIssue issue = SchemaIssue.typeMismatch(
                "default", "t_order", "amount", "decimal", "BigDecimal", "varchar");

        assertThat(issue.kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
        assertThat(issue.column()).isEqualTo("amount");
        assertThat(issue.detail()).contains("decimal").contains("BigDecimal").contains("varchar");
    }

    @Test
    void validatorFailureKeepsValidatorTypeWhenNoTable() {
        SchemaIssue issue = SchemaIssue.validatorFailure("default", "column-type", "boom");

        assertThat(issue.kind()).isEqualTo(IssueKind.VALIDATOR_FAILURE);
        assertThat(issue.table()).isNull();
        assertThat(issue.detail()).contains("column-type").contains("boom");
    }

    @Test
    void exceptionMessageSummarisesFirstIssues() {
        SchemaValidateException ex = new SchemaValidateException(java.util.List.of(
                SchemaIssue.tableMissing("default", "t_a"),
                SchemaIssue.columnMissing("default", "t_b", "col")));

        assertThat(ex.getMessage()).contains("2").contains("t_a").contains("t_b");
        assertThat(ex.issues()).hasSize(2);
    }
}
