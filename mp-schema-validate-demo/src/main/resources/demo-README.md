# mp-schema-validate-starter 演示

## 前置

本地 MySQL 可连，`root`/`root`。需先建库：

```sql
CREATE DATABASE IF NOT EXISTS mp_schema_demo DEFAULT CHARACTER SET utf8mb4;
```

`spring.sql.init` 会在启动时执行 `schema.sql` 建表（故意与实体不一致）。

## 三种行为

### 1. 预警不阻断（默认）

```bash
mvn -pl mp-schema-validate-demo spring-boot:run
```

期望：应用**正常启动**，日志里打印 3 类问题（表不存在、字段缺失、类型不匹配），
进程继续运行。因为 `fail-fast: false`。

### 2. 排除干扰项后仍会失败

```bash
mvn -pl mp-schema-validate-demo spring-boot:run -Dspring-boot.run.profiles=fail
```

期望：`fail-fast: true` 生效，启动**失败**，控制台抛出
`SchemaValidateException`，进程非零退出，异常消息里列出问题清单。

### 3. 校验通过

`pass` profile 把建表脚本换成与实体完全一致的 `schema-pass.sql`（含 `t_ghost` 表），
并用 `fail-fast: true`：

```bash
mvn -pl mp-schema-validate-demo spring-boot:run -Dspring-boot.run.profiles=pass
```

期望：正常启动，日志显示「Schema 校验通过」。

> `spring.sql.init` 的建表脚本由 `SqlDataSourceScriptDatabaseInitializer` 在
> 普通 Bean 初始化阶段执行，而本 starter 的校验在
> `SmartInitializingSingleton.afterSingletonsInstantiated()`（全部单例就绪之后）
> 才执行，因此脚本一定先于校验运行。

### 4. 企业微信预警

在 `application.yml` 填入真实 webhook 地址，把 `mp.schema-validate.alert.enabled`
改为 `true`，再按第 1 种方式启动，即可在群里收到一条 markdown 汇总消息。

## 逐项开关

关掉类型校验、只留存在性校验：

```bash
mvn -pl mp-schema-validate-demo spring-boot:run \
  -Dspring-boot.run.arguments=--mp.schema-validate.checks.column-type=false
```
