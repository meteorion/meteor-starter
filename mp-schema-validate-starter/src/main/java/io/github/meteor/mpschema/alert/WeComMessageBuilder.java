package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 把校验问题渲染成企业微信 markdown 正文，必要时分片。
 *
 * <p>纯函数：不做网络访问，便于单测。
 *
 * <p>分片以 markdown 的一「行」为最小不可分单元（种类标题、每张表一行、每条无表问题一行），
 * 逐行累加直到接近阈值：单张表、单条问题因此绝不会被切断（不会出现半个列名）。
 * 单行自身就超阈值时仍单独成一条发出，不静默丢弃。
 */
public class WeComMessageBuilder {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 构造一条或多条消息正文。
     *
     * @param issues             全部问题
     * @param mentionedMobiles   需要 @ 的手机号
     * @param maxBytesPerMessage 单条正文的字节上限
     * @return 正文列表，顺序即发送顺序；无问题时为空
     */
    public List<String> build(List<SchemaIssue> issues, List<String> mentionedMobiles, int maxBytesPerMessage) {
        if (issues == null || issues.isEmpty()) {
            return List.of();
        }
        int limit = Math.max(maxBytesPerMessage, 64);
        String header = renderHeader(issues, mentionedMobiles);
        List<Segment> segments = renderSegments(issues);

        List<String> messages = new ArrayList<>();
        StringBuilder current = new StringBuilder(header);
        int currentBytes = bytes(header);
        String kindHeading = null;
        boolean contentInMessage = false;

        for (Segment segment : segments) {
            String text = segment.text();
            if (segment.heading()) {
                // 标题不孤悬在消息末尾：装不下就先收尾
                if (contentInMessage && currentBytes + bytes(text) > limit) {
                    messages.add(current.toString());
                    current = new StringBuilder(renderContinuationHeader(issues, messages.size()));
                    currentBytes = bytes(current.toString());
                }
                kindHeading = text;
                current.append(text);
                currentBytes += bytes(text);
                // 标题后必须紧跟至少一行内容，故此刻不允许再切分
                contentInMessage = false;
                continue;
            }
            // 单行自身超阈值时也要发出（contentInMessage 为 false 则不切分），否则问题会被静默丢弃
            if (contentInMessage && currentBytes + bytes(text) > limit) {
                messages.add(current.toString());
                current = new StringBuilder(renderContinuationHeader(issues, messages.size()));
                if (kindHeading != null) {
                    // 续片从属于同一小节的问题行，重复带上种类标题才读得懂
                    current.append(kindHeading);
                }
                currentBytes = bytes(current.toString());
                contentInMessage = false;
            }
            current.append(text);
            currentBytes += bytes(text);
            contentInMessage = true;
        }
        messages.add(current.toString());
        return List.copyOf(messages);
    }

    private static String renderHeader(List<SchemaIssue> issues, List<String> mentionedMobiles) {
        Set<String> datasources = new TreeSet<>(issues.stream()
                .map(SchemaIssue::datasource)
                .filter(java.util.Objects::nonNull)
                .toList());

        StringBuilder sb = new StringBuilder();
        sb.append("## ⚠️ 数据库 Schema 校验未通过\n");
        sb.append("**数据源**：").append(String.join("、", datasources)).append('\n');
        sb.append("**检测时间**：").append(LocalDateTime.now().format(TIMESTAMP)).append('\n');
        sb.append("**问题总数**：").append(issues.size()).append("\n\n");
        if (mentionedMobiles != null && !mentionedMobiles.isEmpty()) {
            sb.append("请关注：");
            for (String mobile : mentionedMobiles) {
                sb.append("<@").append(mobile).append('>');
            }
            sb.append("\n\n");
        }
        return sb.toString();
    }

    private static String renderContinuationHeader(List<SchemaIssue> issues, int alreadySent) {
        return "## ⚠️ Schema 校验未通过（续）\n"
                + "**问题总数**：" + issues.size() + "（已发送 " + alreadySent + " 条消息）\n\n";
    }

    /** 分片单位：种类标题为 heading，其余每行一个问题块。 */
    private record Segment(String text, boolean heading) {
    }

    /** 按「问题种类 → 表」两级归并，产出可逐行累加的分片单位。 */
    private static List<Segment> renderSegments(List<SchemaIssue> issues) {
        Map<IssueKind, Map<String, List<SchemaIssue>>> grouped = new EnumMap<>(IssueKind.class);
        Map<IssueKind, List<SchemaIssue>> tableless = new EnumMap<>(IssueKind.class);

        for (SchemaIssue issue : issues) {
            if (issue.table() == null) {
                tableless.computeIfAbsent(issue.kind(), k -> new ArrayList<>()).add(issue);
            } else {
                grouped.computeIfAbsent(issue.kind(), k -> new LinkedHashMap<>())
                        .computeIfAbsent(issue.table(), k -> new ArrayList<>())
                        .add(issue);
            }
        }

        List<Segment> segments = new ArrayList<>();
        for (IssueKind kind : IssueKind.values()) {
            Map<String, List<SchemaIssue>> byTable = grouped.get(kind);
            List<SchemaIssue> orphan = tableless.get(kind);
            boolean hasAny = (byTable != null && !byTable.isEmpty()) || (orphan != null && !orphan.isEmpty());
            if (!hasAny) {
                continue;
            }

            int count = (byTable == null ? 0 : byTable.values().stream().mapToInt(List::size).sum())
                    + (orphan == null ? 0 : orphan.size());
            segments.add(new Segment("\n### " + kind.label() + "（" + count + "）\n", true));

            if (byTable != null) {
                for (Map.Entry<String, List<SchemaIssue>> entry : byTable.entrySet()) {
                    String body = kind == IssueKind.TYPE_MISMATCH
                            ? renderTypeMismatchList(entry.getValue())
                            : renderColumnList(entry.getValue());
                    segments.add(new Segment("> **" + entry.getKey() + "**：" + body + "\n", false));
                }
            }
            if (orphan != null) {
                for (SchemaIssue issue : orphan) {
                    segments.add(new Segment("> " + issue.detail() + "\n", false));
                }
            }
        }
        return segments;
    }

    private static String renderColumnList(List<SchemaIssue> issues) {
        Set<String> columns = new LinkedHashSet<>();
        for (SchemaIssue issue : issues) {
            columns.add(issue.column() == null ? issue.detail() : "`" + issue.column() + "`");
        }
        return String.join("、", columns);
    }

    private static String renderTypeMismatchList(List<SchemaIssue> issues) {
        Set<String> rendered = new LinkedHashSet<>();
        for (SchemaIssue issue : issues) {
            rendered.add("`" + issue.column() + "` " + issue.detail());
        }
        return String.join("；", rendered);
    }

    private static int bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }
}
