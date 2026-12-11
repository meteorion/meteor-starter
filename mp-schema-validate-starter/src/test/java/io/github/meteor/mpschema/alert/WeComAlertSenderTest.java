package io.github.meteor.mpschema.alert;

import com.sun.net.httpserver.HttpServer;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.issue.SchemaIssue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class WeComAlertSenderTest {

    private HttpServer server;
    private final List<String> received = new CopyOnWriteArrayList<>();
    private String responseBody = "{\"errcode\":0,\"errmsg\":\"ok\"}";

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/webhook", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private WeComAlertSender senderWith(String url, int maxBytes) {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().getWecom().setWebhookUrl(url);
        props.getAlert().getWecom().setMaxBytesPerMessage(maxBytes);
        return new WeComAlertSender(props, new WeComMessageBuilder());
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/webhook";
    }

    @Test
    void typeIsWecom() {
        assertThat(senderWith(url(), 2048).type()).isEqualTo("wecom");
    }

    @Test
    void postsMarkdownPayload() {
        WeComAlertSender sender = senderWith(url(), 2048);

        sender.send(List.of(SchemaIssue.tableMissing("default", "t_order")));

        assertThat(received).hasSize(1);
        assertThat(received.get(0)).contains("\"msgtype\":\"markdown\"");
        assertThat(received.get(0)).contains("t_order");
    }

    @Test
    void missingWebhookUrlSkipsSending() {
        WeComAlertSender sender = senderWith(null, 2048);

        sender.send(List.of(SchemaIssue.tableMissing("default", "t_order")));

        assertThat(received).isEmpty();
    }

    @Test
    void blankWebhookUrlSkipsSending() {
        WeComAlertSender sender = senderWith("   ", 2048);

        sender.send(List.of(SchemaIssue.tableMissing("default", "t_order")));

        assertThat(received).isEmpty();
    }

    @Test
    void nonZeroErrcodeDoesNotThrow() {
        responseBody = "{\"errcode\":93000,\"errmsg\":\"invalid webhook url\"}";
        WeComAlertSender sender = senderWith(url(), 2048);

        // 预警是旁路：失败只记日志，绝不抛异常
        sender.send(List.of(SchemaIssue.tableMissing("default", "t_order")));

        assertThat(received).hasSize(1);
    }

    @Test
    void unreachableEndpointDoesNotThrow() {
        WeComAlertSender sender = senderWith("http://127.0.0.1:1/webhook", 2048);

        sender.send(List.of(SchemaIssue.tableMissing("default", "t_order")));
    }

    @Test
    void oversizedIssuesProduceMultipleRequests() {
        WeComAlertSender sender = senderWith(url(), 256);
        List<SchemaIssue> many = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) {
            many.add(SchemaIssue.columnMissing("default", "t_table_" + i, "column_" + i));
        }

        sender.send(many);

        assertThat(received).hasSizeGreaterThan(1);
    }

    @Test
    void emptyIssuesSendNothing() {
        senderWith(url(), 2048).send(List.of());

        assertThat(received).isEmpty();
    }

    @Test
    void mentionedMobilesAppearInPayload() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().getWecom().setWebhookUrl(url());
        props.getAlert().getWecom().setMentionedMobile(List.of("13800000000"));
        new WeComAlertSender(props, new WeComMessageBuilder())
                .send(List.of(SchemaIssue.tableMissing("default", "t_order")));

        assertThat(received.get(0)).contains("13800000000");
    }
}
