package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 产出「数据源 + 其承载实体」列表。
 *
 * <p>一期只有单数据源实现。二期接入多数据源（MP 多 SqlSessionFactory 或
 * dynamic-datasource）时新增实现类即可，无需改动本接口或下游组件。
 */
@FunctionalInterface
public interface SchemaMetadataSource {

    List<SchemaUnit> load();
}
