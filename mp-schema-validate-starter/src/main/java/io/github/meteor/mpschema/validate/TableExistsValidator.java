package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;

/**
 * 校验实体映射的表在数据库中是否存在。
 *
 * <p>MySQL 的表至少有一列，因此「表出现在 information_schema.COLUMNS 结果中」
 * 等价于「表存在」，无需查询 information_schema.TABLES。
 */
public class TableExistsValidator implements SchemaValidator {

    public static final String TYPE = "table-exists";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        List<SchemaIssue> issues = new ArrayList<>();
        for (ExpectedTable table : snapshot.expected().tables()) {
            if (!snapshot.actual().hasTable(table.key())) {
                issues.add(SchemaIssue.tableMissing(snapshot.datasource(), table.key().display()));
            }
        }
        return issues;
    }
}
