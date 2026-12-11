# 交付进度

**更新**：2026-12-12
**分支**：`feat/mp-schema-validate-starter`（仓库根 = 工作目录 `e:\WorkSpace\GitHub\meteor-stater`）
**状态**：进行中（已完成 Task 0～16，中断在 Task 17 之前）

---

## 一、文档（已完成，可直接给别人看）

| 文件 | 内容 |
|---|---|
| [设计文档](docs/superpowers/specs/2026-12-11-mp-schema-validate-design.md) | 架构、配置模型、校验规则、已定决策、刻意不做项 |
| [实施计划](docs/superpowers/plans/2026-12-12-mp-schema-validate.md) | 21 个任务 / 122 个步骤，含逐字代码与实测事实 |

两份额外事实清单已写入实施计划顶部「环境前置事实」表，都是实测得出的，不要重新探索。

## 二、代码进度：完成 16 / 21 个任务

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

另有一次修正提交 `48ad5af`（修 Surefire 配置）、`936eb79`（审查遗留第 1～3 项）。

**当前全量单元测试：120 项全绿**（`mvn -B -pl mp-schema-validate-starter test` → BUILD SUCCESS）。集成测试尚未编写。

未完成：Task 17～20（fail-fast 阻断启动的集成测试、其余集成测试、demo、README）。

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
| `mvn ... \| Select-String` 的退出码不可信 | 过滤后 pwsh 仍报 `[exit code: 1]`，实际 BUILD SUCCESS、用例全绿 | 判定成败只看 `BUILD SUCCESS/FAILURE` 与 `Tests run:` 行 |

## 四、待办：Task 6 质量审查提出、尚未处理的 3 项

质量审查结论为 **With fixes**，共 6 项。前 3 项**已修**（提交 `936eb79`）：夹具挪到独立包并改 `containsExactly`、`@TableName(autoResultMap = true)` 空 value 不再误报、空注册表也调用扫描器。以下 3 项**尚未动手**（均为可选，按原严重度排列）：

4. **扫描器会评估 `@Profile` / `@Conditional`（Important）** —— 用的是 `StandardEnvironment` 而非应用环境。**结论未定**：独立复核时探针包扫描返回 `count=0`（连不带 `@Profile` 的类也没扫到），与审查者描述不符，可能是探针写错了。
5. **空白包名会扫类路径根（Important）** —— `BasePackageResolver.resolve` 把「非空 list」当显式配置，`base-packages` 里若含空串会原样下传。
6. **反引号表名绕过匹配（Important）** —— `TableKey.parse` 只在前者含 `.` 时才去反引号。

## 五、未验证 / 存疑

- **企业微信 markdown 的精确字节上限**：未真机验证，默认取保守值 2048（spec §8.3、计划末表同此）。
- **`@Profile` 过滤**：见上第 4 项，结论未定。
- 计划中给 subagent 用的 prompt 未写进任何文件，只在会话里。

## 六、如何继续

```
mvn -B -pl mp-schema-validate-starter test                 # 120 项单元测试
mvn -B -pl mp-schema-validate-starter test -Pintegration   # 加跑集成测试（尚无）
```

从 **Task 17** 继续（计划文件第 4865 行起）：`SchemaValidateFailFastIT` —— 全计划最重要的测试，用真实 `SpringApplication.run()` 实证「异常能真正阻断启动」（spec §8.1 列为必须实证的风险点），无需数据库。之后是 Task 18～20（其余集成测试、demo、README）。
