package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.issue.SchemaIssue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 企业微信自定义机器人预警。仅用 webhook key 鉴权，无签名。
 *
 * <p>注意：本类引用了 spring-web 的 {@code RestClient}。spring-web 是可选依赖，
 * 自动配置用 {@code @ConditionalOnClass(RestClient.class)} 守卫本类的注册，
 * 避免宿主缺 spring-web 时出现 {@code NoClassDefFoundError}。
 */
public class WeComAlertSender implements AlertSender {

    public static final String TYPE = "wecom";

    private static final Logger log = LoggerFactory.getLogger(WeComAlertSender.class);

    private final MpSchemaValidateProperties properties;
    private final WeComMessageBuilder messageBuilder;

    public WeComAlertSender(MpSchemaValidateProperties properties, WeComMessageBuilder messageBuilder) {
        this.properties = properties;
        this.messageBuilder = messageBuilder;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void send(List<SchemaIssue> issues) {
        if (issues == null || issues.isEmpty()) {
            return;
        }
        String webhookUrl = properties.getAlert().getWecom().getWebhookUrl();
        if (webhookUrl == null || webhookUrl.isBlank()) {
            log.warn("[mp-schema-validate] 未配置 mp.schema-validate.alert.wecom.webhook-url，跳过企业微信预警");
            return;
        }

        List<String> messages = messageBuilder.build(
                issues,
                properties.getAlert().getWecom().getMentionedMobile(),
                properties.getAlert().getWecom().getMaxBytesPerMessage());

        RestClient client = RestClient.builder()
                .requestFactory(timeoutAwareRequestFactory())
                .build();

        for (String markdown : messages) {
            try {
                String response = client.post()
                        .uri(URI.create(webhookUrl))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("msgtype", "markdown", "markdown", Map.of("content", markdown)))
                        .retrieve()
                        .body(String.class);
                if (response != null && !response.contains("\"errcode\":0")) {
                    log.warn("[mp-schema-validate] 企业微信预警返回非成功响应：{}", response);
                }
            } catch (Exception e) {
                // 预警失败不影响启动
                log.warn("[mp-schema-validate] 企业微信预警发送失败（已忽略）：{}", e.toString());
            }
        }
    }

    /** 连接与读取超时各 3 秒。 */
    private static org.springframework.http.client.ClientHttpRequestFactory timeoutAwareRequestFactory() {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(3000);
        return factory;
    }

    /** 供测试断言消息正文长度。 */
    static int byteLength(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }
}
