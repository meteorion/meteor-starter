package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SingleDataSourceMetadataSourceTest {

    private final EntityScanner noOpScanner = new EntityScanner(List.of(), List.of()) {
        @Override
        public List<String> findMapperLessEntities(List<TableInfo> registered) {
            return List.of("com.x.Ghost");
        }
    };

    @Test
    void groupsRegisteredTableInfosIntoOneUnitForSingleDataSource() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of(), "default");

        List<SchemaUnit> units = source.load();

        assertThat(units).hasSize(1);
        assertThat(units.get(0).name()).isEqualTo("default");
        assertThat(units.get(0).tables()).containsExactly(a);
        assertThat(units.get(0).skippedEntities()).containsExactly("com.x.Ghost");
    }

    @Test
    void dataSourceIsTakenFromTableInfoConfigurationChain() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of(), "default");

        DataSource expected = a.getConfiguration().getEnvironment().getDataSource();

        assertThat(source.load().get(0).dataSource()).isSameAs(expected);
    }

    @Test
    void noRegisteredEntitiesYieldsNoUnits() {
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(List::of, noOpScanner, List.of(), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void excludedTablesAreRemovedFromValidation() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        // Normal 未标 @TableName，MP 推出的表名是 "normal"（已实测）
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of("normal"), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void exclusionIsCaseInsensitive() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of("NORMAL"), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void schemaQualifiedTableIsExcludedByBareTableName() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.WithSchema.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(info), noOpScanner, List.of("t_schema"), "default");

        assertThat(source.load()).isEmpty();
    }
}
