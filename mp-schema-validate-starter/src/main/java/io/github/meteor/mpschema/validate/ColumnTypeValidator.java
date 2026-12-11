package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.config.TypeCheckMode;
import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 校验列类型是否兼容。
 *
 * <p>跳过三类情况，都不报问题：
 * <ul>
 *   <li>表不存在（{@link TableExistsValidator} 的职责）</li>
 *   <li>列不存在（{@link ColumnExistsValidator} 的职责）</li>
 *   <li>Java 类型无法映射到已知 MySQL 类型（枚举、自定义值对象），或实体声明了
 *       自定义 typeHandler</li>
 * </ul>
 */
public class ColumnTypeValidator implements SchemaValidator {

    public static final String TYPE = "column-type";

    private final MpSchemaValidateProperties properties;
    private final MySqlTypeMapper typeMapper;

    public ColumnTypeValidator(MpSchemaValidateProperties properties, MySqlTypeMapper typeMapper) {
        this.properties = properties;
        this.typeMapper = typeMapper;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        TypeCheckMode mode = properties.getMode();
        List<SchemaIssue> issues = new ArrayList<>();

        for (ExpectedTable expected : snapshot.expected().tables()) {
            ActualTable actual = snapshot.actual().table(expected.key());
            if (actual == null) {
                continue;
            }
            for (ExpectedColumn column : expected.columns()) {
                if (!column.typeCheckable()) {
                    continue;
                }
                ActualColumn actualColumn = actual.column(column.name());
                if (actualColumn == null) {
                    continue;
                }
                Optional<Set<String>> allowed = typeMapper.allowed(column.javaType(), mode);
                if (allowed.isEmpty()) {
                    continue;
                }
                if (!allowed.get().contains(actualColumn.dataType())) {
                    issues.add(SchemaIssue.typeMismatch(
                            snapshot.datasource(),
                            expected.key().display(),
                            column.name(),
                            typeMapper.canonicalDataType(column.javaType()),
                            column.javaType() == null ? "null" : column.javaType().getSimpleName(),
                            actualColumn.dataType()));
                }
            }
        }
        return issues;
    }
}
