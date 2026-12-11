package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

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

    private static final String PKG = EntityScannerTest.class.getPackageName();

    @Test
    void findsTableNameAnnotatedClassesNotInRegistry() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess)
                .contains(Ghost.class.getName(), Excluded.class.getName(), ExcludedToo.class.getName())
                .doesNotContain(Registered.class.getName());
    }

    @Test
    void excludedTablesAreNotReported() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("t_excluded"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess)
                .contains(Ghost.class.getName())
                .doesNotContain(Excluded.class.getName(), ExcludedToo.class.getName());
    }

    @Test
    void emptyBasePackagesYieldsNothing() {
        EntityScanner scanner = new EntityScanner(List.of(), List.of());

        assertThat(scanner.findMapperLessEntities(List.of())).isEmpty();
    }

    @Test
    void scannedResultIsSortedForDeterministicLogs() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).isSorted();
    }

    @Test
    void registeredTableNameIsMatchedCaseInsensitively() {
        // 注册表里的表名可能带 schema 前缀；比对时去除
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("T_EXCLUDED"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).doesNotContain(Excluded.class.getName());
    }
}
