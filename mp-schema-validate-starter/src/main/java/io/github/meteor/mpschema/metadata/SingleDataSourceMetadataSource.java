package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 单数据源实现：取 MyBatis-Plus 已注册的全部 {@link TableInfo}，按
 * {@code TableInfo → Configuration → Environment → DataSource} 归属链路
 * 分组为一个 {@link SchemaUnit}。
 *
 * <p>纯读：不调用 {@code TableInfoHelper.initTableInfo}，不写 MP 的进程级全局缓存。
 */
public class SingleDataSourceMetadataSource implements SchemaMetadataSource {

    private final Supplier<List<TableInfo>> tableInfoSupplier;
    private final EntityScanner entityScanner;
    private final List<String> excludeTables;
    private final String datasourceName;

    public SingleDataSourceMetadataSource(Supplier<List<TableInfo>> tableInfoSupplier,
                                          EntityScanner entityScanner,
                                          List<String> excludeTables,
                                          String datasourceName) {
        this.tableInfoSupplier = tableInfoSupplier;
        this.entityScanner = entityScanner;
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
        this.datasourceName = datasourceName;
    }

    @Override
    public List<SchemaUnit> load() {
        List<TableInfo> all = tableInfoSupplier.get();
        if (all == null || all.isEmpty()) {
            return List.of();
        }

        // 按 DataSource 身份分组。单数据源下通常只有一个 key；
        // MP 存在多个 SqlSessionFactory 时，同一 Configuration 复用同一 DataSource。
        Map<DataSource, List<TableInfo>> byDataSource = new LinkedHashMap<>();
        for (TableInfo info : all) {
            if (isExcluded(info)) {
                continue;
            }
            DataSource ds = resolveDataSource(info);
            if (ds == null) {
                continue;
            }
            byDataSource.computeIfAbsent(ds, k -> new ArrayList<>()).add(info);
        }

        List<String> skipped = entityScanner.findMapperLessEntities(all);

        return byDataSource.entrySet().stream()
                .map(e -> new SchemaUnit(datasourceName, e.getKey(), List.copyOf(e.getValue()), skipped))
                .toList();
    }

    /** 表名黑名单比对；比对用不含 schema 前缀的表名，大小写不敏感。 */
    private boolean isExcluded(TableInfo info) {
        if (excludeTables.isEmpty()) {
            return false;
        }
        TableKey key = TableKey.parse(info.getTableName());
        String table = key.table();
        if (table == null) {
            return false;
        }
        for (String excluded : excludeTables) {
            if (table.equalsIgnoreCase(excluded)) {
                return true;
            }
        }
        return false;
    }

    /** 从 TableInfo 的 Configuration 链路取数据源归属。 */
    private static DataSource resolveDataSource(TableInfo info) {
        if (info.getConfiguration() == null || info.getConfiguration().getEnvironment() == null) {
            return null;
        }
        return info.getConfiguration().getEnvironment().getDataSource();
    }
}
