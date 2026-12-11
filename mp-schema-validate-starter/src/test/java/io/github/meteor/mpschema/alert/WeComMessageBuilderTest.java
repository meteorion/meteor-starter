package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.issue.SchemaIssue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WeComMessageBuilderTest {

    private final WeComMessageBuilder builder = new WeComMessageBuilder();

    private static List<SchemaIssue> mixedIssues() {
        return List.of(
                SchemaIssue.tableMissing("default", "t_order_log"),
                SchemaIssue.columnMissing("default", "t_order", "user_name"),
                SchemaIssue.columnMissing("default", "t_order", "status"),
                SchemaIssue.columnMissing("default", "t_user", "nickname"),
                SchemaIssue.typeMismatch("default", "t_order", "amount", "decimal", "BigDecimal", "varchar"));
    }

    @Test
    void singleMessageContainsHeaderAndCount() {
        List<String> messages = builder.build(mixedIssues(), List.of(), 2048);

        assertThat(messages).hasSize(1);
        String body = messages.get(0);
        assertThat(body).contains("Schema 校验未通过");
        assertThat(body).contains("问题总数**：5");
        assertThat(body).contains("default");
    }

    @Test
    void issuesAreGroupedByKindThenTable() {
        String body = builder.build(mixedIssues(), List.of(), 2048).get(0);

        assertThat(body).contains("表不存在");
        assertThat(body).contains("字段缺失");
        assertThat(body).contains("类型不匹配");
        // 同一表的多个同类问题合并到一行
        assertThat(body).contains("`user_name`");
        assertThat(body).contains("`status`");
        // t_order 同时有「字段缺失」与「类型不匹配」两类问题，
        // 落在两个不同的 kind 块中，故表名出现两次（每块一次）
        assertThat(countOccurrences(body, "**t_order**：")).isEqualTo(2);
        // 块内同一表不重复出现：字段缺失块里 t_user 与 t_order 各一次
        assertThat(countOccurrences(body, "**t_user**：")).isEqualTo(1);
    }

    @Test
    void mentionedMobilesAreRendered() {
        String body = builder.build(mixedIssues(), List.of("13800000000", "13900000000"), 2048).get(0);

        assertThat(body).contains("13800000000");
        assertThat(body).contains("13900000000");
    }

    @Test
    void noMentionsMeansNoMentionLine() {
        String body = builder.build(List.of(SchemaIssue.tableMissing("d", "t")), List.of(), 2048).get(0);

        assertThat(body).doesNotContain("请关注");
    }

    @Test
    void multipleDatasourcesAreLabelled() {
        List<SchemaIssue> issues = List.of(
                SchemaIssue.tableMissing("master", "t_a"),
                SchemaIssue.tableMissing("order_db", "t_b"));

        String body = builder.build(issues, List.of(), 2048).get(0);

        assertThat(body).contains("master").contains("order_db");
    }

    @Test
    void oversizedPayloadIsSplitWithoutCuttingAnIssue() {
        List<SchemaIssue> many = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            many.add(SchemaIssue.columnMissing("default", "t_table_" + i, "column_with_a_long_name_" + i));
        }

        List<String> messages = builder.build(many, List.of(), 512);

        assertThat(messages).hasSizeGreaterThan(1);
        for (String message : messages) {
            // 每条消息（含分片标注）不超阈值太多；允许尾部标注少量超出
            assertThat(message.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(512 + 64);
            // 分片不切断单条问题：不出现半个列名
            assertThat(message).doesNotContain("column_with_a_long_nam`");
        }
    }

    @Test
    void singleIssueLargerThanLimitStillEmitsThatOneIssue() {
        // 单条问题本身就超阈值：必须发出而不是丢弃
        List<SchemaIssue> issues = List.of(
                SchemaIssue.typeMismatch("default", "t_" + "x".repeat(400), "c", "decimal", "BigDecimal", "varchar"));

        List<String> messages = builder.build(issues, List.of(), 128);

        assertThat(messages).hasSize(1);
        assertThat(messages.get(0)).contains("t_xxx");
    }

    @Test
    void emptyIssuesYieldNoMessages() {
        assertThat(builder.build(List.of(), List.of(), 2048)).isEmpty();
        assertThat(builder.build(null, List.of(), 2048)).isEmpty();
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
