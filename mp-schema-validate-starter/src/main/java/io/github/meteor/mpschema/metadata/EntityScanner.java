package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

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
 */
public class EntityScanner {

    private final List<String> basePackages;
    private final List<String> excludeTables;

    public EntityScanner(List<String> basePackages, List<String> excludeTables) {
        this.basePackages = basePackages == null ? List.of() : List.copyOf(basePackages);
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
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
                String table = key.table() == null ? null : key.table().toLowerCase();
                if (table == null || registeredTables.contains(table) || excluded.contains(table)) {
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
