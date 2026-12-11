package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 一个数据源的期望结构。
 *
 * @param datasource     数据源名，用于日志与预警消息
 * @param tables         期望的表
 * @param skippedEntities mapper-less 实体（有 @TableName 但无 Mapper 引用），仅记录不校验
 */
public record ExpectedSchema(String datasource, List<ExpectedTable> tables, List<String> skippedEntities) {

    public List<TableKey> tableKeys() {
        return tables.stream().map(ExpectedTable::key).toList();
    }
}
