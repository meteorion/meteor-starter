package io.github.meteor.mpschema.it;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 真 MySQL 集成测试。默认跳过：
 * <pre>mvn -pl mp-schema-validate-starter test -Pintegration</pre>
 *
 * <p>H2 不能替代：H2 的 information_schema.COLUMNS 没有 COLUMN_TYPE，
 * 且 DATA_TYPE 返回 character varying / numeric / timestamp 而非
 * varchar / decimal / datetime，会掩盖真实差异（已实测）。
 */
@Tag("integration")
class MySqlSchemaReaderIT {

    private static final String SCHEMA = "mp_schema_it";
    private static final String SERVER_URL = env("IT_MYSQL_URL",
            "jdbc:mysql://localhost:3306/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&allowMultiQueries=true");
    private static final String USER = env("IT_MYSQL_USER", "root");
    private static final String PASSWORD = env("IT_MYSQL_PASSWORD", "root");

    private static DataSource dataSource;
    private static DatabaseSchemaReader reader;

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    @BeforeAll
    static void setUp() throws Exception {
        // 先连到不带库名的 URL，才能建库
        DataSource bootstrap = datasource(SERVER_URL);
        try {
            try (Connection connection = bootstrap.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE IF NOT EXISTS " + SCHEMA);
            }
        } catch (SQLException e) {
            // 无 MySQL 环境：跳过整类测试，而不是失败
            assumeTrue(false, "本地 MySQL 不可用，跳过 MySqlSchemaReaderIT：" + e.getMessage());
            return;
        }

        dataSource = datasource(SERVER_URL.replace("3306/?", "3306/" + SCHEMA + "?"));
        reader = new DatabaseSchemaReader();

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS t_order");
            statement.execute("CREATE TABLE t_order ("
                    + "id BIGINT NOT NULL AUTO_INCREMENT, "
                    + "user_name VARCHAR(64) NOT NULL, "
                    + "amount DECIMAL(10,2) NOT NULL, "
                    + "created_at DATETIME NOT NULL, "
                    + "PRIMARY KEY (id))");
        }
    }

    private static DataSource datasource(String url) {
        return DataSourceBuilder.create()
                .url(url)
                .username(USER)
                .password(PASSWORD)
                .driverClassName("com.mysql.cj.jdbc.Driver")
                .build();
    }

    @AfterAll
    static void tearDown() throws Exception {
        if (dataSource == null) {
            return;
        }
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS t_order");
        }
    }

    @Test
    void readsDataTypesInMySqlVocabulary() throws Exception {
        TableKey key = new TableKey(SCHEMA, "t_order");

        ActualSchema schema = reader.read("it", dataSource, List.of(key));

        assertThat(schema.hasTable(key)).isTrue();
        ActualTable table = schema.table(key);
        assertThat(table.columns()).extracting(ActualColumn::name)
                .containsExactlyInAnyOrder("id", "user_name", "amount", "created_at");
        // MySQL 词汇表，不是 H2 的 character varying / numeric
        assertThat(table.column("id").dataType()).isEqualTo("bigint");
        assertThat(table.column("user_name").dataType()).isEqualTo("varchar");
        assertThat(table.column("amount").dataType()).isEqualTo("decimal");
        assertThat(table.column("created_at").dataType()).isEqualTo("datetime");
    }

    @Test
    void missingTableIsAbsentFromResult() throws Exception {
        TableKey key = new TableKey(SCHEMA, "t_absent");

        ActualSchema schema = reader.read("it", dataSource, List.of(key));

        assertThat(schema.hasTable(key)).isFalse();
    }

    @Test
    void unqualifiedTableKeyResolvesAgainstConnectionDatabase() throws Exception {
        ActualSchema schema = reader.read("it", dataSource, List.of(new TableKey(null, "t_order")));

        assertThat(schema.hasTable(new TableKey(SCHEMA, "t_order")))
                .as("URL 已指定库 " + SCHEMA + "，DATABASE() 应返回它")
                .isTrue();
    }
}
