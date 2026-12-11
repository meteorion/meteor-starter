package io.github.meteor.mpschema.it;

import io.github.meteor.mpschema.autoconfigure.SchemaValidateAutoConfiguration;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.fixtures.TableInfoFixtures;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 实证：fail-fast=true 时，SmartInitializingSingleton 抛出的异常会传出
 * SpringApplication.run()，进程无法完成启动。
 *
 * <p>刻意不使用 @SpringBootTest —— 需要观察的就是 run() 本身的抛出行为。
 *
 * <p>两个独立的应用配置，不用继承：@Configuration 子类覆写父类 @Bean 方法会导致
 * 同名 BeanDefinition 冲突（Spring Boot 默认禁止 Bean 覆盖）。
 *
 * <p>与计划的一处偏差：夹具类的包名是 {@code io.github.meteor.mpschema.fixtures}
 * （质量审查要求把夹具挪出被测包，见 PROGRESS.md 第四节第 1 项）。
 */
@Tag("integration")
class SchemaValidateFailFastIT {

    private static final DataSource DUMMY_DATASOURCE = (DataSource) Proxy.newProxyInstance(
            SchemaValidateFailFastIT.class.getClassLoader(),
            new Class<?>[]{DataSource.class},
            (p, m, a) -> null);

    /** 实体映射 t_order，但 reader 返回「库中什么表都没有」 → 表不存在。 */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SchemaValidateAutoConfiguration.class)
    static class SchemaMismatchApp {

        @Bean
        SchemaMetadataSource metadataSource() {
            return () -> List.of(new SchemaUnit("default", DUMMY_DATASOURCE,
                    List.of(TableInfoFixtures.tableInfo(Order.class)), List.of()));
        }

        @Bean
        DatabaseSchemaReader schemaReader() {
            return new DatabaseSchemaReader() {
                @Override
                public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                    return new ActualSchema(datasourceName, Map.of());
                }
            };
        }
    }

    /** 同上，但 reader 返回 t_order 且含 id 列 → 校验通过。 */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SchemaValidateAutoConfiguration.class)
    static class SchemaMatchingApp {

        @Bean
        SchemaMetadataSource metadataSource() {
            return () -> List.of(new SchemaUnit("default", DUMMY_DATASOURCE,
                    List.of(TableInfoFixtures.tableInfo(Order.class)), List.of()));
        }

        @Bean
        DatabaseSchemaReader schemaReader() {
            return new DatabaseSchemaReader() {
                @Override
                public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                    TableKey key = TableKey.parse("t_order");
                    return new ActualSchema(datasourceName, Map.of(key, new ActualTable(key,
                            List.of(new ActualColumn("id", "bigint")))));
                }
            };
        }
    }

    /** 被校验的实体，映射到 t_order，只用一个主键列，便于构造「一致/不一致」两种实际结构。 */
    @com.baomidou.mybatisplus.annotation.TableName("t_order")
    static class Order {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
    }

    private static SpringApplicationBuilder app(Class<?> source, boolean failFast) {
        return new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .properties(
                        "mp.schema-validate.enabled=true",
                        "mp.schema-validate.fail-fast=" + failFast,
                        // 指向不存在的包：让 EntityScanner 扫不到任何东西。
                        // 本测试的 metadataSource 是自定义 Bean，不走扫描，
                        // 但默认 base-packages 会退回 @SpringBootApplication 所在包，
                        // 可能把测试类的内部类 Order 当成 mapper-less 实体而干扰断言。
                        "mp.schema-validate.base-packages[0]=io.github.meteor.mpschema.it.nonexistent",
                        "mp.schema-validate.alert.enabled=false",
                        "spring.main.banner-mode=off");
    }

    @Test
    void failFastTrueAbortsStartupWithSchemaValidateException() {
        assertThatThrownBy(() -> app(SchemaMismatchApp.class, true).run())
                .isInstanceOf(SchemaValidateException.class)
                .hasMessageContaining("t_order");
    }

    @Test
    void failFastFalseStartsNormally() {
        assertThatCode(() -> {
            try (var context = app(SchemaMismatchApp.class, false).run()) {
                assertThat(context.isActive()).isTrue();
                assertThat(context.getBean(MpSchemaValidateProperties.class).isFailFast()).isFalse();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void consistentSchemaStartsNormally() {
        assertThatCode(() -> {
            try (var context = app(SchemaMatchingApp.class, true).run()) {
                assertThat(context.isActive()).isTrue();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void disabledValidationNeverBlocksEvenWithFailFast() {
        assertThatCode(() -> {
            try (var context = new SpringApplicationBuilder(SchemaMismatchApp.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "mp.schema-validate.enabled=false",
                            "mp.schema-validate.fail-fast=true",
                            "spring.main.banner-mode=off")
                    .run()) {
                assertThat(context.isActive()).isTrue();
            }
        }).doesNotThrowAnyException();
    }
}
