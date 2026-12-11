package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 校验编排入口。
 *
 * <p>时点选择 {@link SmartInitializingSingleton#afterSingletonsInstantiated()}：
 * 它在 {@code preInstantiateSingletons()} 末尾执行，早于 {@code ApplicationReadyEvent}，
 * 此时 Web 端口尚未对外就绪。失败时抛 {@link SchemaValidateException}，该异常会传出
 * {@code SpringApplication.run()}，使进程非零退出（已实测验证）。
 */
public class SchemaValidateRunner implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(SchemaValidateRunner.class);

    private final MpSchemaValidateProperties properties;
    private final SchemaMetadataSource metadataSource;
    private final DatabaseSchemaReader schemaReader;
    private final List<SchemaValidator> validators;
    private final List<AlertSender> alertSenders;
    private final Function<SchemaUnit, ExpectedSchema> expectedSchemaFactory;

    public SchemaValidateRunner(MpSchemaValidateProperties properties,
                                SchemaMetadataSource metadataSource,
                                DatabaseSchemaReader schemaReader,
                                List<SchemaValidator> validators,
                                List<AlertSender> alertSenders,
                                Function<SchemaUnit, ExpectedSchema> expectedSchemaFactory) {
        this.properties = properties;
        this.metadataSource = metadataSource;
        this.schemaReader = schemaReader;
        this.validators = List.copyOf(validators);
        this.alertSenders = List.copyOf(alertSenders);
        this.expectedSchemaFactory = expectedSchemaFactory;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!properties.isEnabled()) {
            log.debug("[mp-schema-validate] 校验未启用，跳过");
            return;
        }

        List<SchemaIssue> issues = new ArrayList<>();
        for (SchemaUnit unit : metadataSource.load()) {
            issues.addAll(validateUnit(unit));
        }

        if (issues.isEmpty()) {
            log.info("[mp-schema-validate] Schema 校验通过");
            return;
        }

        log.error("[mp-schema-validate] Schema 校验未通过，共 {} 个问题", issues.size());
        issues.forEach(issue -> log.error("[mp-schema-validate]   [{}] {} {}",
                issue.kind().label(),
                issue.table() == null ? "" : issue.table(),
                issue.detail()));

        sendAlert(issues);

        if (properties.isFailFast()) {
            throw new SchemaValidateException(issues);
        }
        log.error("[mp-schema-validate] fail-fast=false，继续启动");
    }

    private List<SchemaIssue> validateUnit(SchemaUnit unit) {
        ExpectedSchema expected = expectedSchemaFactory.apply(unit);
        if (!expected.skippedEntities().isEmpty()) {
            log.debug("[mp-schema-validate] 数据源 {} 跳过未注册实体（无 Mapper 引用）：{}",
                    unit.name(), expected.skippedEntities());
        }

        ActualSchema actual;
        try {
            actual = schemaReader.read(unit.name(), unit.dataSource(), expected.tableKeys());
        } catch (Exception e) {
            log.error("[mp-schema-validate] 读取数据源 {} 的表结构失败", unit.name(), e);
            return List.of(SchemaIssue.readFailure(unit.name(), e.toString()));
        }

        SchemaSnapshot snapshot = new SchemaSnapshot(unit.name(), expected, actual);
        List<SchemaIssue> issues = new ArrayList<>();
        for (SchemaValidator validator : validators) {
            if (!properties.isCheckEnabled(validator.type())) {
                log.debug("[mp-schema-validate] 校验类型 {} 已关闭，跳过", validator.type());
                continue;
            }
            try {
                issues.addAll(validator.validate(snapshot));
            } catch (Exception e) {
                log.error("[mp-schema-validate] 校验器 {} 执行失败", validator.type(), e);
                issues.add(SchemaIssue.validatorFailure(unit.name(), validator.type(), e.toString()));
            }
        }
        return issues;
    }

    private void sendAlert(List<SchemaIssue> issues) {
        if (!properties.getAlert().isEnabled()) {
            return;
        }
        String configuredType = properties.getAlert().getType();
        AlertSender selected = null;
        for (AlertSender sender : alertSenders) {
            if (configuredType != null && configuredType.equals(sender.type())) {
                if (selected != null) {
                    log.warn("[mp-schema-validate] 存在多个 type={} 的 AlertSender，使用第一个（{}）",
                            configuredType, selected.getClass().getName());
                    break;
                }
                selected = sender;
            }
        }
        if (selected == null) {
            log.warn("[mp-schema-validate] 未找到 type={} 的 AlertSender，跳过预警", configuredType);
            return;
        }
        try {
            selected.send(issues);
        } catch (Exception e) {
            log.warn("[mp-schema-validate] 预警发送失败（已忽略）：{}", e.toString());
        }
    }
}
