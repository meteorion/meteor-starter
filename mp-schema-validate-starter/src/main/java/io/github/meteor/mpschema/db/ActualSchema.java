package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import java.util.Map;

/** 一个数据源实际读到的结构。 */
public record ActualSchema(String datasource, Map<TableKey, ActualTable> tables) {

    public ActualTable table(TableKey key) {
        return tables.get(key);
    }

    public boolean hasTable(TableKey key) {
        return tables.containsKey(key);
    }
}
