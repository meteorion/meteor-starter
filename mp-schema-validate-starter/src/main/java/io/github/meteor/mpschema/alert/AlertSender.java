package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.issue.SchemaIssue;

import java.util.List;

/**
 * 预警渠道。
 *
 * <p>扩展方式：注册为 Spring Bean，{@code type()} 与配置
 * {@code mp.schema-validate.alert.type} 匹配者被选中。
 *
 * <p>实现必须自行吞掉所有异常 —— 预警是旁路，不能成为新的故障点。
 */
public interface AlertSender {

    /** 渠道类型名。 */
    String type();

    /** 发送预警。实现不得抛出异常。 */
    void send(List<SchemaIssue> issues);
}
