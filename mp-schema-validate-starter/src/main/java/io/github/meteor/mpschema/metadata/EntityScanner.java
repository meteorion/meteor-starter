package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 识别「有 {@code @TableName} 但没有 Mapper 引用」的实体。
 *
 * <p>这些实体不会出现在 {@code TableInfoHelper} 的注册表中，因而不参与校验，
 * 只记录以便使用者排查。刻意不调用 {@code TableInfoHelper.initTableInfo} 去补齐 ——
 * 那会写入 MP 的进程级全局缓存，在多数据源下污染其他数据源的视图。
 *
 * <p>局限：{@code @TableName} 的 value 留空（例如只写 {@code autoResultMap = true}）时，
 * MP 按类名推导表名，而注解本身只给出空串。此类实体一律视为「可能已注册」而跳过，
 * 不做 mapper-less 上报 —— 代价是漏报，收益是不产生误报。
 *
 * <p>条件注解（{@code @Profile} / {@code @Conditional}）按传入的 {@link Environment} 求值；
 * 传 null 时退回扫描器自带的 {@code StandardEnvironment}（无激活 profile）。
 */
public class EntityScanner {

    private final List<String> basePackages;
    private final List<String> excludeTables;
    private final Environment environment;

    public EntityScanner(List<String> basePackages, List<String> excludeTables) {
        this(basePackages, excludeTables, null);
    }

    public EntityScanner(List<String> basePackages, List<String> excludeTables, Environment environment) {
        this.basePackages = basePackages == null ? List.of() : List.copyOf(basePackages);
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
        this.environment = environment;
    }

    /** 返回未注册的实体类全名，已排序以保证日志确定性。 */
    public List<String> findMapperLessEntities(List<TableInfo> registered) {
        if (basePackages.isEmpty()) {
            return List.of();
        }

        Set<String> registeredTables = registered.stream()
                .map(TableInfo::getTableName)
                .filter(java.util.Objects::nonNull)
                .map(TableKey::parse)
                .map(TableKey::table)
                .filter(java.util.Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        Set<String> excluded = excludeTables.stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        Set<String> result = new TreeSet<>();
        var provider = new ClassPathScanningCandidateComponentProvider(false);
        if (environment != null) {
            // 条件注解（@Profile / @Conditional）必须按【本次启动】的环境求值；
            // 否则扫描器自带的 StandardEnvironment 永远没有激活的 profile，
            // 真实存在的实体会被静默漏报。
            provider.setEnvironment(environment);
        }
        provider.addIncludeFilter((metadataReader, factory) ->
                metadataReader.getAnnotationMetadata().hasAnnotation(TableName.class.getName()));

        for (String basePackage : basePackages) {
            for (BeanDefinition definition : provider.findCandidateComponents(basePackage)) {
                String className = definition.getBeanClassName();
                if (className == null) {
                    continue;
                }
                TableName annotation = readTableName(className);
                if (annotation == null) {
                    continue;
                }
                TableKey key = TableKey.parse(annotation.value());
                String table = key.table() == null ? null : key.table().trim().toLowerCase();
                if (table == null || table.isEmpty()) {
                    // 注解 value 留空时 MP 会按类名推导表名（实测 AutoResultMapDefault → auto_result_map_default），
                    // 该推导还受全局 tablePrefix / tableUnderline 配置影响，不写 MP 全局缓存就无法复现。
                    // 既然无法判定，就按「已注册」处理而跳过：宁可漏报，也不能把已注册实体误报成 mapper-less。
                    continue;
                }
                if (registeredTables.contains(table) || excluded.contains(table)) {
                    continue;
                }
                result.add(className);
            }
        }
        return List.copyOf(result);
    }

    /** 反射读取 @TableName；读不到时返回 null（类可能因缺少依赖无法加载）。 */
    private static TableName readTableName(String className) {
        try {
            Class<?> type = Class.forName(className, false, EntityScanner.class.getClassLoader());
            return type.getAnnotation(TableName.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
