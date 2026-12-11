# mp-schema-validate-starter 设计文档

**日期**：2026-12-11
**坐标**：`io.github.meteor:mp-schema-validate-starter`
**包名**：`io.github.meteor.mpschema`
**配置前缀**：`mp.schema-validate`
**技术栈**：Spring Boot 3.5.x + MyBatis-Plus 3.5.15 + MySQL + Java 17

---

## 1. 目标

在应用启动阶段校验 MyBatis-Plus 实体映射与实际数据库结构是否一致，把「上线后才发现表/字段不存在、类型不匹配」这类故障提前到启动时刻暴露。

一期范围：

- 数据源：单数据源（但按「数据源感知」的形状设计，见 §3）
- 数据库：MySQL
- 预警渠道：企业微信自定义机器人（webhook key）
- `column-type` 校验类型可开关，可通过 Spring Bean 扩展自定义校验器

**不做**（明确排除）：

- 索引、唯一键、非空、默认值、字符集校验
- `varchar` 长度校验（见 §6.3 已知限制）
- 非 MySQL 方言
- 主动修复 / 自动 DDL

---

## 2. 模块结构

```
meteor-starter/                                     ← 工程根（当前工作目录）
├── pom.xml                                        packaging=pom
│                                                  groupId=io.github.meteor
│                                                  artifactId=mp-schema-validate-build
│                                                  纯聚合器：只列 <modules>
├── mp-schema-validate-starter/                    ← starter jar 模块（已按正确拼写重命名）
│   ├── pom.xml                                    artifactId=mp-schema-validate-starter
│   ├── src/main/java/io/github/meteor/mpschema/...
│   └── src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
├── mp-schema-validate-demo/                       ← demo app，不随 starter 发布
│   ├── pom.xml
│   └── src/main/java/... + resources/{application*.yml,schema*.sql}
└── docs/superpowers/specs/                        ← 本设计文档
```

工程根目录名为 `meteor-starter`（2026-12-12 修正原目录名 `meteor-stater` 的拼写错误：此前决策是「沿用现有目录名、不折腾父目录」，现按用户要求改名），starter 模块目录名与 artifactId 同名（Maven 多模块惯例）。使用者引入的坐标是 `io.github.meteor:mp-schema-validate-starter`。

**构建形状：两个子模块都不声明 `<parent>`**（2026-12-12 定）。目标是 starter 目录能被**整体复制到任意项目里独立构建**。因此：

- 各自用 `<dependencyManagement>` 以 `import` scope 引入 `spring-boot-dependencies` BOM 管理依赖版本
- 各自在 `<pluginManagement>` 里显式锁插件版本 —— BOM 的 `import` scope **只带入 `dependencyManagement`，不带入 `pluginManagement`**，不锁的话 Maven 会用内置的老版本 compiler-plugin，不认识 `maven.compiler.release`
- 根 pom 只作聚合器，不被任何子模块引用
- demo 需要显式声明 `spring-boot-maven-plugin` 的 `repackage` 执行，否则产物是普通 jar 而非可执行 fat jar

代价是两个模块各自重复少量版本属性；换来的是拷贝即可用。

Demo 单独成模块，避免 demo 的依赖和资源污染 starter jar。

---

## 3. 数据源感知的架构形状

一期单数据源，但核心抽象按「N 个数据源各自一轮校验」设计，二期接入多数据源时只新增实现类、不改已有接口。

### 3.1 关键发现：TableInfo 自带数据源归属链路

`TableInfoHelper` 的缓存是 `private static final Map`（进程级全局），因此 `getTableInfo(String表名)` 在多数据源下会串库，**本项目一律不使用该重载**。

`TableInfo` 自身携带完整归属链路，且全部是 public API（已在 MP 3.5.15 上验证）：

```
TableInfo.getConfiguration()                    → org.apache.ibatis.session.Configuration
Configuration.getEnvironment()                  → org.apache.ibatis.mapping.Environment
Environment.getDataSource()                     → javax.sql.DataSource
```

因此按 `TableInfo → Configuration → Environment → DataSource` 分组，即可纯读地得到「每个数据源各自有哪些实体」，**不写任何全局缓存**。

同时，`GlobalConfig.DbConfig`（`tablePrefix`、`schema`）是**每个 Configuration 各带一份**的，MP 自己已按数据源隔离。这构成「读 TableInfo 而非自行反射解析注解」的决定性理由。

### 3.2 抽象接口

```java
/** 提供「一个数据源 + 它承载的实体元数据」列表 */
public interface SchemaMetadataSource {
    List<SchemaUnit> load();
}

/** 一个数据源的校验单元 */
public record SchemaUnit(String name, DataSource dataSource, List<TableInfo> tables) {}
```

一期实现 `SingleDataSourceMetadataSource`：

- 取 `TableInfoHelper.getTableInfos()`
- 按 `dataSource` 身份分组
- 单数据源下退化为一个 `SchemaUnit("default", ...)`

二期新增 `DynamicRoutingDataSourceMetadataSource`：枚举 `DynamicRoutingDataSource.getDataSources()`（本地 3.6.1 已确认该 API 与 `@DS` 存在），实体元数据按 `@DS`/Mapper 归属分配，物理库各读一次 schema。

### 3.3 二期改动面

| 组件 | 一期 | 二期 |
|---|---|---|
| `SchemaMetadataSource` | `SingleDataSourceMetadataSource` | 新增实现类 |
| `SchemaSnapshot` | 已含 `datasourceName` | **不变** |
| `DatabaseSchemaReader` | 已按 `read(DataSource)` 传参 | **不变** |
| `SchemaValidator` | 接口签名含 snapshot | **不变** |
| `AlertSender` | 消息体已按数据源分组 | **不变** |

即：二期只需新增 `SchemaMetadataSource` 实现 + 配置项，**不改任何已有接口签名**。

---

## 4. 配置模型

```yaml
mp:
  schema-validate:
    enabled: true
    fail-fast: false              # true = 发现问题抛异常阻断启动
    mode: loose                   # loose 允许安全宽化 | strict 要求精确一致
    base-packages: []             # 留空 = 取 @SpringBootApplication 所在包
    exclude-tables: []            # 表名黑名单（不含 schema 前缀）
    checks:                       # 校验类型开关；未列出的类型默认 true
      table-exists: true
      column-exists: true
      column-type: true
    alert:
      enabled: false
      type: wecom                 # 匹配 AlertSender.type()
      wecom:
        webhook-url: https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=xxx
        mentioned-mobile: []      # 需要 @ 的手机号
        max-bytes-per-message: 2048  # 保守默认值；企业微信 markdown 上限约 4096 字节
```

绑定类 `MpSchemaValidateProperties`（`@ConfigurationProperties("mp.schema-validate")`）。

`checks` 的语义：`Map<String, Boolean>`。查找 `checks.get(type)`，为 `null` 时默认 `true`。内置三项默认 true；自定义校验器只要注册了 Bean 就默认启用，也可在 `checks` 里显式关闭。

---

## 5. 组件划分

| 组件 | 职责 | 依赖 |
|---|---|---|
| `MpSchemaValidateProperties` | 配置绑定 | — |
| `SchemaValidateAutoConfiguration` | `@AutoConfiguration(after = MybatisPlusAutoConfiguration.class)` | — |
| `SchemaMetadataSource` | 提供数据源→实体元数据 | `TableInfoHelper` |
| `ExpectedSchemaBuilder` | `TableInfo` → `ExpectedTable`（纯函数） | — |
| `DatabaseSchemaReader` | 查 `information_schema.columns` → `ActualTable` | `DataSource` |
| `SchemaSnapshot` | 期望+实际的配对快照（含 `datasourceName`） | — |
| `SchemaValidator` | 接口：`String type()` / `List<SchemaIssue> validate(SchemaSnapshot)` | — |
| ├ `TableExistsValidator` | type = `table-exists` | — |
| ├ `ColumnExistsValidator` | type = `column-exists` | — |
| └ `ColumnTypeValidator` | type = `column-type` | `MySqlTypeMapper` |
| `MySqlTypeMapper` | Java 类型 → 允许的 MySQL `DATA_TYPE` 集合 | — |
| `SchemaValidateRunner` | `SmartInitializingSingleton` 编排 | 全部 |
| `AlertSender` | 接口：`String type()` / `void send(List<SchemaIssue>)` | — |
| └ `WeComAlertSender` | 企业微信 markdown，汇总一条，超限分片 | — |

**`AlertSender` 的解析方式**：Runner 注入 `List<AlertSender>`，按 `type()` 与 `props.getAlert().getType()` 匹配选中一个。

- 匹配不到 → warn 日志「未找到 type=X 的 AlertSender，跳过预警」，**不阻断启动**
- 不做 `NoopAlertSender` 兜底 Bean：那会引入 `@ConditionalOnMissingBean` 与 `@ConditionalOnProperty` 的创建顺序耦合（`ConditionalOnMissingBean` 的判定依赖 Bean 定义注册顺序，多模块下顺序不可靠）。空列表天然就是「无预警渠道」，无需额外类
- 同时匹配到多个同 `type()` 的实现 → warn 并使用第一个（确定性规则，不静默）

---

## 6. 关键实现点

### 6.1 校验时点与 fail-fast（已实测验证）

采用 `SmartInitializingSingleton#afterSingletonsInstantiated()`，起因是用户提出该方案，评估后确认优于 `ApplicationRunner`：

- 运行在 `preInstantiateSingletons()` 末尾，早于 `ApplicationReadyEvent`，此时 Web 端口尚未对外就绪
- `ApplicationRunner` 跑在 `ApplicationReadyEvent` 之后，健康检查已注册、流量可能已进入，fail-fast 语义务必已破

**阻断机制**：直接抛 `SchemaValidateException extends RuntimeException`。该异常自 `afterSingletonsInstantiated()` 一路冒泡出 `refreshContext()` → `SpringApplication.run()` 抛出 → 进程非零退出。

⚠️ **必须避免的反模式**：只打 error 日志（不阻断），或调用 `SpringApplication.exit()`（需额外持有 `ConfigurableApplicationContext`，退出码语义绕）。**唯一正确做法是抛异常。**

实现步骤见 `SchemaValidateRunner` 伪代码 §6.5。此项必须由集成测试实证（见 §8）。

### 6.2 元数据获取：只读 TableInfoHelper，不补齐未注册实体

`TableInfoHelper.getTableInfos()` 返回全部已注册实体的 `TableInfo`。

**设计决策：mapper-less 的 `@TableName` 实体默认跳过 + debug 日志，不调用 `initTableInfo()` 补齐。**

理由：

1. `initTableInfo()` 会写入 `TABLE_INFO_CACHE` / `TABLE_NAME_INFO_CACHE` 两个进程级全局 Map。多数据源下把非主库实体塞进全局缓存，会污染主库视图 —— 与 §3 的数据源感知目标直接冲突
2. 无 Mapper 的实体在运行期不会被 MP 使用，其映射错误不会引发线上故障，校验它属于 YAGNI 之外的收益
3. `ClassPathScanningCandidateComponentProvider` 扫描 `base-packages` 仅用于**识别并记录**被跳过的实体，不参与校验

`base-packages` 留空时，回退到 `AutoConfigurationPackages.get(beanFactory)`（即 `@SpringBootApplication` 所在包）。

### 6.3 期望侧元数据提取（已在 MP 3.5.15 上逐项实测）

实测确认的 `TableInfo` 语义，直接塑造了实现细节：

| 事实 | 实测结果 | 对实现的影响 |
|---|---|---|
| `getFieldList()` 是否含主键字段 | **不含** | 主键列必须单独从 `getKeyColumn()` 取，不能只遍历 fieldList |
| `@TableField(exist=false)` | **已被 MP 排除** | 无需自行过滤 |
| `@TableField(select=false)` | **仍在 fieldList 中** | 参与校验（列确实存在于表中，正确） |
| 无 `@TableId` 的实体 | `getKeyColumn()` = `null` | 主键校验须判空跳过 |
| `@TableName(schema="other_db")` | `getTableName()` = `"other_db.t_schema"` | 查库前按首个 `.` 拆分 schema 与表名 |
| 原始类型 | `long` / `boolean` 原样保留，`isPrimitive()=true` | 类型映射前先归一化为包装类 |
| `typeHandler` | 自定义 handler 保留（如 `StringTypeHandler`） | 见下方 JSON 处理 |
| `byte[]` | 保留在 fieldList | 映射到 blob 系列 |

**期望模型构建规则**：

```
期望列集合 = getFieldList() 中的列  +  getKeyColumn()（若非空）

类型判定：
  if (fieldInfo.getTypeHandler() != null)  → 标记 SKIP_TYPE
      理由：自定义 TypeHandler（含 JacksonTypeHandler）的列通常是 JSON，
            无法从 Java 类型可靠反推 MySQL 类型，跳过类型校验只做存在性校验
  else if (fieldInfo.getJdbcType() != null) → 以显式 jdbcType 为准
  else                                      → 用 propertyType 查 MySqlTypeMapper
```

### 6.4 实际侧读取：单次批量查询

`DatabaseSchemaReader` 用 `DataSource` 直连 JDBC（不经 MP 的 SqlSession），每个数据源一次往返：

```sql
SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, COLUMN_TYPE
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = ? AND TABLE_NAME IN (?, ?, ...)
```

要点：

- `TABLE_SCHEMA` 取表名的 schema 前缀（若有），否则取 `DATABASE()`
- **表存在性可由此单次查询推出**：MySQL 的表至少有一列，因此「表存在于 COLUMNS 结果中」等价于「表存在」。无需额外查 `information_schema.TABLES`
- `IN` 列表按参数个数分批（阈值 500），避免超长 SQL

**可测性设计**：行 → `ActualTable` 的映射抽成纯函数 `mapRows(List<Map<String,Object>>)`，单测直接覆盖，无需数据库。

### 6.5 编排流程

```java
class SchemaValidateRunner implements SmartInitializingSingleton {
    public void afterSingletonsInstantiated() {
        if (!props.isEnabled()) return;

        List<SchemaIssue> issues = new ArrayList<>();
        for (SchemaUnit unit : metadataSource.load()) {
            ExpectedSchema expected = expectedSchemaBuilder.build(unit);
            ActualSchema   actual   = reader.read(unit.dataSource(), expected.tableNames());
            SchemaSnapshot snapshot = new SchemaSnapshot(unit.name(), expected, actual);

            for (SchemaValidator v : validators) {
                if (!props.isCheckEnabled(v.type())) continue;
                try {
                    issues.addAll(v.validate(snapshot));
                } catch (Exception e) {
                    issues.add(SchemaIssue.ofValidatorFailure(v.type(), unit.name(), e));
                }
            }
        }

        if (issues.isEmpty()) { log.info("..."); return; }

        if (props.getAlert().isEnabled()) {
            try { alertSender.send(issues); }
            catch (Exception e) { log.warn("预警发送失败，忽略", e); }   // 旁路，绝不阻断
        }
        if (props.isFailFast()) throw new SchemaValidateException(issues);
        log.error("Schema 校验未通过但 fail-fast=false，继续启动。问题数={}", issues.size());
    }
}
```

### 6.6 类型映射（`MySqlTypeMapper`）

期望侧得到 Java 类型后，映射为「允许的 MySQL `DATA_TYPE` 集合」。比较的是 `DATA_TYPE`（小写，如 `bigint`、`varchar`），不比较 `COLUMN_TYPE`（含长度精度）。

**strict 模式**：`DATA_TYPE` 必须等于该 Java 类型的唯一规范类型。

**loose 模式**（默认）：允许安全宽化 —— 即 Java 侧能无歧义容纳 DB 侧的值。

| Java 类型 | strict 唯一值 | loose 允许集合 |
|---|---|---|
| `Long` / `long` | `bigint` | `bigint`, `int`, `mediumint`, `smallint`, `tinyint` |
| `Integer` / `int` | `int` | `int`, `mediumint`, `smallint`, `tinyint` |
| `Short` / `short` | `smallint` | `smallint`, `tinyint` |
| `Byte` / `byte` | `tinyint` | `tinyint` |
| `Boolean` / `boolean` | `tinyint` | `tinyint`, `bit` |
| `BigDecimal` | `decimal` | `decimal`, `numeric`, `bigint`, `int`, `mediumint`, `smallint`, `tinyint`, `double`, `float` |
| `Double` / `double` | `double` | `double`, `float`, `decimal`, `numeric` |
| `Float` / `float` | `float` | `float` |
| `String` | `varchar` | `varchar`, `char`, `text`, `tinytext`, `mediumtext`, `longtext`, `enum`, `set`, `json` |
| `LocalDate` | `date` | `date` |
| `LocalTime` | `time` | `time` |
| `LocalDateTime` | `datetime` | `datetime`, `timestamp` |
| `java.util.Date` | `datetime` | `datetime`, `timestamp`, `date`, `time` |
| `Instant` / `OffsetDateTime` / `ZonedDateTime` | `datetime` | `datetime`, `timestamp` |
| `byte[]` | `blob` | `blob`, `tinyblob`, `mediumblob`, `longblob`, `varbinary`, `binary` |

映射表未命中的 Java 类型 → 产出 `SchemaIssue` 级别为 `UNKNOWN_TYPE`，**不计入失败**，仅 info 日志提示。避免枚举类型（`MybatisEnumTypeHandler`）、自定义值对象等造成误报。

**已知限制（明确记录）**：MP 的 `TableInfo` 不保留 `varchar` 长度信息（Java 侧无长度来源），因此**不做长度校验**。`String(64)` 映射到 `varchar(128)` 不会报警。这是有意识的取舍 —— 长度校验会引入高误报且需要白名单维护。

### 6.7 企业微信预警

- 鉴权：仅 webhook key（URL 内 `key=` 参数），无签名计算
- 消息类型：`markdown`
- 发送策略：**本次所有问题汇总为一条消息**；超过 `max-bytes-per-message`（默认 **2048 字节**）时按问题块分片为多条。默认值取保守值：企业微信 markdown 的 content 上限约 4096 字节，但计数器按 UTF-8 字节且含 markdown 标记，2048 留足余量避免边界失败。确切上限需真机验证后再调整（见 §8.3）
- 分片规则：以「单个问题」为最小不可分单元（保证消息可读），逐块累加直到接近阈值

消息示例：

```
## ⚠️ 数据库 Schema 校验未通过

**数据源**：default
**检测时间**：2026-12-11 23:50:00
**问题总数**：5

### 1. 表不存在（1）
> `t_order_log`

### 2. 字段缺失（3）
> **t_order**：`user_name`、`status`
> **t_user**：`nickname`

### 3. 类型不匹配（1）
> **t_order**：`amount` 期望 `decimal`（BigDecimal），实际 `varchar`
```

按「问题类型 → 表」两级归并，避免同一表的多条问题重复出现表名。

**HTTP 细节**：`POST`、`Content-Type: application/json`、连接/读取超时各 3 秒。企业微信响应 `errcode != 0` 视为失败并 warn 日志。

`AlertSender` 扩展方式：新增实现类 + `@ConditionalOnProperty(prefix="mp.schema-validate.alert", name="type", havingValue="<新值>")`，配置里把 `type` 改为新值即切换。校验器与预警渠道的自动配置类分开（`@ConditionalOnProperty` 于各自内部类上），避免改 `alert.type` 时误伤校验器注册。

### 6.8 异常处理策略

| 场景 | 处理 | 是否阻断 |
|---|---|---|
| 预警发送失败（网络/非零 errcode） | warn 日志 | 否 —— 预警是旁路，不能成为新故障点 |
| 查库失败（连接/权限/SQL 错） | 转为一条 `SchemaIssue` | 是（若 fail-fast）—— 校验做不了等价于校验未通过 |
| 单个 validator 抛异常 | 捕获，转为 `SchemaIssue` | 是（若 fail-fast）—— 不让一个校验器炸掉整轮 |
| 实体类型无法映射 | `UNKNOWN_TYPE`，info 日志 | 否 |

---

## 7. 测试方案

环境实测：**本机 Docker daemon 未运行**，Testcontainers 不可用。因此采用「单测全覆盖 + 可手动运行的 demo」策略。

### 7.1 单元测试（无需数据库，默认执行）

关键技术：已实测证明**可以脱离数据库构造真实的 `TableInfo`** —— 用内存 `Configuration` + 代理 `DataSource`，调用 `TableInfoHelper.initTableInfo(new MapperBuilderAssistant(cfg, ns), Entity.class)`。这使期望侧逻辑获得完全真实的测试夹具。

| 测试类 | 覆盖内容 |
|---|---|
| `MySqlTypeMapperTest` | 映射表逐项；loose 宽化边界；strict 精确匹配；未知类型走 UNKNOWN_TYPE |
| `ExpectedSchemaBuilderTest` | 用真实 `TableInfo` 夹具覆盖 §6.3 全部实测语义：主键单独提取、exist=false 已被排除、select=false 保留、无 @TableId 判空、schema 前缀拆分、原始类型归一化、typeHandler 存在时 SKIP_TYPE、byte[] |
| `TableExistsValidatorTest` | 表缺失 / 全部存在 |
| `ColumnExistsValidatorTest` | 缺列 / 多列（DB 多出的列不报）/ 全对 |
| `ColumnTypeValidatorTest` | loose 通过、loose 拒绝、strict 拒绝宽化、SKIP_TYPE 跳过 |
| `DatabaseSchemaReaderTest` | `mapRows()` 纯函数：正常行、schema 前缀拆分、IN 分批 |
| `SchemaIssueGroupingTest` | 问题按「类型→表」归并 |
| `WeComMessageBuilderTest` | markdown 渲染、@人、单条不分片、超 `max-bytes-per-message` 分片且不切断单条问题 |
| `SchemaValidateRunnerTest` | mock 依赖：disabled 直接返回；无问题不发预警；alert 抛异常不阻断；fail-fast=true 抛 `SchemaValidateException`；fail-fast=false 只记日志；validator 抛异常被转成 issue |
| `MpSchemaValidatePropertiesTest` | `checks` 缺省为 true；显式 false 生效；未知类型默认 true；`mode` 非法值报错 |

### 7.2 集成测试（`@Tag("integration")`，默认跳过）

`mvn test -Dgroups=integration` 手动触发，需本地 MySQL（`localhost:3306`，账号见 `application-it.yml`）。

| 测试 | 验证内容 |
|---|---|
| `SchemaValidateFailFastIT` | **核心**：造 schema 不一致 + `fail-fast=true`，断言 `SpringApplication.run` 抛出 `SchemaValidateException` 且上下文未就绪 |
| `SchemaValidatePassIT` | schema 一致时正常启动，无预警调用 |
| `SchemaValidateAlertIT` | 用本地 stub HTTP server 顶替 webhook，断言消息体 markdown 结构与字节数上限 |
| `TableInfoHelperIntegrationIT` | 断言 `TableInfo.getConfiguration().getEnvironment().getDataSource()` 链路在真实 Spring 上下文中确实指向期望数据源 |

若确认 CI 环境有 Docker，后续可把 `SchemaValidateFailFastIT` 迁到 Testcontainers，届时删除 `application-it.yml` 的手工配置要求。

### 7.3 Demo 模块

`mp-schema-validate-demo`：跑 `mvn -pl mp-schema-validate-demo spring-boot:run` 即可观察三种行为。

- `schema.sql` 建一份**故意与实体不一致**的表结构（缺一个字段、一个字段类型错、缺一张表）
- 提供 profile 切换：`--spring.profiles.active=pass`（结构一致）/ `warn`（不一致 + fail-fast=false）/ `fail`（不一致 + fail-fast=true，观察进程非零退出并打印问题清单）
- `application.yml` 内企业微信 webhook 留空占位，启用需自行填入，避免误发

---

## 8. 必须实证的风险点

以下三项是本设计的关键假设，实施时必须由测试实证，不可仅凭文档断言：

1. **异常传播路径**：`afterSingletonsInstantiated()` 抛出的 `RuntimeException` 确实导致 `SpringApplication.run()` 抛出、进程非零退出（`SchemaValidateFailFastIT`）
2. **数据源归属链路**：真实 Spring 上下文下 `TableInfo → Configuration → Environment → DataSource` 指向期望数据源（`TableInfoHelperIntegrationIT`）
3. **企业微信 markdown 字节上限**：以实测响应为准校准 `max-bytes-per-message` 默认值（`SchemaValidateAlertIT` 用 stub 验证分片逻辑本身；上限值需查企业微信文档或真机验证）

---

## 9. 依赖版本

| 依赖 | 版本 | 说明 |
|---|---|---|
| Java | 17 | Spring Boot 3 要求 |
| Spring Boot | 3.5.7 | 本机 `.m2` 已有 |
| `mybatis-plus-spring-boot3-starter` | 3.5.15 | 本机 `.m2` 已有；其 boot3 starter 内部对齐 Spring Boot 3.4.1 |
| `com.mysql:mysql-connector-j` | 由 Boot BOM 管理 | runtime scope |
| 测试 | JUnit 5, AssertJ, Mockito | `spring-boot-starter-test` |

starter 的 MP 依赖使用 `optional=true`：宿主应用必然已引入 MP，starter 只编译期依赖其 API，不传递强绑定版本。
