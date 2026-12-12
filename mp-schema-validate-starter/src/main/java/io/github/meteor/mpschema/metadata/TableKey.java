package io.github.meteor.mpschema.metadata;

/**
 * 一张表的定位：可选的 schema + 表名。
 *
 * <p>MyBatis-Plus 的 {@code TableInfo#getTableName()} 在实体标注了
 * {@code @TableName(schema = "x")} 时返回 {@code "x.表名"}，故此处的 parse
 * 负责按第一个 {@code .} 拆分，并去除反引号。
 */
public record TableKey(String schema, String table) {

    /** 从 MyBatis-Plus 的表名字符串解析。容忍 null / 空白 / 反引号。 */
    public static TableKey parse(String rawTableName) {
        if (rawTableName == null) {
            return new TableKey(null, null);
        }
        String cleaned = rawTableName.trim();
        int dot = cleaned.indexOf('.');
        if (dot < 0) {
            return new TableKey(null, unquote(cleaned));
        }
        String schema = unquote(cleaned.substring(0, dot).trim());
        String table = unquote(cleaned.substring(dot + 1).trim());
        return new TableKey(schema.isEmpty() ? null : schema, table);
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("`") && s.endsWith("`")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    /** 用于日志与预警消息的展示名。 */
    public String display() {
        return schema == null ? table : schema + "." + table;
    }
}
