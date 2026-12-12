# 交付进度

**更新**：2026-12-12
**分支**：`feat/mp-schema-validate-starter`（仓库根 = 工作目录 `e:\WorkSpace\GitHub\meteor-starter`）
**状态**：已完成（Task 0～20 全部完成，计划末「完成标准」7 条逐条核对通过；质量审查 6 项也已全部处理；MyBatis-Plus 废弃 API 告警已消除）

---

## 一、文档（已完成，可直接给别人看）

| 文件 | 内容 |
|---|---|
| [设计文档](docs/superpowers/specs/2026-12-11-mp-schema-validate-design.md) | 架构、配置模型、校验规则、已定决策、刻意不做项 |
| [实施计划](docs/superpowers/plans/2026-12-12-mp-schema-validate.md) | 21 个任务 / 122 个步骤，含逐字代码与实测事实 |
| [README](README.md) | 对外说明：特性、快速开始、配置项、扩展方式、明确不做项 |

两份额外事实清单已写入实施计划顶部「环境前置事实」表，都是实测得出的，不要重新探索。

## 二、代码进度：完成 20 / 20 个任务

| 任务 | 内容 | 提交 | 用例 |
|---|---|---|---|
| 0 | Maven 骨架（子模块不依赖本仓库 parent，可整目录拷走） | `28289c4` | 构建通过 + 仓库外独立构建通过 |
| 1 | `IssueKind` / `SchemaIssue` / `SchemaValidateException` | `b553d29` | 4 |
| 2 | `TypeCheckMode` / `MpSchemaValidateProperties` | `b553d29` | 5 |
| 3 | `TableKey` / `ExpectedColumn` / `ExpectedTable` / `ExpectedSchema` | `b7bcf87` | 6 |
| 4 | `ExpectedSchemaBuilder`（含 `TableInfoFixtures` 夹具） | `b7bcf87` | 10 |
| 5 | `SchemaUnit` / `SchemaMetadataSource` / `SingleDataSourceMetadataSource` / `EntityScanner`（最小版） | `beb1fb8` | 9 |
| 6 | `EntityScanner` 包扫描 + `BasePackageResolver` | `69f4e3d` | 7 + 3 |
| 7 | `DatabaseSchemaReader` / `ActualSchema` / `ActualTable` / `ActualColumn` | `d9d53d6` | 7 |
| 8 | `MySqlTypeMapper`（loose/strict 两种模式） | `0e8f2da` | 14 |
| 9 | `SchemaSnapshot` / `SchemaValidator` | `ab896ee` | 1 |
| 10 | `TableExistsValidator`（`table-exists`） | `98f7e9d` | 5 |
| 11 | `ColumnExistsValidator`（`column-exists`） | `80a6426` | 6 |
| 12 | `ColumnTypeValidator`（`column-type`） | `80fc364` | 9 |
| 13 | `WeComMessageBuilder`（种类→表两级归并 + 分片） | `f8c8276` | 8 |
| 14 | `AlertSender` / `WeComAlertSender`（失败仅记日志） | `26377e1` | 9 |
| 15 | `SchemaValidateRunner`（编排 + fail-fast + 预警旁路） | `000bb0d` | 10 |
| 16 | `SchemaValidateAutoConfiguration` + `AutoConfiguration.imports` | `1694c3c` | 7 |
| 17 | `SchemaValidateFailFastIT`（真 `SpringApplication.run()` 实证阻断） | `194e356` | 4（IT） |
| 18 | `MySqlSchemaReaderIT`（真 MySQL 读取）+ `MetadataSourceChainIT`（数据源归属链路） | `ac0f3c7` | 3 + 1（IT） |
| 19 | `mp-schema-validate-demo`（通过 / 预警不阻断 / 阻断三种行为实测 + fat jar） | `90f9b87` | 3 种行为人工实测 |
| 20 | README + 全量构建收尾 | `00c22b1` | — |

另有一次修正提交 `48ad5af`（修 Surefire 配置）、`936eb79`（审查遗留第 1～3 项）、`c32d55f`（进度记录到 Task 16）、`7005c46`（demo 实测发现的 schema 键缺陷，见下表）、`7830067`（审查遗留第 4～6 项，见第四节）、`4527e9d`（`TableInfo#getConfiguration()` 废弃告警处理，见第四节末）。

**当前测试与构建状态**（2026-12-12 20:53 实跑）：

| 命令 | 结果 |
|---|---|
| `mvn -B -pl mp-schema-validate-starter test` | **129 项全绿**（BUILD SUCCESS） |
| `mvn -B -pl mp-schema-validate-starter test -Pintegration` | **137 项全绿**（含 3 个 IT 类：4 + 3 + 1，全部真跑未跳过；本机 MySQL 3306 可用） |
| `mvn -B clean install` | **BUILD SUCCESS**（三个模块，demo 产出可执行 fat jar） |

未完成：无。

## 三、已修掉的坑（都是实测发现，不是推断）

| 坑 | 现象 | 修法 |
|---|---|---|
| Surefire 默认 includes 不含 `*IT.java` | `mvn test -Pintegration` 报 `Tests run: 0` 却 BUILD SUCCESS，集成测试被静默跳过 | 显式加 `**/*Test.java` / `**/*Tests.java` / `**/*IT.java` |
| profile 内加 `<groups>` | `-Pintegration` 变成「只跑集成」，单元测试被跳过 | 删掉 groups，只留 `excludedGroups` override |
| `clean` / `failsafe` 未锁版本 | 会退到 Maven 内置老版本 | 补 `clean-plugin 3.4.1`、`failsafe 3.5.4` |
| 无 parent 时 BOM 不带 `pluginManagement` | Maven 3.8.1 用内置 compiler-plugin 3.1，报「不支持源选项 5」 | 自己写 `pluginManagement` 锁全部插件版本 |
| `repackage` 无 main class 时构建失败 | `Unable to find main class` | Task 0 不声明该插件，Task 19 建好主类再加回 |
| DataSource 代理桩返回 null | `hashCode()` 拆箱 NPE（`intValue()` on null） | 桩对 `hashCode`/`equals`/`toString` 返回可用值 |
| `TableInfo` 全局缓存陷阱 | 换 Configuration 重新 `initTableInfo` 会替换全局缓存条目 | 测试夹具全类共用同一 Configuration |
| 计划漏写 slf4j 依赖 | Task 14 的 `import org.slf4j.Logger/LoggerFactory` 编译报「程序包 org.slf4j 不存在」（Task 15 的 `SchemaValidateRunner` 同样依赖它） | `pom.xml` 补 `org.slf4j:slf4j-api`（`optional`，版本由 spring-boot BOM 管），提交 `26377e1` |
| 计划的分片算法与自己的测试矛盾 | `WeComMessageBuilder` 以「整个种类块」为分片单位，`oversizedPayloadIsSplitWithoutCuttingAnIssue` 断言 `>1` 条却只发出 1 条（200 条缺列问题挤在一条里，远超企业微信上限） | 改为**行级**分片单位（种类标题 / 每表一行 / 每条无表问题一行）：单行不可再切、单行超阈值也照发；只有「当前消息已有内容行」时才允许切分，续片重复携带种类标题。17 个测试全绿，提交 `f8c8276` |
| 自动配置测试设 `fail-fast=true` 会依赖执行顺序 | `TableInfoHelper` 注册表是进程级 static，同 JVM 先跑过的测试类会留下实体，读库失败即抛异常 → 上下文 refresh 失败 | `propertiesAreBound` 加 `mp.schema-validate.enabled=false`（只影响运行期是否校验，不影响属性绑定断言），提交 `1694c3c` |
| 计划里 `ChainMapper implements BaseMapper` 编译不过 | `ChainMapper不是抽象的, 并且未覆盖...抽象方法 <E>selectObjs(Wrapper<ChainEntity>, ResultHandler<E>)` | 改成 `interface ChainMapper extends BaseMapper<ChainEntity>`，提交 `ac0f3c7` |
| **未限定 schema 的期望键与限定实际键不匹配** | **demo 实测发现**：库里明明有 `t_order`/`t_user`，demo 却把三张表全报「表不存在」。期望键来自 `@TableName`（未写 schema 时是 `TableKey(null, "t_order")`），实际键来自 `information_schema`（必带具体 schema，如 `TableKey("mp_schema_demo", "t_order")`），`Map.containsKey` 直接判不等 | `ActualSchema#table/hasTable` 对**未限定**键按表名回退匹配（限定键仍精确匹配，避免跨库误判），补 `ActualSchemaTest` 4 项回归；修后 demo 恰好报出预期的 3 条（缺表 / 缺列 / 类型不符），提交 `7005c46` |
| PowerShell 里用 `&` 给 java 传 `-D` 参数会被拆坏 | 报 `ClassNotFoundException: /encoding=UTF-8` | 改用环境变量 `JAVA_TOOL_OPTIONS`，或用 `Start-Process -ArgumentList` |
| demo 日志中文乱码 / 读日志报 not valid UTF-8 | 控制台与重定向文件可能是 GBK 或 UTF-16LE，`Select-String` 用中文模式匹配不到 | 先读字节、按 0 字节占比判 UTF-16LE，再用 UTF-8/GBK 兜底解码；过滤用 ASCII 模式（如 `SchemaValidateException`） |
| `mvn ... \| Select-String` 的退出码不可信 | 过滤后 pwsh 仍报 `[exit code: 1]`，实际 BUILD SUCCESS、用例全绿 | 判定成败只看 `BUILD SUCCESS/FAILURE` 与 `Tests run:` 行 |

## 四、Task 6 质量审查的 6 项：已全部处理

质量审查结论为 **With fixes**，共 6 项，现已全部修完：

前 3 项（提交 `936eb79`）：夹具挪到独立包并改 `containsExactly`、`@TableName(autoResultMap = true)` 空 value 不再误报、空注册表也调用扫描器。

后 3 项（提交 `7830067`，均按 TDD 先写失败测试再改实现）：

4. **扫描器按应用环境求值条件注解** —— `EntityScanner` 新增 `(packages, excludeTables, Environment)` 构造器，`findCandidateComponents` 前 `provider.setEnvironment(environment)`；自动配置注入 `Environment`。回归测试 `profileGatedEntityIsReportedWhenItsProfileIsActive`（RED 时该实体确实被漏报）、`profileGatedEntityIsSkippedWhenItsProfileIsInactive`（反向保证）。原「结论未定」的探针写错了：`StandardEnvironment` 下 `@Profile("prod")` 实体在 prod 激活时会被静默跳过，这就是漏报路径。
5. **空白包名不再下传** —— `BasePackageResolver.resolve` 过滤 null/空白并 trim；过滤后为空则回退到 `AutoConfigurationPackages`（空串在 Spring 扫描器里等于类路径根）。回归测试 `blankConfiguredEntriesAreDropped`、`allBlankConfiguredEntriesFallBackToAutoConfigurationPackages`。
6. **单段表名也去反引号** —— `TableKey.parse` 无 `.` 的分支同样走 `unquote`，`@TableName("`t_order`")` 不再匹配失败。回归测试 `singleSegmentBacktickQuotedNameIsUnquoted`（RED 时 `but was: "`t_order`"`）。

（另有一项由 demo 实测发现、并已修的缺陷见第三节末——它是真实使用路径上抓到的，不是审查推断。）

### 附：`TableInfo#getConfiguration()` 废弃告警（提交 `4527e9d`）

编译时 `SingleDataSourceMetadataSource.java:114/117` 会有 3 条 `TableInfo 中的 getConfiguration() 已过时` 警告。排查结论：**不是缺陷，无需改行为**，只加 `@SuppressWarnings("deprecation")` 并注明依据。

- 废弃起点是 MP **3.5.3.2**，标注在 `configuration` 字段上（`@Getter` + `@Setter(AccessLevel.NONE)` + `@Deprecated`），Lombok 把注解复制到了生成的 getter 上；javadoc 原文：「初始化阶段可以使用一下,后期尽量避免在容器初始化完成之后再继续调用此方法」。
- **官方没有替代 API**：`TableInfo` 只有唯一构造器 `TableInfo(Configuration, Class)`，没有 setter，`configuration` 恒由 MP 注入，因此 `resolveDataSource` 里取到的值不会为 null。
- **MP 自身仍在用**：`TableInfoHelper#initTableInfo` 用 `targetTableInfo.getConfiguration()` 比较 Configuration（多 `SqlSessionFactory` 时重新初始化），`initTableName` 也取 `tableInfo.getConfiguration()`。
- **调用时点在允许窗口内**：`SchemaValidateRunner#afterSingletonsInstantiated` 执行时 `refresh()` 尚未返回、`ApplicationReadyEvent` 未发，属于「初始化阶段」。
- 真实隐患（当前不触发）：`TableInfoHelper.TABLE_INFO_CACHE` 是 `static Map<Class<?>, TableInfo>` 全局缓存，同一实体只留最后初始化的那份 `TableInfo`；将来支持多数据源时可能按错误的 DataSource 分组。彻底消除需要改成「自动配置注入 DataSource」的方案，单数据源阶段不值得动。
- 验证：`mvn -pl mp-schema-validate-starter clean compile -Dmaven.compiler.showDeprecation=true` 警告从 3 条降为 0；`mvn -pl mp-schema-validate-starter test` 仍 129 项全绿。

## 五、未验证 / 存疑

- **企业微信预警的真实发送路径未验证**：demo 的 `alert.enabled=false` 且 `webhook-url` 留空，实测覆盖的是「不发预警」分支；`WeComAlertSender` 的发送路径只经单测（桩/假服务端）验证，未对真实企业微信机器人发过消息。
- **企业微信 markdown 的精确字节上限**：未真机验证，默认取保守值 2048（spec §8.3、计划末表同此）。
- ~~**`@Profile` 过滤**：结论未定~~ —— 已于 `7830067` 修复并有正反两项回归测试，见第四节第 4 项。
- 计划中给 subagent 用的 prompt 未写进任何文件，只在会话里。
- `@AutoConfiguration(after = MybatisPlusAutoConfiguration.class)` 的排序只在单测上下文与 demo 里成立，未在真实多模块宿主应用验证（计划末表已列此风险）。

## 六、如何继续

```
mvn -B -pl mp-schema-validate-starter test                 # 129 项单元测试
mvn -B -pl mp-schema-validate-starter test -Pintegration   # 137 项（含 3 个 IT 类，需要有真 MySQL）
mvn -B clean install                                       # 全量构建（含 demo fat jar）
```

demo 三种行为的复现方式（真 MySQL `localhost:3306`，`root/root`；应用自身 HTTP 端口 18080）：

- **预警不阻断**（默认 profile，`fail-fast=false`）：`java -jar mp-schema-validate-demo/target/mp-schema-validate-demo-1.0.0-SNAPSHOT.jar`
  → 记录 3 条问题（`[表不存在] t_ghost` / `[字段缺失] t_order 字段 coupon_code 不存在` / `[类型不匹配] t_order 期望 decimal（BigDecimal），实际 varchar`）+「fail-fast=false，继续启动」+ `Started DemoApplication`。
- **阻断启动**：`SPRING_PROFILES_ACTIVE=fail`（同命令）→ `SchemaValidateException: Schema 校验未通过，共 3 个问题`，来自 `SchemaValidateRunner.afterSingletonsInstantiated(SchemaValidateRunner.java:79)`，上下文 refresh 取消、Tomcat 未启动、进程 exit=1。
- **校验通过**：`SPRING_PROFILES_ACTIVE=pass` → 「Schema 校验通过」+ `Started DemoApplication`。

下一步（可选）：真机验证企业微信字节上限后用实测值调整 `max-bytes-per-message` 默认值；对真实企业微信机器人跑一次发送路径。
