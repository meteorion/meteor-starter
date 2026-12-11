package io.github.meteor.mpschema.fixtures;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * 用内存 Configuration + 代理 DataSource 构造真实 TableInfo，无需数据库。
 *
 * <p>刻意放在 {@code metadata} 之外：{@code EntityScannerTest} 会扫描整个
 * {@code metadata} 测试包来验证「未注册实体」的识别，本类的探针实体若混在同一包内，
 * 会让断言在「扫描器漏掉目标类」时仍然通过。
 */
public final class TableInfoFixtures {

    /**
     * 全类共用一个 Configuration 与一个代理 DataSource。
     *
     * <p>实测依据：{@code initTableInfo} 在**同一** Configuration 下对同一实体重复调用
     * 返回同一个实例，且 DataSource 相同；换 Configuration 会重新初始化并**替换**
     * MP 全局缓存里的条目（连带换掉 DataSource）。而
     * {@code SingleDataSourceMetadataSource} 是按 DataSource 身份分组的 ——
     * 若每个夹具调用都新建 Configuration，多个实体会被拆成多个 SchemaUnit，
     * 与生产环境（一个 SqlSessionFactory 一个 DataSource）不符。
     */
    private static final MapperBuilderAssistant SHARED_ASSISTANT = assistant();

    private TableInfoFixtures() {
    }

    /** 为实体类构造（并注册进 MP 全局缓存）真实的 TableInfo。 */
    public static TableInfo tableInfo(Class<?> entityClass) {
        return TableInfoHelper.initTableInfo(SHARED_ASSISTANT, entityClass);
    }

    /** 批量构造，同属一个 SchemaUnit。 */
    public static List<TableInfo> tableInfos(Class<?>... entityClasses) {
        List<TableInfo> result = new ArrayList<>(entityClasses.length);
        for (Class<?> entityClass : entityClasses) {
            result.add(tableInfo(entityClass));
        }
        return List.copyOf(result);
    }

    /** 本夹具使用的代理 DataSource，供断言归属用。 */
    public static DataSource sharedDataSource() {
        return SHARED_ASSISTANT.getConfiguration().getEnvironment().getDataSource();
    }

    public static MapperBuilderAssistant assistant() {
        DataSource proxy = stubDataSource();
        Configuration configuration = new Configuration(
                new Environment("fixture", new JdbcTransactionFactory(), proxy));
        return new MapperBuilderAssistant(configuration, "fixture");
    }

    /**
     * 一个可安全用作 Map key 的 DataSource 桩。
     *
     * <p>不能简单写 {@code (p, m, a) -> null}：JDK 代理会把 null 原样返回，
     * 而 {@code hashCode()} 与 {@code equals()} 返回原始类型 int / boolean，
     * 拆箱时立刻 NPE。而 {@code SingleDataSourceMetadataSource} 正是按
     * DataSource 身份分组的（用它做 HashMap 的 key），所以必须让这两个方法
     * 返回可用值，其余返回类型为原始类型的方法返回默认值。
     */
    public static DataSource stubDataSource() {
        Object[] self = new Object[1];
        DataSource proxy = (DataSource) Proxy.newProxyInstance(
                TableInfoFixtures.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (p, method, args) -> {
                    String name = method.getName();
                    switch (name) {
                        case "hashCode":
                            return System.identityHashCode(self[0]);
                        case "equals":
                            return self[0] == args[0];
                        case "toString":
                            return "TableInfoFixtures-stub-datasource";
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
        self[0] = proxy;
        return proxy;
    }

    /** 原始类型返回默认值，其余返回 null。 */
    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == void.class) {
            return null;
        }
        if (type == char.class) {
            return (char) 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        return 0;
    }

    // ---- 供各测试内部类使用的探针实体 ----

    /** 普通实体：主键 + 若干列 + exist=false 列。 */
    public static class Normal {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField("user_name")
        private String userName;
        @com.baomidou.mybatisplus.annotation.TableField("amount")
        private java.math.BigDecimal amount;
        @com.baomidou.mybatisplus.annotation.TableField(exist = false)
        private String notAColumn;
    }

    /** 无 @TableId。 */
    public static class NoId {
        @com.baomidou.mybatisplus.annotation.TableField("code")
        private String code;
    }

    /** 原始类型主键与属性。 */
    public static class Primitives {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private long id;
        @com.baomidou.mybatisplus.annotation.TableField("flag")
        private boolean flag;
    }

    /** 带自定义 typeHandler 的列。 */
    public static class WithTypeHandler {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField(
                value = "payload",
                typeHandler = org.apache.ibatis.type.StringTypeHandler.class)
        private String payload;
    }

    /** 显式指定 schema。 */
    @com.baomidou.mybatisplus.annotation.TableName(value = "t_schema", schema = "other_db")
    public static class WithSchema {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
    }

    /** @TableField(select = false)：列仍应参与校验。 */
    public static class SelectFalse {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField(value = "hidden", select = false)
        private String hidden;
    }
}
