package io.github.meteor.mpschema.metadata;

/**
 * 期望存在的一个列。
 *
 * @param name          列名
 * @param javaType      实体属性的 Java 类型（原始类型已归一化为包装类）
 * @param typeCheckable 是否参与类型比对；实体声明了自定义 typeHandler 时为 false
 *                      （该类列通常是 JSON，无法从 Java 类型可靠反推 MySQL 类型）
 */
public record ExpectedColumn(String name, Class<?> javaType, boolean typeCheckable) {
}
