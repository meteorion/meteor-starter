package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.TypeCheckMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MySqlTypeMapperTest {

    private final MySqlTypeMapper mapper = new MySqlTypeMapper();

    @Test
    void unknownJavaTypeYieldsEmptyOptional() {
        assertThat(mapper.allowed(Object.class, TypeCheckMode.LOOSE)).isEmpty();
        assertThat(mapper.allowed(Object.class, TypeCheckMode.STRICT)).isEmpty();
    }

    @Test
    void strictModeAllowsOnlyCanonicalType() {
        assertThat(mapper.allowed(Long.class, TypeCheckMode.STRICT)).contains(Set.of("bigint"));
        assertThat(mapper.allowed(String.class, TypeCheckMode.STRICT)).contains(Set.of("varchar"));
        assertThat(mapper.allowed(BigDecimal.class, TypeCheckMode.STRICT)).contains(Set.of("decimal"));
    }

    @Test
    void strictModeRejectsWidening() {
        assertThat(mapper.isCompatible(Long.class, "int", TypeCheckMode.STRICT)).isFalse();
        assertThat(mapper.isCompatible(Integer.class, "bigint", TypeCheckMode.STRICT)).isFalse();
    }

    @Test
    void looseModeAllowsSafeWidening() {
        // Java Long 能容纳 int 值
        assertThat(mapper.isCompatible(Long.class, "int", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Long.class, "bigint", TypeCheckMode.LOOSE)).isTrue();
        // Java Integer 不能安全容纳 bigint 值
        assertThat(mapper.isCompatible(Integer.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void looseModeAllowsStringAgainstTextVariants() {
        for (String type : Set.of("varchar", "char", "text", "tinytext", "mediumtext", "longtext", "enum", "set", "json")) {
            assertThat(mapper.isCompatible(String.class, type, TypeCheckMode.LOOSE))
                    .as("String 应兼容 %s", type).isTrue();
        }
    }

    @Test
    void looseModeAllowsBigDecimalAgainstAnyNumeric() {
        for (String type : Set.of("decimal", "numeric", "bigint", "int", "tinyint", "double", "float")) {
            assertThat(mapper.isCompatible(BigDecimal.class, type, TypeCheckMode.LOOSE))
                    .as("BigDecimal 应兼容 %s", type).isTrue();
        }
    }

    @Test
    void numericAndStringAreNotInterchangeable() {
        assertThat(mapper.isCompatible(Long.class, "varchar", TypeCheckMode.LOOSE)).isFalse();
        assertThat(mapper.isCompatible(String.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
        assertThat(mapper.isCompatible(BigDecimal.class, "varchar", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void looseModeAllowsDatetimeAgainstTimestamp() {
        assertThat(mapper.isCompatible(LocalDateTime.class, "datetime", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalDateTime.class, "timestamp", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalDateTime.class, "date", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void dateTypesCoverTheExpectedJavaSet() {
        assertThat(mapper.isCompatible(LocalDate.class, "date", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalTime.class, "time", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(java.util.Date.class, "datetime", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(java.util.Date.class, "date", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Instant.class, "timestamp", TypeCheckMode.LOOSE)).isTrue();
    }

    @Test
    void byteArrayMapsToBlobFamily() {
        for (String type : Set.of("blob", "tinyblob", "mediumblob", "longblob", "varbinary", "binary")) {
            assertThat(mapper.isCompatible(byte[].class, type, TypeCheckMode.LOOSE))
                    .as("byte[] 应兼容 %s", type).isTrue();
        }
        assertThat(mapper.isCompatible(byte[].class, "varchar", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void booleanMapsToTinyint() {
        assertThat(mapper.isCompatible(Boolean.class, "tinyint", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Boolean.class, "bit", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Boolean.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void actualDataTypeComparisonIsCaseInsensitive() {
        assertThat(mapper.isCompatible(Long.class, "BIGINT", TypeCheckMode.LOOSE)).isTrue();
    }

    @Test
    void nullActualTypeIsIncompatible() {
        assertThat(mapper.isCompatible(Long.class, null, TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void canonicalTypeIsExposedForMessages() {
        assertThat(mapper.canonicalDataType(Long.class)).isEqualTo("bigint");
        assertThat(mapper.canonicalDataType(Object.class)).isNull();
    }
}
