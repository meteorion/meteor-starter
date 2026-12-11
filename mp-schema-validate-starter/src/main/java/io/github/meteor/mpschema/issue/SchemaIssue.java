package io.github.meteor.mpschema.issue;

/** 一条校验问题。不可变。 */
public record SchemaIssue(IssueKind kind,
                          String datasource,
                          String table,
                          String column,
                          String detail) {

    public static SchemaIssue tableMissing(String datasource, String table) {
        return new SchemaIssue(IssueKind.TABLE_MISSING, datasource, table, null,
                "表 `" + table + "` 不存在");
    }

    public static SchemaIssue columnMissing(String datasource, String table, String column) {
        return new SchemaIssue(IssueKind.COLUMN_MISSING, datasource, table, column,
                "字段 `" + column + "` 不存在");
    }

    public static SchemaIssue typeMismatch(String datasource, String table, String column,
                                           String expectedDataType, String javaType, String actualDataType) {
        return new SchemaIssue(IssueKind.TYPE_MISMATCH, datasource, table, column,
                "期望 `" + expectedDataType + "`（" + javaType + "），实际 `" + actualDataType + "`");
    }

    public static SchemaIssue readFailure(String datasource, String detail) {
        return new SchemaIssue(IssueKind.READ_FAILURE, datasource, null, null, detail);
    }

    public static SchemaIssue validatorFailure(String datasource, String validatorType, String detail) {
        return new SchemaIssue(IssueKind.VALIDATOR_FAILURE, datasource, null, null,
                "校验器 `" + validatorType + "` 执行失败：" + detail);
    }
}
