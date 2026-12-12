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
 *
 * <p>诊断兜底：注册表为空（实体一个都没被 MP 识别）或实体无法归属数据源时，
 * 若调用方提供了 {@code fallbackDataSource}，仍会产出一个「零张表」的单元，
 * 从而把 mapper-less 实体记录带下去。否则这些实体只会被静默丢弃。
 */
public class SingleDataSourceMetadataSource implements SchemaMetadataSource {

    private final Supplier<List<TableInfo>> tableInfoSupplier;
    private final EntityScanner entityScanner;
    private final List<String> excludeTables;
    private final String datasourceName;
    private final DataSource fallbackDataSource;

    /** 不提供回退数据源：注册表为空时无法读取实际结构，因而不产出单元。 */
    public SingleDataSourceMetadataSource(Supplier<List<TableInfo>> tableInfoSupplier,
                                          EntityScanner entityScanner,
                                          List<String> excludeTables,
                                          String datasourceName) {
        this(tableInfoSupplier, entityScanner, excludeTables, datasourceName, null);
    }

    /**
     * @param fallbackDataSource 注册表为空、或实体的 Configuration 链路取不到数据源时使用的数据源；
     *                           为 {@code null} 则这些实体不产出任何诊断
     */
    public SingleDataSourceMetadataSource(Supplier<List<TableInfo>> tableInfoSupplier,
                                          EntityScanner entityScanner,
                                          List<String> excludeTables,
                                          String datasourceName,
                                          DataSource fallbackDataSource) {
        this.tableInfoSupplier = tableInfoSupplier;
        this.entityScanner = entityScanner;
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
        this.datasourceName = datasourceName;
        this.fallbackDataSource = fallbackDataSource;
    }

    @Override
    public List<SchemaUnit> load() {
        List<TableInfo> all = tableInfoSupplier.get();
        if (all == null) {
            all = List.of();
        }

        // 按 DataSource 身份分组。单数据源下通常只有一个 key；
        // MP 存在多个 SqlSessionFactory 时，同一 Configuration 复用同一 DataSource。
        List<TableInfo> kept = new ArrayList<>();
        Map<DataSource, List<TableInfo>> byDataSource = new LinkedHashMap<>();
        for (TableInfo info : all) {
            if (isExcluded(info)) {
                continue;
            }
            kept.add(info);
            DataSource ds = resolveDataSource(info);
            if (ds == null) {
                continue;
            }
            byDataSource.computeIfAbsent(ds, k -> new ArrayList<>()).add(info);
        }

        // 扫描必须无条件执行：注册表为空正是「实体全都没被 MP 识别」这个最该报的场景，
        // 在此处提前返回会让该诊断彻底消失。
        List<String> skipped = entityScanner.findMapperLessEntities(all);

        if (byDataSource.isEmpty()) {
            if (fallbackDataSource == null || (kept.isEmpty() && skipped.isEmpty())) {
                return List.of();
            }
            return List.of(new SchemaUnit(datasourceName, fallbackDataSource, List.copyOf(kept), skipped));
        }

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

    /**
     * 从 TableInfo 的 Configuration 链路取数据源归属。
     *
     * <p>{@code TableInfo#getConfiguration()} 自 MyBatis-Plus 3.5.3.2 起被标记为
     * {@code @Deprecated}，但官方没有提供替代 API：{@code configuration} 字段无 setter，
     * 只能由 {@link TableInfo} 唯一的构造器注入，且 MP 自身在
     * {@code TableInfoHelper#initTableInfo} 里仍在使用它。
     *
     * <p>javadoc 的约定是「初始化阶段可以使用一下，后期尽量避免在容器初始化完成之后再继续
     * 调用此方法」——本方法只在 {@code afterSingletonsInstantiated()} 期间执行一次，
     * 此时 {@code refresh()} 尚未返回，属于初始化阶段，落在允许的窗口内。
     */
    @SuppressWarnings("deprecation")
    private static DataSource resolveDataSource(TableInfo info) {
        if (info.getConfiguration() == null || info.getConfiguration().getEnvironment() == null) {
            return null;
        }
        return info.getConfiguration().getEnvironment().getDataSource();
    }
}
