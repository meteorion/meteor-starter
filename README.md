# mp-schema-validate-starter

Spring Boot 3 + MyBatis-Plus 启动时 schema 校验 starter。

在应用启动阶段比对 MyBatis-Plus 实体映射与 MySQL 实际表结构，
把「上线后才发现表/字段不存在、类型不匹配」提前到启动时刻暴露，
并可通过企业微信机器人预警。

## 特性

- 启动时校验，可选**阻断启动**（fail-fast）
- 校验类型可配置开关，可注册 Spring Bean 扩展自定义校验器
- 预警渠道可扩展，一期内置企业微信自定义机器人
- 只读 MyBatis-Plus 元数据，不写其全局缓存
- 一期单数据源；接口按「数据源感知」设计，二期接多数据源不改已有接口

## 快速开始

```xml
<dependency>
    <groupId>io.github.meteor</groupId>
    <artifactId>mp-schema-validate-starter</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

```yaml
mp:
  schema-validate:
    enabled: true
    fail-fast: false
    mode: loose
    checks:
      table-exists: true
      column-exists: true
      column-type: true
    alert:
      enabled: true
      type: wecom
      wecom:
        webhook-url: https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=xxx
```

## 配置项

| 配置 | 默认 | 说明 |
|---|---|---|
| `mp.schema-validate.enabled` | `true` | 总开关 |
| `mp.schema-validate.fail-fast` | `false` | 发现问题时抛异常阻断启动 |
| `mp.schema-validate.mode` | `loose` | 类型比对严格程度：`loose` 允许安全宽化，`strict` 要求精确一致 |
| `mp.schema-validate.base-packages` | 空 | 用于识别 mapper-less 实体的包；留空取 `@SpringBootApplication` 所在包 |
| `mp.schema-validate.exclude-tables` | 空 | 表名黑名单，大小写不敏感 |
| `mp.schema-validate.checks.<type>` | `true` | 按校验类型名开关；未列出的类型默认启用 |
| `mp.schema-validate.alert.enabled` | `false` | 是否发送预警 |
| `mp.schema-validate.alert.type` | `wecom` | 预警渠道，匹配 `AlertSender#type()` |
| `mp.schema-validate.alert.wecom.webhook-url` | 空 | 企业微信机器人地址；留空则跳过预警 |
| `mp.schema-validate.alert.wecom.mentioned-mobile` | 空 | 需要 @ 的手机号 |
| `mp.schema-validate.alert.wecom.max-bytes-per-message` | `2048` | 单条消息字节上限，超出按问题分片 |

## 内置校验类型

| 类型名 | 检查内容 |
|---|---|
| `table-exists` | 实体映射的表是否存在 |
| `column-exists` | 实体映射的列是否存在 |
| `column-type` | 列类型是否兼容（`loose` / `strict`） |

## 扩展

**自定义校验器**：实现 `SchemaValidator`，注册为 Spring Bean。`type()` 即配置开关名。

```java
@Component
public class MyIndexValidator implements SchemaValidator {
    @Override
    public String type() {
        return "index-exists";
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        // ...
    }
}
```

**自定义预警渠道**：实现 `AlertSender`，把 `mp.schema-validate.alert.type` 改为其 `type()`。

## 明确不做

- 索引、唯一键、非空、默认值、字符集校验
- `varchar` 长度校验（MyBatis-Plus 的 `TableInfo` 不保留 Java 侧长度信息）
- 非 MySQL 方言
- 主动修复 / 自动 DDL
- 多数据源（接口已预留，一期只实现单数据源）

## 设计文档

- [设计文档](docs/superpowers/specs/2026-12-11-mp-schema-validate-design.md)
- [实施计划](docs/superpowers/plans/2026-12-12-mp-schema-validate.md)
