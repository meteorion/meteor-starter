package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import javax.sql.DataSource;
import java.util.List;

/**
 * 一个数据源的校验单元：数据源本身，加上它承载的实体元数据。
 *
 * @param name            数据源名，用于日志与预警消息
 * @param dataSource      用于读取实际表结构
 * @param tables          归属该数据源的实体元数据
 * @param skippedEntities mapper-less 实体全名，仅记录
 */
public record SchemaUnit(String name,
                         DataSource dataSource,
                         List<TableInfo> tables,
                         List<String> skippedEntities) {
}
