package io.github.meteor.mpschema.config;

/** Java 类型与 MySQL 类型的比对严格程度。 */
public enum TypeCheckMode {

    /**
     * 宽松：允许安全宽化（Java 侧能无歧义容纳数据库侧的值），
     * 例如 Java {@code Long} 对数据库 {@code int} 视为兼容。
     */
    LOOSE,

    /** 严格：数据库类型必须等于该 Java 类型的唯一规范类型。 */
    STRICT
}
