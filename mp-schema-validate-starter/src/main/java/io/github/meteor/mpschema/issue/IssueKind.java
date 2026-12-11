package io.github.meteor.mpschema.issue;

/** 校验问题的种类。 */
public enum IssueKind {

    /** 实体映射的表在数据库中不存在。 */
    TABLE_MISSING("表不存在"),

    /** 实体映射的列在数据库表中不存在。 */
    COLUMN_MISSING("字段缺失"),

    /** 列存在但数据库类型与 Java 类型不兼容。 */
    TYPE_MISMATCH("类型不匹配"),

    /** 读取数据库结构失败（连接、权限、SQL 错误）。 */
    READ_FAILURE("读取失败"),

    /** 某个校验器自身抛异常。 */
    VALIDATOR_FAILURE("校验器异常");

    private final String label;

    IssueKind(String label) {
        this.label = label;
    }

    /** 用于预警消息的中文标签。 */
    public String label() {
        return label;
    }
}
