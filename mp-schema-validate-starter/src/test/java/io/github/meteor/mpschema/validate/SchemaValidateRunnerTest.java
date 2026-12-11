package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaValidateRunnerTest {

    private static SchemaUnit unit() {
        return new SchemaUnit("default", null, List.of(), List.of());
    }

    private static ExpectedTable expectedTable(String name) {
        return new ExpectedTable(TableKey.parse(name), "com.x.T", List.of(new ExpectedColumn("id", Long.class, true)));
    }

    /** 期望有一张表 t_missing，实际库里没有 → 产生 1 个问题。 */
    private static SchemaMetadataSource sourceWithOneExpectedTable() {
        return () -> List.of(unit());
    }

    /** 返回「期望 t_missing、实际为空」的 reader。 */
    private static DatabaseSchemaReader readerReturningEmpty() {
        return new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                return new ActualSchema(datasourceName, Map.of());
            }
        };
    }

    /** reader 返回实际表 t_missing 存在且含 id 列。 */
    private static DatabaseSchemaReader readerReturningMatch() {
        return new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                TableKey key = TableKey.parse("t_missing");
                return new ActualSchema(datasourceName, Map.of(key,
                        new io.github.meteor.mpschema.db.ActualTable(key,
                                List.of(new io.github.meteor.mpschema.db.ActualColumn("id", "bigint")))));
            }
        };
    }

    /** 期望侧由真实 TableInfo 提供；本测试直接注入 ExpectedSchema 以隔离编排逻辑。 */
    private static ExpectedSchema expectedSchema(String table) {
        return new ExpectedSchema("default", List.of(expectedTable(table)), List.of());
    }

    @Test
    void disabledPropertiesSkipsEverything() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setEnabled(false);
        props.setFailFast(true);

        List<SchemaValidator> validators = new ArrayList<>();
        validators.add(new TableExistsValidator());

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                validators,
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void failFastThrowsExceptionWithIssues() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                List.of(new TableExistsValidator()),
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues()).hasSize(1))
                .hasMessageContaining("t_missing");
    }

    @Test
    void failFastFalseOnlyLogsAndContinues() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(false);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                List.of(new TableExistsValidator()),
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void noIssuesMeansNoAlert() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningMatch(),
                List.of(new TableExistsValidator(), new ColumnExistsValidator()),
                List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).isEmpty();
    }

    @Test
    void alertIsSentWhenConfiguredTypeMatches() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().setType("wecom");
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)).hasSize(1);
    }

    @Test
    void alertTypeMismatchSendsNothing() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().setType("dingtalk");
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).isEmpty();
    }

    @Test
    void alertFailureNeverBlocksEvenWithFailFast() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(false);
        props.getAlert().setEnabled(true);
        props.getAlert().setType("wecom");

        AlertSender throwing = new AlertSender() {
            @Override
            public String type() {
                return "wecom";
            }

            @Override
            public void send(List<SchemaIssue> issues) {
                throw new IllegalStateException("network down");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(throwing),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void validatorFailureIsConvertedToIssueNotPropagated() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        SchemaValidator exploding = new SchemaValidator() {
            @Override
            public String type() {
                return "boom";
            }

            @Override
            public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
                throw new IllegalStateException("validator bug");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(exploding), List.of(), ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues())
                        .anyMatch(i -> i.kind() == io.github.meteor.mpschema.issue.IssueKind.VALIDATOR_FAILURE));
    }

    @Test
    void disabledCheckTypeIsNotRun() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);
        props.getChecks().put("table-exists", false);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void readFailureBecomesIssue() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        DatabaseSchemaReader brokenReader = new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys)
                    throws SQLException {
                throw new SQLException("access denied");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), brokenReader,
                List.of(new TableExistsValidator()), List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues())
                        .anyMatch(i -> i.kind() == io.github.meteor.mpschema.issue.IssueKind.READ_FAILURE));
    }

    private static AlertSender alertSender(String type, List<List<SchemaIssue>> sink) {
        return new AlertSender() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public void send(List<SchemaIssue> issues) {
                sink.add(issues);
            }
        };
    }
}
