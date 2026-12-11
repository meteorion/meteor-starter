package io.github.meteor.mpschema.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** {@code mp.schema-validate.*} 配置。 */
@ConfigurationProperties(prefix = "mp.schema-validate")
public class MpSchemaValidateProperties {

    /** 是否启用校验。 */
    private boolean enabled = true;

    /** 发现问题时是否抛异常阻断启动。 */
    private boolean failFast = false;

    /** 类型比对严格程度。 */
    private TypeCheckMode mode = TypeCheckMode.LOOSE;

    /** 用于识别 mapper-less 实体的包路径；留空则取 {@code @SpringBootApplication} 所在包。 */
    private List<String> basePackages = new ArrayList<>();

    /** 表名黑名单，大小写不敏感；不含 schema 前缀。 */
    private List<String> excludeTables = new ArrayList<>();

    /**
     * 校验类型开关。键为 {@code SchemaValidator#type()}。
     * 未出现的类型默认启用，因此注册了自定义校验器即生效，也可显式关闭。
     */
    private Map<String, Boolean> checks = new HashMap<>();

    private final Alert alert = new Alert();

    /** 指定类型的校验是否启用；未配置过的类型默认启用。 */
    public boolean isCheckEnabled(String validatorType) {
        return checks.getOrDefault(validatorType, Boolean.TRUE);
    }

    /** 表名是否在排除名单中。 */
    public boolean isTableExcluded(String tableName) {
        if (tableName == null || excludeTables == null) {
            return false;
        }
        for (String excluded : excludeTables) {
            if (tableName.equalsIgnoreCase(excluded)) {
                return true;
            }
        }
        return false;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isFailFast() {
        return failFast;
    }

    public void setFailFast(boolean failFast) {
        this.failFast = failFast;
    }

    public TypeCheckMode getMode() {
        return mode;
    }

    public void setMode(TypeCheckMode mode) {
        this.mode = mode;
    }

    public List<String> getBasePackages() {
        return basePackages;
    }

    public void setBasePackages(List<String> basePackages) {
        this.basePackages = basePackages;
    }

    public List<String> getExcludeTables() {
        return excludeTables;
    }

    public void setExcludeTables(List<String> excludeTables) {
        this.excludeTables = excludeTables;
    }

    public Map<String, Boolean> getChecks() {
        return checks;
    }

    public void setChecks(Map<String, Boolean> checks) {
        this.checks = checks;
    }

    public Alert getAlert() {
        return alert;
    }

    /** {@code mp.schema-validate.alert.*} 配置。 */
    public static class Alert {

        /** 是否发送预警。 */
        private boolean enabled = false;

        /** 预警渠道类型，匹配 {@code AlertSender#type()}。 */
        private String type = "wecom";

        private final WeCom wecom = new WeCom();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public WeCom getWecom() {
            return wecom;
        }
    }

    /** {@code mp.schema-validate.alert.wecom.*} 配置。 */
    public static class WeCom {

        /** 企业微信自定义机器人 webhook 地址（含 key 参数）。 */
        private String webhookUrl;

        /** 需要在消息中 @ 的手机号。 */
        private List<String> mentionedMobile = new ArrayList<>();

        /**
         * 单条消息正文的字节上限。企业微信 markdown content 上限约 4096 字节，
         * 默认取 2048 留足余量（计数按 UTF-8 字节，且含 markdown 标记）。
         */
        private int maxBytesPerMessage = 2048;

        public String getWebhookUrl() {
            return webhookUrl;
        }

        public void setWebhookUrl(String webhookUrl) {
            this.webhookUrl = webhookUrl;
        }

        public List<String> getMentionedMobile() {
            return mentionedMobile;
        }

        public void setMentionedMobile(List<String> mentionedMobile) {
            this.mentionedMobile = mentionedMobile;
        }

        public int getMaxBytesPerMessage() {
            return maxBytesPerMessage;
        }

        public void setMaxBytesPerMessage(int maxBytesPerMessage) {
            this.maxBytesPerMessage = maxBytesPerMessage;
        }
    }
}
