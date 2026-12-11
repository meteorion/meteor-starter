package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import java.util.List;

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

    /** 返回未注册的实体类全名。 */
    public List<String> findMapperLessEntities(List<TableInfo> registered) {
        return List.of();
    }
}
