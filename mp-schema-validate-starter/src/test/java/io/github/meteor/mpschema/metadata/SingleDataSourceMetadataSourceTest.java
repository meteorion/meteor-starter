package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.github.meteor.mpschema.fixtures.TableInfoFixtures;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
    void emptyRegistryStillProducesUnitWhenFallbackDataSourceKnown() {
        // 注册表为空 = 实体一个都没被 MP 识别，正是最该报的场景。
        // 扫描器必须被调用，且结果要能带出去。
        DataSource fallback = TableInfoFixtures.stubDataSource();
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(List::of, noOpScanner, List.of(), "default", fallback);

        List<SchemaUnit> units = source.load();

        assertThat(units).hasSize(1);
        assertThat(units.get(0).name()).isEqualTo("default");
        assertThat(units.get(0).dataSource()).isSameAs(fallback);
        assertThat(units.get(0).tables()).isEmpty();
        assertThat(units.get(0).skippedEntities()).containsExactly("com.x.Ghost");
    }

    @Test
    void emptyRegistryWithNothingSkippedYieldsNoUnits() {
        EntityScanner silentScanner = new EntityScanner(List.of(), List.of()) {
            @Override
            public List<String> findMapperLessEntities(List<TableInfo> registered) {
                return List.of();
            }
        };
        SingleDataSourceMetadataSource source = new SingleDataSourceMetadataSource(
                List::of, silentScanner, List.of(), "default", TableInfoFixtures.stubDataSource());

        assertThat(source.load()).isEmpty();
    }

    @Test
    void tableInfoWithoutDataSourceChainFallsBackToGivenDataSource() {
        // Configuration 链路取不到数据源（环境缺失）时，不能把实体悄悄丢掉
        TableInfo orphan = mock(TableInfo.class);
        when(orphan.getTableName()).thenReturn("t_orphan");
        when(orphan.getConfiguration()).thenReturn(null);
        DataSource fallback = TableInfoFixtures.stubDataSource();

        SingleDataSourceMetadataSource source = new SingleDataSourceMetadataSource(
                () -> List.of(orphan), noOpScanner, List.of(), "default", fallback);

        List<SchemaUnit> units = source.load();

        assertThat(units).hasSize(1);
        assertThat(units.get(0).dataSource()).isSameAs(fallback);
        assertThat(units.get(0).tables()).containsExactly(orphan);
        assertThat(units.get(0).skippedEntities()).containsExactly("com.x.Ghost");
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
