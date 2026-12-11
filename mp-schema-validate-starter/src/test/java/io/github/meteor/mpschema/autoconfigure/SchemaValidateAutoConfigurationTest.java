package io.github.meteor.mpschema.autoconfigure;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.alert.WeComAlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.validate.ColumnExistsValidator;
import io.github.meteor.mpschema.validate.ColumnTypeValidator;
import io.github.meteor.mpschema.validate.SchemaValidateRunner;
import io.github.meteor.mpschema.validate.SchemaValidator;
import io.github.meteor.mpschema.validate.TableExistsValidator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 注意：{@code ApplicationContextRunner} 会 refresh 上下文，从而真的触发
 * {@code SchemaValidateRunner.afterSingletonsInstantiated()}；而 {@code TableInfoHelper}
 * 的注册表是进程级 static，本 JVM 内先跑过的测试类会往里塞实体。默认 {@code fail-fast=false}
 * 时读库失败只转成 READ_FAILURE 问题并记日志，不影响断言，故这里不要为了日志干净去设
 * {@code fail-fast=true}（那会让结果依赖测试执行顺序）。确实需要隔离时用
 * {@code mp.schema-validate.enabled=false}。
 */
class SchemaValidateAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SchemaValidateAutoConfiguration.class));

    @Test
    void registersAllComponentsByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(MpSchemaValidateProperties.class);
            assertThat(context).hasSingleBean(SchemaMetadataSource.class);
            assertThat(context).hasSingleBean(SchemaValidateRunner.class);
            assertThat(context).hasSingleBean(TableExistsValidator.class);
            assertThat(context).hasSingleBean(ColumnExistsValidator.class);
            assertThat(context).hasSingleBean(ColumnTypeValidator.class);
            assertThat(context).getBeans(SchemaValidator.class).hasSize(3);
        });
    }

    @Test
    void disabledByPropertyRegistersNothing() {
        runner.withPropertyValues("mp.schema-validate.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(SchemaValidateRunner.class));
    }

    @Test
    void validatorsAreRegisteredEvenWhenCheckTypeDisabled() {
        // 启停交给运行时 checks 映射，不通过 Bean 注册控制
        runner.withPropertyValues("mp.schema-validate.checks.table-exists=false").run(context -> {
            assertThat(context).hasSingleBean(TableExistsValidator.class);
            MpSchemaValidateProperties props = context.getBean(MpSchemaValidateProperties.class);
            assertThat(props.isCheckEnabled("table-exists")).isFalse();
        });
    }

    @Test
    void wecomSenderRegisteredByDefaultType() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(AlertSender.class);
            assertThat(context.getBean(AlertSender.class)).isInstanceOf(WeComAlertSender.class);
        });
    }

    @Test
    void wecomSenderAbsentWhenTypeIsSomethingElse() {
        runner.withPropertyValues("mp.schema-validate.alert.type=dingtalk").run(context ->
                assertThat(context).doesNotHaveBean(WeComAlertSender.class));
    }

    @Test
    void userSuppliedMetadataSourceWins() {
        runner.withBean("customMetadataSource", SchemaMetadataSource.class,
                        () -> (SchemaMetadataSource) () -> java.util.List.of())
                .run(context -> assertThat(context).getBeans(SchemaMetadataSource.class).hasSize(1));
    }

    @Test
    void propertiesAreBound() {
        // fail-fast=true 会让启动期真抛异常，故这里同时关掉校验，避免断言依赖 JVM 内
        // TableInfoHelper 的既有内容（属性绑定本身不受 enabled 影响）。
        runner.withPropertyValues(
                        "mp.schema-validate.enabled=false",
                        "mp.schema-validate.fail-fast=true",
                        "mp.schema-validate.mode=strict",
                        "mp.schema-validate.exclude-tables[0]=t_log",
                        "mp.schema-validate.base-packages[0]=com.example.entity")
                .run(context -> {
                    MpSchemaValidateProperties props = context.getBean(MpSchemaValidateProperties.class);
                    assertThat(props.isFailFast()).isTrue();
                    assertThat(props.getMode()).isEqualTo(io.github.meteor.mpschema.config.TypeCheckMode.STRICT);
                    assertThat(props.isTableExcluded("t_log")).isTrue();
                    assertThat(props.getBasePackages()).containsExactly("com.example.entity");
                });
    }
}
