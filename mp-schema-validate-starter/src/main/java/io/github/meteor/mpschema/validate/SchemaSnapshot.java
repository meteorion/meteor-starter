package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.metadata.ExpectedSchema;

/**
 * 一个数据源的「期望 vs 实际」配对快照。
 *
 * <p>只在一个数据源的两侧都成功获取后构造；读库失败由
 * {@code SchemaValidateRunner} 直接转成 issue，不进入校验器。
 */
public record SchemaSnapshot(String datasource, ExpectedSchema expected, ActualSchema actual) {
}
