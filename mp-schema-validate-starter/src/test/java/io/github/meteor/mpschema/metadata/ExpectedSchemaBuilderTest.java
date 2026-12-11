package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.github.meteor.mpschema.fixtures.TableInfoFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExpectedSchemaBuilderTest {

    private ExpectedSchemaBuilder builder;

    @BeforeEach
    void setUp() {
        builder = new ExpectedSchemaBuilder();
    }

    private ExpectedTable buildOne(Class<?> entityClass) {
        TableInfo info = TableInfoFixtures.tableInfo(entityClass);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of());
        assertThat(schema.tables()).hasSize(1);
        return schema.tables().get(0);
    }

    private ExpectedColumn column(ExpectedTable table, String name) {
        return table.columns().stream()
                .filter(c -> name.equals(c.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("列未找到: " + name + "，实际=" + table.columns()));
    }

    @Test
    void keyColumnIsIncludedEvenThoughNotInFieldList() {
        // 实测事实：TableInfo#getFieldList() 不含主键字段
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        assertThat(info.getFieldList())
                .extracting(com.baomidou.mybatisplus.core.metadata.TableFieldInfo::getColumn)
                .doesNotContain("id");

        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name)
                .contains("id", "user_name", "amount");
    }

    @Test
    void idColumnUsesKeyType() {
        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(column(table, "id").javaType()).isEqualTo(Long.class);
    }

    @Test
    void existFalseFieldIsAbsent() {
        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).doesNotContain("notAColumn");
    }

    @Test
    void selectFalseFieldIsStillValidated() {
        ExpectedTable table = buildOne(TableInfoFixtures.SelectFalse.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).contains("hidden");
        assertThat(column(table, "hidden").typeCheckable()).isTrue();
    }

    @Test
    void entityWithoutTableIdProducesNoIdColumn() {
        ExpectedTable table = buildOne(TableInfoFixtures.NoId.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).containsExactly("code");
    }

    @Test
    void primitiveTypesAreBoxed() {
        ExpectedTable table = buildOne(TableInfoFixtures.Primitives.class);

        assertThat(column(table, "id").javaType()).isEqualTo(Long.class);
        assertThat(column(table, "flag").javaType()).isEqualTo(Boolean.class);
    }

    @Test
    void customTypeHandlerMakesColumnNotTypeCheckable() {
        ExpectedTable table = buildOne(TableInfoFixtures.WithTypeHandler.class);

        assertThat(column(table, "payload").typeCheckable()).isFalse();
        assertThat(column(table, "id").typeCheckable()).isTrue();
    }

    @Test
    void schemaFromTableNameIsParsedIntoKey() {
        ExpectedTable table = buildOne(TableInfoFixtures.WithSchema.class);

        assertThat(table.key().schema()).isEqualTo("other_db");
        assertThat(table.key().table()).isEqualTo("t_schema");
    }

    @Test
    void skippedEntitiesAreCarriedThrough() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of("com.x.Ghost"));

        assertThat(schema.datasource()).isEqualTo("default");
        assertThat(schema.skippedEntities()).containsExactly("com.x.Ghost");
    }

    @Test
    void tableKeysAreExposedForReading() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of());

        assertThat(schema.tableKeys()).hasSize(1);
        // Normal 未标 @TableName，MP 按下划线策略推导为 "normal"（已实测）
        assertThat(schema.tableKeys().get(0).table()).isEqualTo("normal");
    }
}
