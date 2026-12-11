package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.SchemaIssue;

import java.util.List;

/**
 * 一类校验。
 *
 * <p>扩展方式：注册为 Spring Bean 即可被自动发现；用 {@code type()} 作为
 * {@code mp.schema-validate.checks} 的开关键。
 */
public interface SchemaValidator {

    /** 类型名，同时用于配置开关。 */
    String type();

    /** 执行校验。实现不抛异常；抛出的异常由 runner 兜底转成 issue。 */
    List<SchemaIssue> validate(SchemaSnapshot snapshot);
}
