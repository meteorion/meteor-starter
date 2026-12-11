package io.github.meteor.mpschema.issue;

import java.util.List;

/**
 * schema 校验未通过且 fail-fast=true 时抛出。
 *
 * <p>该异常自 {@code SmartInitializingSingleton#afterSingletonsInstantiated()} 抛出后，
 * 会传出 {@code SpringApplication.run()}，使进程以非零状态退出。
 */
public class SchemaValidateException extends RuntimeException {

    private final transient List<SchemaIssue> issues;

    public SchemaValidateException(List<SchemaIssue> issues) {
        super(buildMessage(issues));
        this.issues = List.copyOf(issues);
    }

    public List<SchemaIssue> issues() {
        return issues;
    }

    private static String buildMessage(List<SchemaIssue> issues) {
        StringBuilder sb = new StringBuilder("Schema 校验未通过，共 ")
                .append(issues.size()).append(" 个问题：");
        int shown = Math.min(issues.size(), 10);
        for (int i = 0; i < shown; i++) {
            SchemaIssue issue = issues.get(i);
            sb.append("\n  - [").append(issue.kind().label()).append("] ");
            if (issue.table() != null) {
                sb.append(issue.table());
                if (issue.column() != null) {
                    sb.append('.').append(issue.column());
                }
                sb.append(' ');
            }
            sb.append(issue.detail());
        }
        if (issues.size() > shown) {
            sb.append("\n  ... 另有 ").append(issues.size() - shown).append(" 个问题");
        }
        return sb.toString();
    }
}
