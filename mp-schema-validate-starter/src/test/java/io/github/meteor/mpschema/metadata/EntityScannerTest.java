package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.github.meteor.mpschema.fixtures.TableInfoFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntityScannerTest {

    @TableName("t_registered")
    static class Registered {
    }

    @TableName("t_ghost")
    static class Ghost {
    }

    @TableName("t_excluded")
    static class Excluded {
    }

    @TableName("t_excluded")
    static class ExcludedToo {
    }

    /** value 留空、只写 autoResultMap：MP 会从类名推导表名，而注解 value 是空串。 */
    @TableName(autoResultMap = true)
    static class AutoResultMapDefault {
    }

    /** 只在 prod profile 下存在的实体：扫描器必须按【应用环境】判定条件注解。 */
    @TableName("t_profile_gated")
    @Profile("prod")
    static class ProfileGated {
    }

    private static final String PKG = EntityScannerTest.class.getPackageName();

    @Test
    void findsTableNameAnnotatedClassesNotInRegistry() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of(), new StandardEnvironment());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        // 全量断言：本包内带 @TableName 的夹具只有下面这几个，
        // 扫描器漏掉任何一个都会失败（原先用 contains 会放过漏扫）。
        assertThat(mapperLess)
                .containsExactly(Excluded.class.getName(), ExcludedToo.class.getName(), Ghost.class.getName());
    }

    @Test
    void excludedTablesAreNotReported() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("t_excluded"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).containsExactly(Ghost.class.getName());
    }

    @Test
    void exclusionIsCaseInsensitive() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("T_EXCLUDED"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).containsExactly(Ghost.class.getName());
    }

    @Test
    void registeredTableNameIsMatchedCaseInsensitively() {
        // 注册表里的表名可能带 schema 前缀、大小写也可能与注解不同；比对时归一化
        TableInfo registered = mock(TableInfo.class);
        when(registered.getTableName()).thenReturn("T_REGISTERED");

        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of(), new StandardEnvironment());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess)
                .containsExactly(Excluded.class.getName(), ExcludedToo.class.getName(), Ghost.class.getName());
    }

    @Test
    void blankTableNameValueIsNotReportedEvenWhenRegistered() {
        // 回归：@TableName(autoResultMap = true) 的 value 是空串，而 MP 按类名推导出表名。
        // 若扫描器拿空串去比对，就会把「已注册实体」误报成 mapper-less。
        TableInfo autoResultMap = TableInfoFixtures.tableInfo(AutoResultMapDefault.class);
        assertThat(autoResultMap.getTableName()).isEqualTo("auto_result_map_default");
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);

        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of(), new StandardEnvironment());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered, autoResultMap));

        assertThat(mapperLess)
                .containsExactly(Excluded.class.getName(), ExcludedToo.class.getName(), Ghost.class.getName());
    }

    @Test
    void profileGatedEntityIsReportedWhenItsProfileIsActive() {
        // 回归：扫描器原先把条件注解放在自己 new 的 StandardEnvironment 上求值（永远没有
        // 激活的 profile），于是「本次启动里真实存在的实体」被漏报成不存在。
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");

        List<String> mapperLess = new EntityScanner(List.of(PKG), List.of(), environment)
                .findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).containsExactly(
                Excluded.class.getName(), ExcludedToo.class.getName(), Ghost.class.getName(),
                ProfileGated.class.getName());
    }

    @Test
    void profileGatedEntityIsSkippedWhenItsProfileIsInactive() {
        // 反向保证：profile 未激活时该实体不属于本次启动，不应报成 mapper-less。
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);

        List<String> mapperLess = new EntityScanner(List.of(PKG), List.of(), new StandardEnvironment())
                .findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).doesNotContain(ProfileGated.class.getName());
    }

    @Test
    void emptyBasePackagesYieldsNothing() {
        EntityScanner scanner = new EntityScanner(List.of(), List.of(), new StandardEnvironment());

        assertThat(scanner.findMapperLessEntities(List.of())).isEmpty();
    }

    @Test
    void scannedResultIsSortedForDeterministicLogs() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of(), new StandardEnvironment());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).isSorted();
    }
}
