package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;

/**
 * 校验实体映射的列在数据库表中是否存在。
 *
 * <p>表本身缺失时不报缺列 —— 那是 {@link TableExistsValidator} 的职责，
 * 重复报告只会让预警消息变长。
 *
 * <p>数据库多出的列不报：实体不需要映射表的所有列。
 */
public class ColumnExistsValidator implements SchemaValidator {

    public static final String TYPE = "column-exists";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        List<SchemaIssue> issues = new ArrayList<>();
        for (ExpectedTable expected : snapshot.expected().tables()) {
            ActualTable actual = snapshot.actual().table(expected.key());
            if (actual == null) {
                continue;
            }
            for (ExpectedColumn column : expected.columns()) {
                if (!actual.hasColumn(column.name())) {
                    issues.add(SchemaIssue.columnMissing(
                            snapshot.datasource(), expected.key().display(), column.name()));
                }
            }
        }
        return issues;
    }
}
