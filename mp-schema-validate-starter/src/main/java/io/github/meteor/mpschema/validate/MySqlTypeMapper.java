package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.TypeCheckMode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Java 类型 → 允许的 MySQL {@code DATA_TYPE} 集合。
 *
 * <p>比对的是 {@code DATA_TYPE}（如 {@code bigint}），不含长度与精度 ——
 * MyBatis-Plus 的 {@code TableInfo} 不保留 Java 侧长度信息，无法校验长度。
 *
 * <p>映射表未命中的 Java 类型返回空 {@link Optional}，表示「不知道」而非「不兼容」，
 * 由调用方跳过并记 info 日志，避免枚举类型、自定义值对象造成误报。
 */
public class MySqlTypeMapper {

    /** 每个 Java 类型的规范（strict）类型 + 宽松（loose）可接受集合。 */
    private static final Map<Class<?>, Mapping> MAPPINGS = new LinkedHashMap<>();

    private record Mapping(String canonical, Set<String> loose) {
    }

    private static void put(Class<?> javaType, String canonical, String... looseExtras) {
        Set<String> loose = new LinkedHashSet<>();
        loose.add(canonical);
        for (String extra : looseExtras) {
            loose.add(extra);
        }
        MAPPINGS.put(javaType, new Mapping(canonical, Set.copyOf(loose)));
    }

    static {
        put(Long.class, "bigint", "int", "mediumint", "smallint", "tinyint");
        put(Integer.class, "int", "mediumint", "smallint", "tinyint");
        put(Short.class, "smallint", "tinyint");
        put(Byte.class, "tinyint");
        put(Boolean.class, "tinyint", "bit");
        put(BigDecimal.class, "decimal",
                "numeric", "bigint", "int", "mediumint", "smallint", "tinyint", "double", "float");
        put(Double.class, "double", "float", "decimal", "numeric");
        put(Float.class, "float");
        put(String.class, "varchar",
                "char", "text", "tinytext", "mediumtext", "longtext", "enum", "set", "json");
        put(LocalDate.class, "date");
        put(LocalTime.class, "time");
        put(LocalDateTime.class, "datetime", "timestamp");
        put(Date.class, "datetime", "timestamp", "date", "time");
        put(Instant.class, "datetime", "timestamp");
        put(OffsetDateTime.class, "datetime", "timestamp");
        put(ZonedDateTime.class, "datetime", "timestamp");
        put(byte[].class, "blob", "tinyblob", "mediumblob", "longblob", "varbinary", "binary");
    }

    /** 该 Java 类型允许出现的 MySQL {@code DATA_TYPE} 集合；未知类型返回空。 */
    public Optional<Set<String>> allowed(Class<?> javaType, TypeCheckMode mode) {
        Mapping mapping = MAPPINGS.get(javaType);
        if (mapping == null) {
            return Optional.empty();
        }
        if (mode == TypeCheckMode.STRICT) {
            return Optional.of(Set.of(mapping.canonical()));
        }
        return Optional.of(mapping.loose());
    }

    /** 该 Java 类型的规范 MySQL 类型，用于预警消息展示；未知类型返回 null。 */
    public String canonicalDataType(Class<?> javaType) {
        Mapping mapping = MAPPINGS.get(javaType);
        return mapping == null ? null : mapping.canonical();
    }

    /** 实际类型是否可接受。未知 Java 类型或 null 实际类型一律判为不兼容。 */
    public boolean isCompatible(Class<?> javaType, String actualDataType, TypeCheckMode mode) {
        if (actualDataType == null) {
            return false;
        }
        return allowed(javaType, mode)
                .map(set -> set.contains(actualDataType.toLowerCase()))
                .orElse(false);
    }
}
