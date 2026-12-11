# 交付进度

**更新**：2026-12-12
**分支**：`feat/mp-schema-validate-starter`（仓库根 = 工作目录 `e:\WorkSpace\GitHub\meteor-stater`）
**状态**：暂停（用户要求停止）

---

## 一、文档（已完成，可直接给别人看）

| 文件 | 内容 |
|---|---|
| [设计文档](docs/superpowers/specs/2026-12-11-mp-schema-validate-design.md) | 架构、配置模型、校验规则、已定决策、刻意不做项 |
| [实施计划](docs/superpowers/plans/2026-12-12-mp-schema-validate.md) | 21 个任务 / 122 个步骤，含逐字代码与实测事实 |

两份额外事实清单已写入实施计划顶部「环境前置事实」表，都是实测得出的，不要重新探索。

## 二、代码进度：完成 6 / 21 个任务

| 任务 | 内容 | 提交 | 测试 |
|---|---|---|---|
| 0 | Maven 骨架（子模块不依赖本仓库 parent，可整目录拷走） | `28289c4` | 构建通过 + 仓库外独立构建通过 |
| 1 | `IssueKind` / `SchemaIssue` / `SchemaValidateException` | `b553d29` | 4 |
| 2 | `TypeCheckMode` / `MpSchemaValidateProperties` | `b553d29` | 5 |
| 3 | `TableKey` / `ExpectedColumn` / `ExpectedTable` / `ExpectedSchema` | `b7bcf87` | 6 |
| 4 | `ExpectedSchemaBuilder`（含 `TableInfoFixtures` 夹具） | `b7bcf87` | 10 |
| 5 | `SchemaUnit` / `SchemaMetadataSource` / `SingleDataSourceMetadataSource` / `EntityScanner`（最小版） | `beb1fb8` | 6 |
| 6 | `EntityScanner` 包扫描 + `BasePackageResolver` | `69f4e3d` | 8 |

另有一次修正提交 `48ad5af`（修 Surefire 配置）。

**当前全量单元测试：39 项全绿。** 集成测试尚未编写。

未完成：Task 7～20（实际侧读取、类型映射、三个校验器、企业微信预警、编排入口、自动配置、集成测试、demo、README）。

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

## 四、待办：Task 6 质量审查提出、尚未处理的 6 项

质量审查已返回（结论：**With fixes**），以下几项**尚未动手**。按严重度排列，前 3 项建议做，后 3 项可选：

1. **测试断言有盲区（Important）** —— 扫的是整个 `metadata` 测试包，`TableInfoFixtures$WithSchema` 混在里面，导致 `findsTableNameAnnotatedClassesNotInRegistry` 等断言在「扫描器漏掉目标类」时**仍会通过**；`registeredTableNameIsMatchedCaseInsensitively` 甚至扫出空集也能过。修法：把夹具挪到独立包，断言改用 `containsExactly`。
2. **`@TableName(autoResultMap = true)` 被误报（Important）** —— 该注解的 value 默认是空串，而 MP 会从类名推导表名。实测：MP 推出 `empty_default`，扫描器却把它当 mapper-less 上报。修法：`annotation.value()` 为空白则跳过。
3. **空注册表时丢失全部诊断（Important）** —— `SingleDataSourceMetadataSource.load()` 在注册表为空时提前返回，根本不会调用扫描器，也就报不出「实体没被 MP 识别」这个最该报的场景。属 Task 5 的 API 形状问题。
4. **扫描器会评估 `@Profile` / `@Conditional`（Important）** —— 用的是 `StandardEnvironment` 而非应用环境。
5. **空白包名会扫类路径根（Important）** —— `base-packages` 配成空串会被当成显式配置。
6. **反引号表名绕过匹配（Important）** —— `TableKey.parse` 只在前者含 `.` 时才去反引号。

## 五、未验证 / 存疑

- **质量审查者声称的 `@Profile` 过滤**：我独立复核时，探针包扫描返回 `count=0`（连不带 `@Profile` 的类也没扫到），**与审查者的描述不符**。可能是我的探针写错了（源文件创建失败，只跑了旧 class），**结论未定**。
- **企业微信 markdown 的精确字节上限**：未真机验证，默认取保守值 2048。
- 计划中给 subagent 用的 prompt 未写进任何文件，只在会话里。

## 六、如何继续

```
mvn -pl mp-schema-validate-starter test        # 39 项单元测试
mvn -pl mp-schema-validate-starter test -Pintegration   # 加跑集成测试（尚无）
```

从 Task 7 继续（`DatabaseSchemaReader`，实际侧读 `information_schema`）。建议先花一轮处理上面第 1～3 项 —— 它们影响后续任务的测试可信度。
