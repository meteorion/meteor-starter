package io.github.meteor.mpschema.autoconfigure;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.alert.WeComAlertSender;
import io.github.meteor.mpschema.alert.WeComMessageBuilder;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.metadata.EntityScanner;
import io.github.meteor.mpschema.metadata.ExpectedSchemaBuilder;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SingleDataSourceMetadataSource;
import io.github.meteor.mpschema.metadata.BasePackageResolver;
import io.github.meteor.mpschema.validate.ColumnExistsValidator;
import io.github.meteor.mpschema.validate.ColumnTypeValidator;
import io.github.meteor.mpschema.validate.MySqlTypeMapper;
import io.github.meteor.mpschema.validate.SchemaValidateRunner;
import io.github.meteor.mpschema.validate.SchemaValidator;
import io.github.meteor.mpschema.validate.TableExistsValidator;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * 自动配置入口。
 *
 * <p>排在 {@code MybatisPlusAutoConfiguration} 之后：本配置的 Bean 需要读取
 * MyBatis-Plus 已注册的 {@code TableInfo}，且校验在
 * {@code SmartInitializingSingleton} 阶段才真正执行 —— 那时 Mapper 已全部初始化。
 */
@AutoConfiguration(after = MybatisPlusAutoConfiguration.class)
@EnableConfigurationProperties(MpSchemaValidateProperties.class)
@ConditionalOnClass(TableInfoHelper.class)
public class SchemaValidateAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ExpectedSchemaBuilder expectedSchemaBuilder() {
        return new ExpectedSchemaBuilder();
    }

    @Bean
    @ConditionalOnMissingBean
    public MySqlTypeMapper mySqlTypeMapper() {
        return new MySqlTypeMapper();
    }

    @Bean
    @ConditionalOnMissingBean
    public DatabaseSchemaReader databaseSchemaReader() {
        return new DatabaseSchemaReader();
    }

    @Bean
    @ConditionalOnMissingBean
    public EntityScanner entityScanner(MpSchemaValidateProperties properties,
                                       ListableBeanFactory beanFactory,
                                       Environment environment) {
        List<String> packages = BasePackageResolver.resolve(properties.getBasePackages(), beanFactory);
        // 传入应用环境，让扫描器按本次启动的 profile / 条件注解求值
        return new EntityScanner(packages, properties.getExcludeTables(), environment);
    }

    @Bean
    @ConditionalOnMissingBean
    public SchemaMetadataSource schemaMetadataSource(MpSchemaValidateProperties properties,
                                                     EntityScanner entityScanner) {
        // 只读 MyBatis-Plus 的注册表；不调用 initTableInfo 补齐，避免污染全局缓存
        return new SingleDataSourceMetadataSource(
                TableInfoHelper::getTableInfos, entityScanner, properties.getExcludeTables(), "default");
    }

    @Bean
    @ConditionalOnMissingBean
    public TableExistsValidator tableExistsValidator() {
        return new TableExistsValidator();
    }

    @Bean
    @ConditionalOnMissingBean
    public ColumnExistsValidator columnExistsValidator() {
        return new ColumnExistsValidator();
    }

    @Bean
    @ConditionalOnMissingBean
    public ColumnTypeValidator columnTypeValidator(MpSchemaValidateProperties properties,
                                                   MySqlTypeMapper typeMapper) {
        return new ColumnTypeValidator(properties, typeMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "mp.schema-validate", name = "enabled", havingValue = "true", matchIfMissing = true)
    public SchemaValidateRunner schemaValidateRunner(MpSchemaValidateProperties properties,
                                                     SchemaMetadataSource metadataSource,
                                                     DatabaseSchemaReader schemaReader,
                                                     List<SchemaValidator> validators,
                                                     List<AlertSender> alertSenders,
                                                     ExpectedSchemaBuilder expectedSchemaBuilder) {
        return new SchemaValidateRunner(
                properties,
                metadataSource,
                schemaReader,
                validators,
                alertSenders,
                unit -> expectedSchemaBuilder.build(unit.name(), unit.tables(), unit.skippedEntities()));
    }

    /** 企业微信预警。单独成配置类，改 alert.type 不会影响校验器注册。 */
    @AutoConfiguration
    @ConditionalOnClass(RestClient.class)
    @ConditionalOnProperty(prefix = "mp.schema-validate.alert", name = "type", havingValue = "wecom",
            matchIfMissing = true)
    public static class WeComAlertConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public WeComMessageBuilder weComMessageBuilder() {
            return new WeComMessageBuilder();
        }

        @Bean
        @ConditionalOnMissingBean(WeComAlertSender.class)
        public WeComAlertSender weComAlertSender(MpSchemaValidateProperties properties,
                                                 WeComMessageBuilder messageBuilder) {
            return new WeComAlertSender(properties, messageBuilder);
        }
    }
}
