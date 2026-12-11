# mp-schema-validate-starter 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 构建一个 Spring Boot 3 starter，在应用启动阶段校验 MyBatis-Plus 实体映射与 MySQL 实际表结构是否一致，可配置是否阻断启动，并通过企业微信机器人预警。

**Architecture:** 校验时点用 `SmartInitializingSingleton#afterSingletonsInstantiated()`，失败时抛 `SchemaValidateException` 阻断启动（早于 `ApplicationReadyEvent`，避免流量已进入后才失败）。元数据**只读** `TableInfoHelper`，按 `TableInfo → Configuration → Environment → DataSource` 归属链路分组为「数据源单元」，一期单数据源但接口形状已数据源感知。校验器与预警渠道都通过 Spring Bean 列表 + `type()` 字符串匹配实现可配置与可扩展。

**Tech Stack:** Java 17、Spring Boot 3.5.7、MyBatis-Plus 3.5.15（`mybatis-plus-spring-boot3-starter`）、MySQL、spring-web `RestClient`、JUnit 5 + AssertJ + Mockito、H2（测试）、Maven

---

## 环境前置事实（已实测，实施时不要再重新探索）

本机环境：Maven 3.8.1，`JAVA_HOME=C:\Users\meteor\.jdks\corretto-17.0.17`（Maven 实际使用 JDK 17；`java -version` 在 PATH 上是 1.8，**不要用 PATH 上的 java**）。`repo1.maven.org` 可达（HTTP 200），依赖可在线解析；所需 jar 本地 `.m2` 均已存在。

这些 MP / Spring 行为已在本机用探针程序验证，实施时直接依赖：

| 事实 | 验证方式 | 对实现的影响 |
|---|---|---|
| `SmartInitializingSingleton` 抛出的 `RuntimeException` **原样**传出 `SpringApplication.run()`，不被包装 | 实跑最小 Boot 应用，捕获到 `IllegalStateException`，root cause 是同一个异常 | fail-fast 阻断机制成立（Task 14 固化为测试） |
| MP 自动配置类 FQN 为 `com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration`，位于 boot3 starter jar | 解 jar 读 `AutoConfiguration.imports` | `@AutoConfiguration(after = ...)` 用它 |
| `TableInfo.getFieldList()` **不含主键字段** | 探针打印 fieldList | 主键列必须单独从 `getKeyColumn()` 取 |
| `@TableField(exist = false)` 已被 MP 排除在 fieldList 之外 | 探针 | 无需自行过滤 |
| `@TableField(select = false)` **仍在** fieldList 中 | 探针 | 保留校验（列确实存在于表中） |
| 无 `@TableId` 时 `getKeyColumn()` 返回 `null` | 探针 | 主键校验须判空 |
| `@TableName(schema = "other_db")` 使 `getTableName()` 返回 `"other_db.t_schema"` | 探针 | 查库前按首个 `.` 拆分 |
| 原始类型 `long` / `boolean` 原样保留，`isPrimitive() == true` | 探针 | 类型映射前归一化为包装类 |
| `typeHandler` 保留在 `TableFieldInfo.getTypeHandler()` | 探针 | 非空则跳过类型校验 |
| `TableInfoHelper.initTableInfo(assistant, clazz)` 可**脱离数据库**构造真实 `TableInfo`（内存 `Configuration` + 代理 `DataSource`） | 探针跑通 | 期望侧单测用真实 TableInfo 作夹具，不 mock 元数据 |
| **H2（`MODE=MySQL`）不能冒充 MySQL 的 `information_schema`** | 探针：H2 无 `COLUMN_TYPE` 列；`DATA_TYPE` 返回 `character varying` / `numeric` / `timestamp`，而 MySQL 返回 `varchar` / `decimal` / `datetime` | **偏离 spec §7.2**：不写 H2 版 IT 去代替 MySQL IT。改用「无数据库的 Spring 上下文 IT」（Task 17，覆盖 fail-fast）+「真 MySQL IT」（Task 18，默认跳过） |
| MP 对未标 `@TableName` 的类按下划线策略推导表名：`Normal` → `normal`，`MyEntityName` → `my_entity_name` | 探针 | 测试断言以实测表名为准，不假设 `t_` 前缀 |
| `ClassPathScanningCandidateComponentProvider` 能扫到**内部静态类**上标注的 `@TableName` | 探针：扫默认包找到 8 个内部类 | `EntityScannerTest` 用测试类内部静态类作夹具可行，不必建独立文件 |
| 空字段实体（只有一个 `@TableName`、无任何字段）`initTableInfo` 不抛异常，`getKeyColumn()` 返回 `null` | 探针 | 无需为空实体特判 |
| **`spring-boot-dependencies` BOM 只带 `dependencyManagement`，不带 `pluginManagement`** | 解 jar 看 pom：BOM 里有 `pluginManagement` 块但仅含第三方插件（flyway / jooq / kotlin 等），**不含** maven-compiler-plugin 的有效落点 | 无 parent 的 pom 必须自己写 `pluginManagement`。否则 Maven 3.8.1 用内置 compiler-plugin 3.1，不认识 `maven.compiler.release`，报「不支持源选项 5」（已实测复现并验证修复） |
| **BOM 不提供 `spring-boot-maven-plugin` 的 `repackage` 执行绑定** | 实测：无 parent 的 pom 只声明插件、不写 `executions` 时，产物是 2.2KB 普通 jar，`BOOT-INF` 计数为 0 | demo pom 最终必须显式声明 `<executions><execution><goals><goal>repackage</goal>` —— 但**要等 Task 19 有了 main class 再加**，见下一条 |
| **`repackage` 没有 main class 时会直接构建失败** | 实测：demo 骨架加 `repackage` 执行后 `mvn package` 报 `Unable to find main class`，BUILD FAILURE | 因此 Task 0 的 demo pom **不声明** spring-boot-maven-plugin；Task 19 建好 `DemoApplication` 后再加。刻意不用 `<skip>true</skip>` 占位（那是隐性债） |

---

## 文件结构

```
meteor-starter/                                     ← 工程根（git 仓库根）
├── pom.xml                                        packaging=pom, artifactId=mp-schema-validate-build
│                                                  纯聚合器：只列 <modules>，无 parent、无 dependencyManagement
├── mp-schema-validate-starter/                    ← starter jar（无 <parent>，可整目录拷走）
│   ├── pom.xml
│   └── src/
│       ├── main/java/io/github/meteor/mpschema/
│       │   ├── autoconfigure/SchemaValidateAutoConfiguration.java
│       │   ├── config/MpSchemaValidateProperties.java
│       │   ├── config/TypeCheckMode.java
│       │   ├── issue/IssueKind.java
│       │   ├── issue/SchemaIssue.java
│       │   ├── issue/SchemaValidateException.java
│       │   ├── metadata/SchemaUnit.java
│       │   ├── metadata/SchemaMetadataSource.java
│       │   ├── metadata/SingleDataSourceMetadataSource.java
│       │   ├── metadata/EntityScanner.java
│       │   ├── metadata/BasePackageResolver.java
│       │   ├── metadata/ExpectedColumn.java
│       │   ├── metadata/ExpectedTable.java
│       │   ├── metadata/ExpectedSchema.java
│       │   ├── metadata/ExpectedSchemaBuilder.java
│       │   ├── metadata/TableKey.java
│       │   ├── db/ActualColumn.java
│       │   ├── db/ActualTable.java
│       │   ├── db/ActualSchema.java
│       │   ├── db/DatabaseSchemaReader.java
│       │   ├── validate/SchemaSnapshot.java
│       │   ├── validate/SchemaValidator.java
│       │   ├── validate/TableExistsValidator.java
│       │   ├── validate/ColumnExistsValidator.java
│       │   ├── validate/ColumnTypeValidator.java
│       │   ├── validate/MySqlTypeMapper.java
│       │   ├── validate/SchemaValidateRunner.java
│       │   ├── alert/AlertSender.java
│       │   ├── alert/WeComMessageBuilder.java
│       │   └── alert/WeComAlertSender.java
│       ├── main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
│       └── test/java/io/github/meteor/mpschema/...
├── mp-schema-validate-demo/                       ← demo（同样无 <parent>；不随 starter 发布）
│   ├── pom.xml
│   └── src/main/java/... + resources/{application*.yml,schema*.sql,demo-README.md}
└── docs/superpowers/
    ├── specs/2026-12-11-mp-schema-validate-design.md
    └── plans/2026-12-12-mp-schema-validate.md      ← 本文件
```

**构建命令说明**：计划里统一用 `mvn -pl mp-schema-validate-starter ...`（在工程根执行）。也可 `cd mp-schema-validate-starter && mvn test` 直接跑 —— 正因两个子模块不继承根 pom，两种方式等价。

**分包理由：** `metadata` 是「期望侧」（从 MP 元数据推导应该长什么样），`db` 是「实际侧」（从 MySQL 读到实际长什么样），`validate` 是比对逻辑，`issue` 是共享的结果模型，`alert` 是旁路输出。两侧互不依赖，只通过 `validate.SchemaSnapshot` 汇合。

---

## Task 0: Maven 骨架与构建验证

**Files:**
- Create: `pom.xml`
- Create: `mp-schema-validate-starter/pom.xml`
- Create: `mp-schema-validate-demo/pom.xml`
- Modify: `.gitignore`

**关键约束（用户要求）**：`mp-schema-validate-starter` 必须能被**整个目录直接复制到任意项目里独立构建**。因此：

- 两个子模块的 pom **都不声明 `<parent>`**，不继承本仓库的根 pom。
- 各自用 `<dependencyManagement>` 以 `import` scope 引入 `spring-boot-dependencies` BOM。
- 根 pom 只作聚合器（`packaging=pom` + `<modules>`），子模块不引用它。

**实测得出的必要细节**：`spring-boot-dependencies` 只提供 `dependencyManagement`，**不带 `pluginManagement`**（已解 pom 确认）。所以无 parent 时必须自己写 `pluginManagement` 锁插件版本 —— 否则 Maven 3.8.1 会用内置的 compiler-plugin 3.1，它不认识 `maven.compiler.release`，构建报「不支持源选项 5」。这一条是本任务最容易踩的坑，已经踩过并验证过修复方式。

**三个已实测的 Surefire 陷阱**（都会「BUILD SUCCESS 但没跑测试」，最难发现）：

1. **默认 includes 不含 `*IT.java`**。Maven Surefire 开箱只认 `*Test.java` / `*Tests.java` / `TestCase.java`。本项目规范是集成测试一律以 `IT` 结尾，**必须显式加 `**/*IT.java` 到 includes**，否则 `mvn test -Pintegration` 会报 `Tests run: 0` 却 BUILD SUCCESS —— 集成测试被静默跳过而无人知道。连 `-Dtest=MySqlSchemaReaderIT` 也一样是 0（已实测）。
2. **profile 里不能加 `<groups>integration</groups>`**。加了之后 `-Pintegration` 变成「只跑 integration」，普通单元测试被一并跳过（已实测：普通 `mvn test` 跑 1 个单元测试，`-Pintegration` 反而只跑 1 个集成测试）。目标是「加跑」而非「换跑」，所以 profile 只清 `<excludedGroups combine.self="override"/>`，不加 groups（已实测这样单元 + 集成一起跑）。
3. **不要用 `*IT.java` 之外的命名约定**，也不要依赖 CLI 覆盖（`-DexcludedGroups=` 在本环境实测不可靠，`mvn test -Dgroups=integration` 也不生效）。名字里带 `IT` 的类靠第 1 条解决。

- [ ] **Step 1: 创建根 pom（纯聚合器）**

`pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>io.github.meteor</groupId>
    <artifactId>mp-schema-validate-build</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>pom</packaging>
    <name>mp-schema-validate-build</name>
    <description>聚合器：仅为在本仓库一次构建两个模块。子模块不继承本 pom。</description>

    <modules>
        <module>mp-schema-validate-starter</module>
        <module>mp-schema-validate-demo</module>
    </modules>
</project>
```

> 注意：本 pom **不设 `<parent>`，也不在 `<dependencyManagement>` 里集中管理版本**。版本各自写在子模块里 —— 代价是重复两个属性，换来的是子模块可以单独拷走。

- [ ] **Step 2: 创建 starter pom（可独立构建）**

`mp-schema-validate-starter/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!-- 刻意不声明 parent：本目录要能被复制到任意项目里直接构建 -->
    <groupId>io.github.meteor</groupId>
    <artifactId>mp-schema-validate-starter</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>jar</packaging>
    <name>mp-schema-validate-starter</name>
    <description>启动时校验 MyBatis-Plus 实体映射与数据库结构一致性</description>

    <properties>
        <java.version>17</java.version>
        <maven.compiler.release>${java.version}</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <spring-boot.version>3.5.7</spring-boot.version>
        <mybatis-plus.version>3.5.15</mybatis-plus.version>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-dependencies</artifactId>
                <version>${spring-boot.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <!-- 编译期需要 MP 的 TableInfo API；宿主应用必然自带 MP，故 optional -->
        <dependency>
            <groupId>com.baomidou</groupId>
            <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
            <version>${mybatis-plus.version}</version>
            <optional>true</optional>
        </dependency>

        <!-- 只要 spring-web 的 RestClient，不要整个 web starter；可选，缺失时预警降级 -->
        <dependency>
            <groupId>org.springframework</groupId>
            <artifactId>spring-web</artifactId>
            <optional>true</optional>
        </dependency>

        <!--
          RestClient 把 Map 序列化成 JSON 需要 Jackson。boot-starter-web 会自带，
          故声明为 optional：不向下传递，但让本模块编译与测试可得。
          宿主缺 Jackson 时预警会在 try/catch 中降级为 warn 日志，不影响启动。
        -->
        <dependency>
            <groupId>com.fasterxml.jackson.core</groupId>
            <artifactId>jackson-databind</artifactId>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-autoconfigure</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-configuration-processor</artifactId>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-jdbc</artifactId>
            <scope>test</scope>
        </dependency>
        <!-- MetadataSourceChainIT 需要真实可用的内存库来初始化 MyBatis-Plus -->
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <pluginManagement>
            <plugins>
                <!--
                  BOM 的 import scope 只带入 dependencyManagement，不带入 pluginManagement，
                  因此无 parent 时必须显式声明插件版本，否则 Maven 会用内置的老版本
                  （Maven 3.8.1 默认 compiler-plugin 3.1，不认识 maven.compiler.release，
                  报「不支持源选项 5」）。
                -->
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>3.14.1</version>
                    <configuration>
                        <release>${java.version}</release>
                        <parameters>true</parameters>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-surefire-plugin</artifactId>
                    <version>3.5.4</version>
                    <configuration>
                        <!--
                          默认 includes 是 *Test.java / *Tests.java / TestCase.java，
                          【不含】*IT.java。而本项目规范是「集成测试一律以 IT 结尾」
                          （SchemaValidateFailFastIT / MySqlSchemaReaderIT /
                          MetadataSourceChainIT），若不显式加上 *IT.java，
                          这些类根本不会被 Surefire 发现：mvn test -Pintegration 会
                          「BUILD SUCCESS + Tests run: 0」，让人误以为集成测试通过了。
                          已实测：不加这一条时 -Dtest=MySqlSchemaReaderIT 也报 Tests run: 0。
                        -->
                        <includes>
                            <include>**/*Test.java</include>
                            <include>**/*Tests.java</include>
                            <include>**/*IT.java</include>
                        </includes>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-jar-plugin</artifactId>
                    <version>3.4.2</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-resources-plugin</artifactId>
                    <version>3.3.1</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-install-plugin</artifactId>
                    <version>3.1.4</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-deploy-plugin</artifactId>
                    <version>3.1.4</version>
                </plugin>
                <!--
                  clean / failsafe 不在 package/install 生命周期里，但只要有人
                  跑 mvn clean 或直接调 failsafe，就会落到 Maven 内置的默认版本映射。
                  无 parent 时没人替我们管版本，故显式锁住。
                -->
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-clean-plugin</artifactId>
                    <version>3.4.1</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-failsafe-plugin</artifactId>
                    <version>3.5.4</version>
                </plugin>
            </plugins>
        </pluginManagement>
        <plugins>
            <!-- 集成测试默认跳过；mvn test -Pintegration 才跑 -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <configuration>
                    <excludedGroups>integration</excludedGroups>
                </configuration>
            </plugin>
        </plugins>
    </build>

    <profiles>
        <profile>
            <id>integration</id>
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                            <!--
                              只清掉 excludedGroups，【不加】<groups>integration</groups>。
                              实测：若加了 groups，-Pintegration 会变成「只跑 integration」，
                              普通单元测试被一并跳过。目标是「加跑集成测试」，
                              即单元 + 集成一起跑，故只清排除项。
                            -->
                            <excludedGroups combine.self="override"/>
                        </configuration>
                    </plugin>
                </plugins>
            </build>
        </profile>
    </profiles>
</project>
```

- [ ] **Step 3: 创建 demo pom（同样不声明 parent）**

`mp-schema-validate-demo/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!-- 刻意不声明 parent：与 starter 一样保持自包含 -->
    <groupId>io.github.meteor</groupId>
    <artifactId>mp-schema-validate-demo</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>jar</packaging>
    <name>mp-schema-validate-demo</name>

    <properties>
        <java.version>17</java.version>
        <maven.compiler.release>${java.version}</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <spring-boot.version>3.5.7</spring-boot.version>
        <mybatis-plus.version>3.5.15</mybatis-plus.version>
        <schema-validate.version>1.0.0-SNAPSHOT</schema-validate.version>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-dependencies</artifactId>
                <version>${spring-boot.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <dependency>
            <groupId>io.github.meteor</groupId>
            <artifactId>mp-schema-validate-starter</artifactId>
            <version>${schema-validate.version}</version>
        </dependency>
        <dependency>
            <groupId>com.baomidou</groupId>
            <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
            <version>${mybatis-plus.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>runtime</scope>
        </dependency>
    </dependencies>

    <build>
        <pluginManagement>
            <plugins>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>3.14.1</version>
                    <configuration>
                        <release>${java.version}</release>
                        <parameters>true</parameters>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-jar-plugin</artifactId>
                    <version>3.4.2</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-resources-plugin</artifactId>
                    <version>3.3.1</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-install-plugin</artifactId>
                    <version>3.1.4</version>
                </plugin>
                <!--
                  刻意【不】在此声明 spring-boot-maven-plugin。
                  repackage 需要 main class，而本任务（骨架）按约定不写任何 Java 类
                  （只有 package-info.java），实测会直接构建失败：
                    [ERROR] ...repackage (default) on project ...: Unable to find main class
                  Task 19 建立 DemoApplication 之后，再把该插件连同 repackage 执行加进来
                  （加进来之后 Task 19 Step 8 的 BOOT-INF 校验才有意义）。
                  这里刻意不用 <skip>true</skip> 占位 —— 那会留下「记得改回来」的隐性债。
                -->
            </plugins>
        </pluginManagement>
    </build>
</project>
```

- [ ] **Step 4: 建包目录占位，避免空模块构建失败**

创建 `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/package-info.java`：

```java
/** MyBatis-Plus 启动时 schema 校验 starter。 */
package io.github.meteor.mpschema;
```

创建 `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/package-info.java`：

```java
/** mp-schema-validate-starter 演示应用。 */
package io.github.meteor.mpschemademo;
```

- [ ] **Step 5: 更新 .gitignore**

在 `.gitignore` 末尾追加：

```
*.log
```

- [ ] **Step 6: 验证构建**

Run: `mvn -q -DskipTests install`
Expected: BUILD SUCCESS，两个模块都装进本地仓库

- [ ] **Step 7: 验证 starter 可独立构建（本任务的核心验收）**

把 starter 目录复制到一个**本仓库之外**的临时位置，不带根 pom，单独构建：

```bash
rm -rf /tmp/standalone-check
mkdir -p /tmp/standalone-check
cp -r mp-schema-validate-starter /tmp/standalone-check/
cd /tmp/standalone-check/mp-schema-validate-starter
mvn -q -DskipTests package
```

Expected: BUILD SUCCESS，产出 `target/mp-schema-validate-starter-1.0.0-SNAPSHOT.jar`。

若报「不支持源选项 5」→ `pluginManagement` 里 compiler-plugin 版本没生效。若报找不到 parent → 有 `<parent>` 残留。

- [ ] **Step 8: Commit**

```bash
git add pom.xml .gitignore mp-schema-validate-starter mp-schema-validate-demo
git commit -m "build: Maven 骨架，子模块不依赖本仓库 parent，可直接拷走构建"
```


---

## Task 1: 结果模型 —— IssueKind / SchemaIssue / SchemaValidateException

**Files:**
- Create: `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/issue/IssueKind.java`
- Create: `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/issue/SchemaIssue.java`
- Create: `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/issue/SchemaValidateException.java`
- Test: `mp-schema-validate-starter/src/test/java/io/github/meteor/mpschema/issue/SchemaIssueTest.java`

- [ ] **Step 1: 写失败的测试**

`SchemaIssueTest.java`：

```java
package io.github.meteor.mpschema.issue;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaIssueTest {

    @Test
    void tableMissingCarriesKindDatasourceAndTable() {
        SchemaIssue issue = SchemaIssue.tableMissing("default", "t_order_log");

        assertThat(issue.kind()).isEqualTo(IssueKind.TABLE_MISSING);
        assertThat(issue.datasource()).isEqualTo("default");
        assertThat(issue.table()).isEqualTo("t_order_log");
        assertThat(issue.column()).isNull();
    }

    @Test
    void typeMismatchRendersExpectedAndActualInDetail() {
        SchemaIssue issue = SchemaIssue.typeMismatch(
                "default", "t_order", "amount", "decimal", "BigDecimal", "varchar");

        assertThat(issue.kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
        assertThat(issue.column()).isEqualTo("amount");
        assertThat(issue.detail()).contains("decimal").contains("BigDecimal").contains("varchar");
    }

    @Test
    void validatorFailureKeepsValidatorTypeWhenNoTable() {
        SchemaIssue issue = SchemaIssue.validatorFailure("default", "column-type", "boom");

        assertThat(issue.kind()).isEqualTo(IssueKind.VALIDATOR_FAILURE);
        assertThat(issue.table()).isNull();
        assertThat(issue.detail()).contains("column-type").contains("boom");
    }

    @Test
    void exceptionMessageSummarisesFirstIssues() {
        SchemaValidateException ex = new SchemaValidateException(java.util.List.of(
                SchemaIssue.tableMissing("default", "t_a"),
                SchemaIssue.columnMissing("default", "t_b", "col")));

        assertThat(ex.getMessage()).contains("2").contains("t_a").contains("t_b");
        assertThat(ex.issues()).hasSize(2);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaIssueTest`
Expected: 编译失败，`cannot find symbol: class SchemaIssue`

- [ ] **Step 3: 写 IssueKind**

```java
package io.github.meteor.mpschema.issue;

/** 校验问题的种类。 */
public enum IssueKind {

    /** 实体映射的表在数据库中不存在。 */
    TABLE_MISSING("表不存在"),

    /** 实体映射的列在数据库表中不存在。 */
    COLUMN_MISSING("字段缺失"),

    /** 列存在但数据库类型与 Java 类型不兼容。 */
    TYPE_MISMATCH("类型不匹配"),

    /** 读取数据库结构失败（连接、权限、SQL 错误）。 */
    READ_FAILURE("读取失败"),

    /** 某个校验器自身抛异常。 */
    VALIDATOR_FAILURE("校验器异常");

    private final String label;

    IssueKind(String label) {
        this.label = label;
    }

    /** 用于预警消息的中文标签。 */
    public String label() {
        return label;
    }
}
```

- [ ] **Step 4: 写 SchemaIssue**

```java
package io.github.meteor.mpschema.issue;

/** 一条校验问题。不可变。 */
public record SchemaIssue(IssueKind kind,
                          String datasource,
                          String table,
                          String column,
                          String detail) {

    public static SchemaIssue tableMissing(String datasource, String table) {
        return new SchemaIssue(IssueKind.TABLE_MISSING, datasource, table, null,
                "表 `" + table + "` 不存在");
    }

    public static SchemaIssue columnMissing(String datasource, String table, String column) {
        return new SchemaIssue(IssueKind.COLUMN_MISSING, datasource, table, column,
                "字段 `" + column + "` 不存在");
    }

    public static SchemaIssue typeMismatch(String datasource, String table, String column,
                                           String expectedDataType, String javaType, String actualDataType) {
        return new SchemaIssue(IssueKind.TYPE_MISMATCH, datasource, table, column,
                "期望 `" + expectedDataType + "`（" + javaType + "），实际 `" + actualDataType + "`");
    }

    public static SchemaIssue readFailure(String datasource, String detail) {
        return new SchemaIssue(IssueKind.READ_FAILURE, datasource, null, null, detail);
    }

    public static SchemaIssue validatorFailure(String datasource, String validatorType, String detail) {
        return new SchemaIssue(IssueKind.VALIDATOR_FAILURE, datasource, null, null,
                "校验器 `" + validatorType + "` 执行失败：" + detail);
    }
}
```

- [ ] **Step 5: 写 SchemaValidateException**

```java
package io.github.meteor.mpschema.issue;

import java.util.List;

/**
 * schema 校验未通过且 fail-fast=true 时抛出。
 *
 * <p>该异常自 {@code SmartInitializingSingleton#afterSingletonsInstantiated()} 抛出后，
 * 会传出 {@code SpringApplication.run()}，使进程以非零状态退出。
 */
public class SchemaValidateException extends RuntimeException {

    private final transient List<SchemaIssue> issues;

    public SchemaValidateException(List<SchemaIssue> issues) {
        super(buildMessage(issues));
        this.issues = List.copyOf(issues);
    }

    public List<SchemaIssue> issues() {
        return issues;
    }

    private static String buildMessage(List<SchemaIssue> issues) {
        StringBuilder sb = new StringBuilder("Schema 校验未通过，共 ")
                .append(issues.size()).append(" 个问题：");
        int shown = Math.min(issues.size(), 10);
        for (int i = 0; i < shown; i++) {
            SchemaIssue issue = issues.get(i);
            sb.append("\n  - [").append(issue.kind().label()).append("] ");
            if (issue.table() != null) {
                sb.append(issue.table());
                if (issue.column() != null) {
                    sb.append('.').append(issue.column());
                }
                sb.append(' ');
            }
            sb.append(issue.detail());
        }
        if (issues.size() > shown) {
            sb.append("\n  ... 另有 ").append(issues.size() - shown).append(" 个问题");
        }
        return sb.toString();
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaIssueTest`
Expected: PASS，4 个测试全绿

- [ ] **Step 7: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 新增 SchemaIssue 结果模型与 SchemaValidateException"
```

---

## Task 2: 配置模型 —— TypeCheckMode / MpSchemaValidateProperties

**Files:**
- Create: `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/config/TypeCheckMode.java`
- Create: `mp-schema-validate-starter/src/main/java/io/github/meteor/mpschema/config/MpSchemaValidateProperties.java`
- Test: `mp-schema-validate-starter/src/test/java/io/github/meteor/mpschema/config/MpSchemaValidatePropertiesTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MpSchemaValidatePropertiesTest {

    @Test
    void checksDefaultsToEnabledWhenTypeAbsent() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();

        assertThat(props.isCheckEnabled("table-exists")).isTrue();
        assertThat(props.isCheckEnabled("any-custom-type")).isTrue();
    }

    @Test
    void explicitFalseDisablesOnlyThatType() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getChecks().put("column-type", false);

        assertThat(props.isCheckEnabled("column-type")).isFalse();
        assertThat(props.isCheckEnabled("table-exists")).isTrue();
    }

    @Test
    void safeDefaults() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.isFailFast()).isFalse();
        assertThat(props.getMode()).isEqualTo(TypeCheckMode.LOOSE);
        assertThat(props.getBasePackages()).isEmpty();
        assertThat(props.getExcludeTables()).isEmpty();
        assertThat(props.getAlert().isEnabled()).isFalse();
        assertThat(props.getAlert().getType()).isEqualTo("wecom");
        assertThat(props.getAlert().getWecom().getMaxBytesPerMessage()).isEqualTo(2048);
    }

    @Test
    void excludedTablesAreMatchedCaseInsensitively() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setExcludeTables(List.of("t_log"));

        assertThat(props.isTableExcluded("t_log")).isTrue();
        assertThat(props.isTableExcluded("T_LOG")).isTrue();
        assertThat(props.isTableExcluded("t_order")).isFalse();
    }

    @Test
    void nullExcludeTablesDoesNotExplode() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setExcludeTables(null);

        assertThat(props.isTableExcluded("t_order")).isFalse();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=MpSchemaValidatePropertiesTest`
Expected: 编译失败，`cannot find symbol: class MpSchemaValidateProperties`

- [ ] **Step 3: 写 TypeCheckMode**

```java
package io.github.meteor.mpschema.config;

/** Java 类型与 MySQL 类型的比对严格程度。 */
public enum TypeCheckMode {

    /**
     * 宽松：允许安全宽化（Java 侧能无歧义容纳数据库侧的值），
     * 例如 Java {@code Long} 对数据库 {@code int} 视为兼容。
     */
    LOOSE,

    /** 严格：数据库类型必须等于该 Java 类型的唯一规范类型。 */
    STRICT
}
```

- [ ] **Step 4: 写 MpSchemaValidateProperties**

```java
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
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=MpSchemaValidatePropertiesTest`
Expected: PASS，5 个测试全绿

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 新增配置模型与校验类型开关语义"
```

---

## Task 3: 期望侧数据模型 —— TableKey / ExpectedColumn / ExpectedTable / ExpectedSchema

**Files:**
- Create: `.../metadata/TableKey.java`
- Create: `.../metadata/ExpectedColumn.java`
- Create: `.../metadata/ExpectedTable.java`
- Create: `.../metadata/ExpectedSchema.java`
- Test: `.../test/.../metadata/TableKeyTest.java`

- [ ] **Step 1: 写失败的测试**

`TableKeyTest.java`：

```java
package io.github.meteor.mpschema.metadata;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TableKeyTest {

    @Test
    void plainTableNameHasNullSchema() {
        TableKey key = TableKey.parse("t_order");

        assertThat(key.schema()).isNull();
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void schemaPrefixIsSplitAtFirstDot() {
        TableKey key = TableKey.parse("other_db.t_order");

        assertThat(key.schema()).isEqualTo("other_db");
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void backtickQuotedSegmentsAreUnquoted() {
        TableKey key = TableKey.parse("`other_db`.`t_order`");

        assertThat(key.schema()).isEqualTo("other_db");
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void blankSchemaPrefixTreatedAsAbsent() {
        TableKey key = TableKey.parse(".t_order");

        assertThat(key.schema()).isNull();
        assertThat(key.table()).isEqualTo("t_order");
    }

    @Test
    void nullAndBlankInputsAreTolerated() {
        assertThat(TableKey.parse(null).table()).isNull();
        assertThat(TableKey.parse("  ").table()).isEmpty();
    }

    @Test
    void equalityIsBySchemaAndTable() {
        assertThat(TableKey.parse("a.t")).isEqualTo(TableKey.parse("a.t"));
        assertThat(TableKey.parse("a.t")).isNotEqualTo(TableKey.parse("b.t"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=TableKeyTest`
Expected: 编译失败，`cannot find symbol: class TableKey`

- [ ] **Step 3: 写 TableKey**

```java
package io.github.meteor.mpschema.metadata;

/**
 * 一张表的定位：可选的 schema + 表名。
 *
 * <p>MyBatis-Plus 的 {@code TableInfo#getTableName()} 在实体标注了
 * {@code @TableName(schema = "x")} 时返回 {@code "x.表名"}，故此处的 parse
 * 负责按第一个 {@code .} 拆分，并去除反引号。
 */
public record TableKey(String schema, String table) {

    /** 从 MyBatis-Plus 的表名字符串解析。容忍 null / 空白 / 反引号。 */
    public static TableKey parse(String rawTableName) {
        if (rawTableName == null) {
            return new TableKey(null, null);
        }
        String cleaned = rawTableName.trim();
        int dot = cleaned.indexOf('.');
        if (dot < 0) {
            return new TableKey(null, cleaned);
        }
        String schema = unquote(cleaned.substring(0, dot).trim());
        String table = unquote(cleaned.substring(dot + 1).trim());
        return new TableKey(schema.isEmpty() ? null : schema, table);
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("`") && s.endsWith("`")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    /** 用于日志与预警消息的展示名。 */
    public String display() {
        return schema == null ? table : schema + "." + table;
    }
}
```

- [ ] **Step 4: 写 ExpectedColumn / ExpectedTable / ExpectedSchema**

`ExpectedColumn.java`：

```java
package io.github.meteor.mpschema.metadata;

/**
 * 期望存在的一个列。
 *
 * @param name          列名
 * @param javaType      实体属性的 Java 类型（原始类型已归一化为包装类）
 * @param typeCheckable 是否参与类型比对；实体声明了自定义 typeHandler 时为 false
 *                      （该类列通常是 JSON，无法从 Java 类型可靠反推 MySQL 类型）
 */
public record ExpectedColumn(String name, Class<?> javaType, boolean typeCheckable) {
}
```

`ExpectedTable.java`：

```java
package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 一个实体推导出的期望表结构。
 *
 * @param key          表定位
 * @param entityClass  实体类全名，仅用于日志
 * @param columns      期望列；<b>已包含主键列</b>（TableInfo#getFieldList() 不含主键）
 */
public record ExpectedTable(TableKey key, String entityClass, List<ExpectedColumn> columns) {
}
```

`ExpectedSchema.java`：

```java
package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 一个数据源的期望结构。
 *
 * @param datasource     数据源名，用于日志与预警消息
 * @param tables         期望的表
 * @param skippedEntities mapper-less 实体（有 @TableName 但无 Mapper 引用），仅记录不校验
 */
public record ExpectedSchema(String datasource, List<ExpectedTable> tables, List<String> skippedEntities) {

    public List<TableKey> tableKeys() {
        return tables.stream().map(ExpectedTable::key).toList();
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=TableKeyTest`
Expected: PASS，6 个测试全绿

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 新增期望侧数据模型与表名解析"
```

---

## Task 4: ExpectedSchemaBuilder —— 从 TableInfo 推导期望结构

**Files:**
- Create: `.../metadata/ExpectedSchemaBuilder.java`
- Test: `.../test/.../metadata/ExpectedSchemaBuilderTest.java`
- Test fixture: `.../test/.../metadata/TableInfoFixtures.java`

**关键：** 测试夹具用真实 `TableInfo`，不用 mock。已实测 `TableInfoHelper.initTableInfo(assistant, clazz)` 可脱离数据库工作。

- [ ] **Step 1: 写测试夹具**

`TableInfoFixtures.java`：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** 用内存 Configuration + 代理 DataSource 构造真实 TableInfo，无需数据库。 */
public final class TableInfoFixtures {

    /**
     * 全类共用一个 Configuration 与一个代理 DataSource。
     *
     * <p>实测依据：{@code initTableInfo} 在**同一** Configuration 下对同一实体重复调用
     * 返回同一个实例，且 DataSource 相同；换 Configuration 会重新初始化并**替换**
     * MP 全局缓存里的条目（连带换掉 DataSource）。而
     * {@code SingleDataSourceMetadataSource} 是按 DataSource 身份分组的 ——
     * 若每个夹具调用都新建 Configuration，多个实体会被拆成多个 SchemaUnit，
     * 与生产环境（一个 SqlSessionFactory 一个 DataSource）不符。
     */
    private static final MapperBuilderAssistant SHARED_ASSISTANT = assistant();

    private TableInfoFixtures() {
    }

    /** 为实体类构造（并注册进 MP 全局缓存）真实的 TableInfo。 */
    public static TableInfo tableInfo(Class<?> entityClass) {
        return TableInfoHelper.initTableInfo(SHARED_ASSISTANT, entityClass);
    }

    /** 批量构造，同属一个 SchemaUnit。 */
    public static List<TableInfo> tableInfos(Class<?>... entityClasses) {
        List<TableInfo> result = new ArrayList<>(entityClasses.length);
        for (Class<?> entityClass : entityClasses) {
            result.add(tableInfo(entityClass));
        }
        return List.copyOf(result);
    }

    /** 本夹具使用的代理 DataSource，供断言归属用。 */
    public static DataSource sharedDataSource() {
        return SHARED_ASSISTANT.getConfiguration().getEnvironment().getDataSource();
    }

    public static MapperBuilderAssistant assistant() {
        DataSource proxy = stubDataSource();
        Configuration configuration = new Configuration(
                new Environment("fixture", new JdbcTransactionFactory(), proxy));
        return new MapperBuilderAssistant(configuration, "fixture");
    }

    /**
     * 一个可安全用作 Map key 的 DataSource 桩。
     *
     * <p>不能简单写 {@code (p, m, a) -> null}：JDK 代理会把 null 原样返回，
     * 而 {@code hashCode()} 与 {@code equals()} 返回原始类型 int / boolean，
     * 拆箱时立刻 NPE。而 {@code SingleDataSourceMetadataSource} 正是按
     * DataSource 身份分组的（用它做 HashMap 的 key），所以必须让这两个方法
     * 返回可用值，其余返回原始类型的方法返回默认值。
     */
    public static DataSource stubDataSource() {
        Object[] self = new Object[1];
        DataSource proxy = (DataSource) Proxy.newProxyInstance(
                TableInfoFixtures.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (p, method, args) -> {
                    String name = method.getName();
                    switch (name) {
                        case "hashCode":
                            return System.identityHashCode(self[0]);
                        case "equals":
                            return self[0] == args[0];
                        case "toString":
                            return "TableInfoFixtures-stub-datasource";
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
        self[0] = proxy;
        return proxy;
    }

    /** 原始类型返回默认值，其余返回 null。 */
    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == void.class) {
            return null;
        }
        if (type == char.class) {
            return (char) 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        return 0;
    }

    /** 取一个可用的 MyBatis Configuration（含代理 DataSource）。 */
    public static Configuration configuration() {
        return assistant().getConfiguration();
    }

    // ---- 供各测试内部类使用的探针实体 ----

    /** 普通实体：主键 + 若干列 + exist=false 列。 */
    public static class Normal {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField("user_name")
        private String userName;
        @com.baomidou.mybatisplus.annotation.TableField("amount")
        private java.math.BigDecimal amount;
        @com.baomidou.mybatisplus.annotation.TableField(exist = false)
        private String notAColumn;
    }

    /** 无 @TableId。 */
    public static class NoId {
        @com.baomidou.mybatisplus.annotation.TableField("code")
        private String code;
    }

    /** 原始类型主键与属性。 */
    public static class Primitives {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private long id;
        @com.baomidou.mybatisplus.annotation.TableField("flag")
        private boolean flag;
    }

    /** 带自定义 typeHandler 的列。 */
    public static class WithTypeHandler {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField(
                value = "payload",
                typeHandler = org.apache.ibatis.type.StringTypeHandler.class)
        private String payload;
    }

    /** 显式指定 schema。 */
    @com.baomidou.mybatisplus.annotation.TableName(value = "t_schema", schema = "other_db")
    public static class WithSchema {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
    }

    /** @TableField(select = false)：列仍应参与校验。 */
    public static class SelectFalse {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
        @com.baomidou.mybatisplus.annotation.TableField(value = "hidden", select = false)
        private String hidden;
    }
}
```

- [ ] **Step 2: 写失败的测试**

`ExpectedSchemaBuilderTest.java`：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExpectedSchemaBuilderTest {

    private ExpectedSchemaBuilder builder;

    @BeforeEach
    void setUp() {
        builder = new ExpectedSchemaBuilder();
    }

    private ExpectedTable buildOne(Class<?> entityClass) {
        TableInfo info = TableInfoFixtures.tableInfo(entityClass);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of());
        assertThat(schema.tables()).hasSize(1);
        return schema.tables().get(0);
    }

    private ExpectedColumn column(ExpectedTable table, String name) {
        return table.columns().stream()
                .filter(c -> name.equals(c.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("列未找到: " + name + "，实际=" + table.columns()));
    }

    @Test
    void keyColumnIsIncludedEvenThoughNotInFieldList() {
        // 实测事实：TableInfo#getFieldList() 不含主键字段
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        assertThat(info.getFieldList())
                .extracting(com.baomidou.mybatisplus.core.metadata.TableFieldInfo::getColumn)
                .doesNotContain("id");

        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name)
                .contains("id", "user_name", "amount");
    }

    @Test
    void idColumnUsesKeyType() {
        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(column(table, "id").javaType()).isEqualTo(Long.class);
    }

    @Test
    void existFalseFieldIsAbsent() {
        ExpectedTable table = buildOne(TableInfoFixtures.Normal.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).doesNotContain("notAColumn");
    }

    @Test
    void selectFalseFieldIsStillValidated() {
        ExpectedTable table = buildOne(TableInfoFixtures.SelectFalse.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).contains("hidden");
        assertThat(column(table, "hidden").typeCheckable()).isTrue();
    }

    @Test
    void entityWithoutTableIdProducesNoIdColumn() {
        ExpectedTable table = buildOne(TableInfoFixtures.NoId.class);

        assertThat(table.columns()).extracting(ExpectedColumn::name).containsExactly("code");
    }

    @Test
    void primitiveTypesAreBoxed() {
        ExpectedTable table = buildOne(TableInfoFixtures.Primitives.class);

        assertThat(column(table, "id").javaType()).isEqualTo(Long.class);
        assertThat(column(table, "flag").javaType()).isEqualTo(Boolean.class);
    }

    @Test
    void customTypeHandlerMakesColumnNotTypeCheckable() {
        ExpectedTable table = buildOne(TableInfoFixtures.WithTypeHandler.class);

        assertThat(column(table, "payload").typeCheckable()).isFalse();
        assertThat(column(table, "id").typeCheckable()).isTrue();
    }

    @Test
    void schemaFromTableNameIsParsedIntoKey() {
        ExpectedTable table = buildOne(TableInfoFixtures.WithSchema.class);

        assertThat(table.key().schema()).isEqualTo("other_db");
        assertThat(table.key().table()).isEqualTo("t_schema");
    }

    @Test
    void skippedEntitiesAreCarriedThrough() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of("com.x.Ghost"));

        assertThat(schema.datasource()).isEqualTo("default");
        assertThat(schema.skippedEntities()).containsExactly("com.x.Ghost");
    }

    @Test
    void tableKeysAreExposedForReading() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        ExpectedSchema schema = builder.build("default", List.of(info), List.of());

        assertThat(schema.tableKeys()).hasSize(1);
        // Normal 未标 @TableName，MP 按下划线策略推导为 "normal"（已实测）
        assertThat(schema.tableKeys().get(0).table()).isEqualTo("normal");
    }
}
```

> 若 `tableKeysAreExposedForReading` 的断言与实测不符，以**实际打印出的表名为准**修正 —— 该测试固化的是「表名来自 MP 而非自己推导」，不是某个具体命名策略。

- [ ] **Step 3: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ExpectedSchemaBuilderTest`
Expected: 编译失败，`cannot find symbol: class ExpectedSchemaBuilder`

- [ ] **Step 4: 写 ExpectedSchemaBuilder**

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 MyBatis-Plus 的 {@link TableInfo} 翻译成本项目的期望结构。
 *
 * <p>纯函数，不访问数据库、不写 MyBatis-Plus 的全局缓存。
 */
public class ExpectedSchemaBuilder {

    /** 原始类型 → 包装类型。MyBatis-Plus 对原始类型属性会保留原始 Class。 */
    private static final Map<Class<?>, Class<?>> BOXED = Map.of(
            long.class, Long.class,
            int.class, Integer.class,
            short.class, Short.class,
            byte.class, Byte.class,
            boolean.class, Boolean.class,
            double.class, Double.class,
            float.class, Float.class,
            char.class, Character.class);

    public ExpectedSchema build(String datasource, List<TableInfo> tableInfos, List<String> skippedEntities) {
        List<ExpectedTable> tables = new ArrayList<>(tableInfos.size());
        for (TableInfo info : tableInfos) {
            tables.add(toExpectedTable(info));
        }
        return new ExpectedSchema(datasource, List.copyOf(tables), List.copyOf(skippedEntities));
    }

    private ExpectedTable toExpectedTable(TableInfo info) {
        Map<String, ExpectedColumn> columns = new LinkedHashMap<>();

        // 主键单独取：TableInfo#getFieldList() 不含主键字段
        String keyColumn = info.getKeyColumn();
        if (keyColumn != null && !keyColumn.isBlank()) {
            columns.put(keyColumn, new ExpectedColumn(keyColumn, box(info.getKeyType()), true));
        }

        for (TableFieldInfo fieldInfo : info.getFieldList()) {
            String column = fieldInfo.getColumn();
            if (column == null || column.isBlank()) {
                continue;
            }
            // 自定义 typeHandler（如 JacksonTypeHandler）的列通常是 JSON，
            // 无法从 Java 类型可靠反推 MySQL 类型，故只校验存在性
            boolean typeCheckable = fieldInfo.getTypeHandler() == null;
            columns.putIfAbsent(column, new ExpectedColumn(column, box(fieldInfo.getPropertyType()), typeCheckable));
        }

        TableKey key = TableKey.parse(info.getTableName());
        String entityClass = info.getEntityType() == null ? null : info.getEntityType().getName();
        return new ExpectedTable(key, entityClass, List.copyOf(columns.values()));
    }

    private static Class<?> box(Class<?> type) {
        if (type == null) {
            return null;
        }
        return BOXED.getOrDefault(type, type);
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ExpectedSchemaBuilderTest`
Expected: PASS，10 个测试全绿

> 若 `tableKeysAreExposedForReading` 因 MP 默认表名策略（下划线转驼峰）与预期不符而失败，以**实际打印出的表名为准**修正断言 —— 该测试的目的是固化「表名来自 MP 而非自己推导」，不是固化某个具体命名策略。

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 从 TableInfo 推导期望结构，主键列单独提取"
```

---

## Task 5: 数据源单元抽象与单数据源实现

**Files:**
- Create: `.../metadata/SchemaUnit.java`
- Create: `.../metadata/SchemaMetadataSource.java`
- Create: `.../metadata/SingleDataSourceMetadataSource.java`
- Test: `.../test/.../metadata/SingleDataSourceMetadataSourceTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SingleDataSourceMetadataSourceTest {

    private final EntityScanner noOpScanner = new EntityScanner(List.of(), List.of()) {
        @Override
        public List<String> findMapperLessEntities(List<TableInfo> registered) {
            return List.of("com.x.Ghost");
        }
    };

    @Test
    void groupsRegisteredTableInfosIntoOneUnitForSingleDataSource() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of(), "default");

        List<SchemaUnit> units = source.load();

        assertThat(units).hasSize(1);
        assertThat(units.get(0).name()).isEqualTo("default");
        assertThat(units.get(0).tables()).containsExactly(a);
        assertThat(units.get(0).skippedEntities()).containsExactly("com.x.Ghost");
    }

    @Test
    void dataSourceIsTakenFromTableInfoConfigurationChain() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of(), "default");

        DataSource expected = a.getConfiguration().getEnvironment().getDataSource();

        assertThat(source.load().get(0).dataSource()).isSameAs(expected);
    }

    @Test
    void noRegisteredEntitiesYieldsNoUnits() {
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(List::of, noOpScanner, List.of(), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void excludedTablesAreRemovedFromValidation() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        // Normal 未标 @TableName，MP 推出的表名是 "normal"（已实测）
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of("normal"), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void exclusionIsCaseInsensitive() {
        TableInfo a = TableInfoFixtures.tableInfo(TableInfoFixtures.Normal.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(a), noOpScanner, List.of("NORMAL"), "default");

        assertThat(source.load()).isEmpty();
    }

    @Test
    void schemaQualifiedTableIsExcludedByBareTableName() {
        TableInfo info = TableInfoFixtures.tableInfo(TableInfoFixtures.WithSchema.class);
        SingleDataSourceMetadataSource source =
                new SingleDataSourceMetadataSource(() -> List.of(info), noOpScanner, List.of("t_schema"), "default");

        assertThat(source.load()).isEmpty();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SingleDataSourceMetadataSourceTest`
Expected: 编译失败，`cannot find symbol: class SingleDataSourceMetadataSource`

- [ ] **Step 3: 写 SchemaUnit / SchemaMetadataSource**

`SchemaUnit.java`：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import javax.sql.DataSource;
import java.util.List;

/**
 * 一个数据源的校验单元：数据源本身，加上它承载的实体元数据。
 *
 * @param name            数据源名，用于日志与预警消息
 * @param dataSource      用于读取实际表结构
 * @param tables          归属该数据源的实体元数据
 * @param skippedEntities mapper-less 实体全名，仅记录
 */
public record SchemaUnit(String name,
                         DataSource dataSource,
                         List<TableInfo> tables,
                         List<String> skippedEntities) {
}
```

`SchemaMetadataSource.java`：

```java
package io.github.meteor.mpschema.metadata;

import java.util.List;

/**
 * 产出「数据源 + 其承载实体」列表。
 *
 * <p>一期只有单数据源实现。二期接入多数据源（MP 多 SqlSessionFactory 或
 * dynamic-datasource）时新增实现类即可，无需改动本接口或下游组件。
 */
@FunctionalInterface
public interface SchemaMetadataSource {

    List<SchemaUnit> load();
}
```

- [ ] **Step 4: 写 SingleDataSourceMetadataSource**

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 单数据源实现：取 MyBatis-Plus 已注册的全部 {@link TableInfo}，按
 * {@code TableInfo → Configuration → Environment → DataSource} 归属链路
 * 分组为一个 {@link SchemaUnit}。
 *
 * <p>纯读：不调用 {@code TableInfoHelper.initTableInfo}，不写 MP 的进程级全局缓存。
 */
public class SingleDataSourceMetadataSource implements SchemaMetadataSource {

    private final Supplier<List<TableInfo>> tableInfoSupplier;
    private final EntityScanner entityScanner;
    private final List<String> excludeTables;
    private final String datasourceName;

    public SingleDataSourceMetadataSource(Supplier<List<TableInfo>> tableInfoSupplier,
                                          EntityScanner entityScanner,
                                          List<String> excludeTables,
                                          String datasourceName) {
        this.tableInfoSupplier = tableInfoSupplier;
        this.entityScanner = entityScanner;
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
        this.datasourceName = datasourceName;
    }

    @Override
    public List<SchemaUnit> load() {
        List<TableInfo> all = tableInfoSupplier.get();
        if (all == null || all.isEmpty()) {
            return List.of();
        }

        // 按 DataSource 身份分组。单数据源下通常只有一个 key；
        // MP 存在多个 SqlSessionFactory 时，同一 Configuration 复用同一 DataSource。
        Map<DataSource, List<TableInfo>> byDataSource = new LinkedHashMap<>();
        for (TableInfo info : all) {
            if (isExcluded(info)) {
                continue;
            }
            DataSource ds = resolveDataSource(info);
            if (ds == null) {
                continue;
            }
            byDataSource.computeIfAbsent(ds, k -> new java.util.ArrayList<>()).add(info);
        }

        List<String> skipped = entityScanner.findMapperLessEntities(all);

        return byDataSource.entrySet().stream()
                .map(e -> new SchemaUnit(datasourceName, e.getKey(), List.copyOf(e.getValue()), skipped))
                .toList();
    }

    /** 表名黑名单比对；比对用不含 schema 前缀的表名，大小写不敏感。 */
    private boolean isExcluded(TableInfo info) {
        if (excludeTables.isEmpty()) {
            return false;
        }
        TableKey key = TableKey.parse(info.getTableName());
        String table = key.table();
        if (table == null) {
            return false;
        }
        for (String excluded : excludeTables) {
            if (table.equalsIgnoreCase(excluded)) {
                return true;
            }
        }
        return false;
    }

    /** 从 TableInfo 的 Configuration 链路取数据源归属。 */
    private static DataSource resolveDataSource(TableInfo info) {
        if (info.getConfiguration() == null || info.getConfiguration().getEnvironment() == null) {
            return null;
        }
        return info.getConfiguration().getEnvironment().getDataSource();
    }
}
```

- [ ] **Step 5: 写 EntityScanner（本任务先给最小可用实现，Task 6 补扫描逻辑）**

`EntityScanner.java`：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.core.metadata.TableInfo;

import java.util.List;

/**
 * 识别「有 {@code @TableName} 但没有 Mapper 引用」的实体。
 *
 * <p>这些实体不会出现在 {@code TableInfoHelper} 的注册表中，因而不参与校验，
 * 只记录以便使用者排查。刻意不调用 {@code TableInfoHelper.initTableInfo} 去补齐 ——
 * 那会写入 MP 的进程级全局缓存，在多数据源下污染其他数据源的视图。
 */
public class EntityScanner {

    private final List<String> basePackages;
    private final List<String> excludeTables;

    public EntityScanner(List<String> basePackages, List<String> excludeTables) {
        this.basePackages = basePackages == null ? List.of() : List.copyOf(basePackages);
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
    }

    /** 返回未注册的实体类全名。 */
    public List<String> findMapperLessEntities(List<TableInfo> registered) {
        return List.of();
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SingleDataSourceMetadataSourceTest`
Expected: PASS，6 个测试全绿

- [ ] **Step 7: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 数据源单元抽象与单数据源元数据来源"
```

---

## Task 6: EntityScanner 包扫描与 base-packages 回退

**Files:**
- Modify: `.../metadata/EntityScanner.java`
- Create: `.../metadata/BasePackageResolver.java`
- Test: `.../test/.../metadata/EntityScannerTest.java`
- Test: `.../test/.../metadata/BasePackageResolverTest.java`

- [ ] **Step 1: 写失败的测试**

`EntityScannerTest.java`：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EntityScannerTest {

    @TableName("t_registered")
    static class Registered {
    }

    @TableName("t_ghost")
    static class Ghost {
    }

    @TableName("t_excluded")
    static class Excluded {
    }

    @TableName("t_excluded")
    static class ExcludedToo {
    }

    private static final String PKG = EntityScannerTest.class.getPackageName();

    @Test
    void findsTableNameAnnotatedClassesNotInRegistry() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess)
                .contains(Ghost.class.getName(), Excluded.class.getName(), ExcludedToo.class.getName())
                .doesNotContain(Registered.class.getName());
    }

    @Test
    void excludedTablesAreNotReported() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("t_excluded"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess)
                .contains(Ghost.class.getName())
                .doesNotContain(Excluded.class.getName(), ExcludedToo.class.getName());
    }

    @Test
    void emptyBasePackagesYieldsNothing() {
        EntityScanner scanner = new EntityScanner(List.of(), List.of());

        assertThat(scanner.findMapperLessEntities(List.of())).isEmpty();
    }

    @Test
    void scannedResultIsSortedForDeterministicLogs() {
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of());

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).isSorted();
    }

    @Test
    void registeredTableNameIsMatchedCaseInsensitively() {
        // 注册表里的表名可能带 schema 前缀；比对时去除
        TableInfo registered = TableInfoFixtures.tableInfo(Registered.class);
        EntityScanner scanner = new EntityScanner(List.of(PKG), List.of("T_EXCLUDED"));

        List<String> mapperLess = scanner.findMapperLessEntities(List.of(registered));

        assertThat(mapperLess).doesNotContain(Excluded.class.getName());
    }
}
```

`BasePackageResolverTest.java`：

```java
package io.github.meteor.mpschema.metadata;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BasePackageResolverTest {

    @Test
    void configuredPackagesWinOverAutoConfigurationPackages() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        AutoConfigurationPackages.register(beanFactory, "com.from.app");

        List<String> resolved = BasePackageResolver.resolve(List.of("com.configured"), beanFactory);

        assertThat(resolved).containsExactly("com.configured");
    }

    @Test
    void fallsBackToAutoConfigurationPackagesWhenUnset() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        AutoConfigurationPackages.register(beanFactory, "com.from.app");

        List<String> resolved = BasePackageResolver.resolve(List.of(), beanFactory);

        assertThat(resolved).containsExactly("com.from.app");
    }

    @Test
    void returnsEmptyWhenNeitherPresent() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();

        assertThat(BasePackageResolver.resolve(List.of(), beanFactory)).isEmpty();
        assertThat(BasePackageResolver.resolve(null, beanFactory)).isEmpty();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest='EntityScannerTest,BasePackageResolverTest'`
Expected: 编译失败，`cannot find symbol: class BasePackageResolver`；且 `findsTableNameAnnotatedClassesNotInRegistry` 会因扫描未实现而失败

- [ ] **Step 3: 写 BasePackageResolver**

```java
package io.github.meteor.mpschema.metadata;

import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;

import java.util.List;

/** 决定用于扫描 mapper-less 实体的包路径。 */
public final class BasePackageResolver {

    private BasePackageResolver() {
    }

    /**
     * 优先用显式配置的包；为空时回退到 {@code @SpringBootApplication} 所在包
     * （Spring Boot 把它注册进 {@code AutoConfigurationPackages}）。
     */
    public static List<String> resolve(List<String> configured, ListableBeanFactory beanFactory) {
        if (configured != null && !configured.isEmpty()) {
            return List.copyOf(configured);
        }
        if (beanFactory == null || !AutoConfigurationPackages.has(beanFactory)) {
            return List.of();
        }
        return List.copyOf(AutoConfigurationPackages.get(beanFactory));
    }
}
```

- [ ] **Step 4: 实现 EntityScanner 扫描**

替换 `EntityScanner.java` 的方法体：

```java
package io.github.meteor.mpschema.metadata;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 识别「有 {@code @TableName} 但没有 Mapper 引用」的实体。
 *
 * <p>这些实体不会出现在 {@code TableInfoHelper} 的注册表中，因而不参与校验，
 * 只记录以便使用者排查。刻意不调用 {@code TableInfoHelper.initTableInfo} 去补齐 ——
 * 那会写入 MP 的进程级全局缓存，在多数据源下污染其他数据源的视图。
 */
public class EntityScanner {

    private final List<String> basePackages;
    private final List<String> excludeTables;

    public EntityScanner(List<String> basePackages, List<String> excludeTables) {
        this.basePackages = basePackages == null ? List.of() : List.copyOf(basePackages);
        this.excludeTables = excludeTables == null ? List.of() : List.copyOf(excludeTables);
    }

    /** 返回未注册的实体类全名，已排序以保证日志确定性。 */
    public List<String> findMapperLessEntities(List<TableInfo> registered) {
        if (basePackages.isEmpty()) {
            return List.of();
        }

        Set<String> registeredTables = registered.stream()
                .map(TableInfo::getTableName)
                .filter(java.util.Objects::nonNull)
                .map(TableKey::parse)
                .map(TableKey::table)
                .filter(java.util.Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        Set<String> excluded = excludeTables.stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        Set<String> result = new TreeSet<>();
        var provider = new ClassPathScanningCandidateComponentProvider(false);
        provider.addIncludeFilter((metadataReader, factory) ->
                metadataReader.getAnnotationMetadata().hasAnnotation(TableName.class.getName()));

        for (String basePackage : basePackages) {
            for (BeanDefinition definition : provider.findCandidateComponents(basePackage)) {
                String className = definition.getBeanClassName();
                if (className == null) {
                    continue;
                }
                TableName annotation = readTableName(className);
                if (annotation == null) {
                    continue;
                }
                TableKey key = TableKey.parse(annotation.value());
                String table = key.table() == null ? null : key.table().toLowerCase();
                if (table == null || registeredTables.contains(table) || excluded.contains(table)) {
                    continue;
                }
                result.add(className);
            }
        }
        return List.copyOf(result);
    }

    /** 反射读取 @TableName；读不到时返回 null（类可能因缺少依赖无法加载）。 */
    private static TableName readTableName(String className) {
        try {
            Class<?> type = Class.forName(className, false, EntityScanner.class.getClassLoader());
            return type.getAnnotation(TableName.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
```

`EntityScannerTest.ExcludedToo` 与 `Excluded` 共用 `t_excluded`，两者都未注册且都不在排除名单时都应出现 —— 上面的实现按类名收集，符合断言。

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest='EntityScannerTest,BasePackageResolverTest'`
Expected: PASS，8 个测试全绿

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 扫描 mapper-less 实体并解析 base-packages 回退"
```

---

## Task 7: 实际侧数据模型与 DatabaseSchemaReader

**Files:**
- Create: `.../db/ActualColumn.java`
- Create: `.../db/ActualTable.java`
- Create: `.../db/ActualSchema.java`
- Create: `.../db/DatabaseSchemaReader.java`
- Test: `.../test/.../db/DatabaseSchemaReaderTest.java`

**偏离 spec 说明：** spec §6.4 提到 select `COLUMN_TYPE`。由于本设计只比对 `DATA_TYPE`（长度不校验，见 spec §6.3 已知限制），`COLUMN_TYPE` 属无用数据，**不查**。这是有意收窄。

- [ ] **Step 1: 写失败的测试**

`DatabaseSchemaReaderTest.java`：

```java
package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseSchemaReaderTest {

    private static Map<String, Object> row(String schema, String table, String column, String dataType) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("TABLE_SCHEMA", schema);
        row.put("TABLE_NAME", table);
        row.put("COLUMN_NAME", column);
        row.put("DATA_TYPE", dataType);
        return row;
    }

    @Test
    void groupsRowsByTable() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", "t_order", "id", "bigint"),
                row("app", "t_order", "user_name", "varchar"),
                row("app", "t_user", "id", "bigint")));

        assertThat(tables).hasSize(2);
        assertThat(tables.get(new TableKey("app", "t_order")).columns())
                .extracting(ActualColumn::name).containsExactly("id", "user_name");
        assertThat(tables.get(new TableKey("app", "t_user")).columns()).hasSize(1);
    }

    @Test
    void dataTypeIsLowerCased() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", "t_order", "id", "BIGINT")));

        assertThat(tables.get(new TableKey("app", "t_order")).columns().get(0).dataType())
                .isEqualTo("bigint");
    }

    @Test
    void nullSchemaBecomesNullKeyComponent() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row(null, "t_order", "id", "bigint")));

        assertThat(tables).containsKey(new TableKey(null, "t_order"));
    }

    @Test
    void emptyRowsYieldEmptyMap() {
        assertThat(DatabaseSchemaReader.mapRows(List.of())).isEmpty();
        assertThat(DatabaseSchemaReader.mapRows(null)).isEmpty();
    }

    @Test
    void rowsWithMissingNamesAreSkipped() {
        Map<TableKey, ActualTable> tables = DatabaseSchemaReader.mapRows(List.of(
                row("app", null, "id", "bigint"),
                row("app", "t_order", null, "bigint"),
                row("app", "t_order", "id", "bigint")));

        assertThat(tables).hasSize(1);
        assertThat(tables.get(new TableKey("app", "t_order")).columns()).hasSize(1);
    }

    @Test
    void batchesSplitAtThreshold() {
        List<List<String>> batches = DatabaseSchemaReader.batch(java.util.stream.IntStream.range(0, 1200)
                .mapToObj(i -> "t" + i).toList(), 500);

        assertThat(batches).hasSize(3);
        assertThat(batches.get(0)).hasSize(500);
        assertThat(batches.get(1)).hasSize(500);
        assertThat(batches.get(2)).hasSize(200);
    }

    @Test
    void batchOfEmptyInputIsEmpty() {
        assertThat(DatabaseSchemaReader.batch(List.of(), 500)).isEmpty();
        assertThat(DatabaseSchemaReader.batch(null, 500)).isEmpty();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=DatabaseSchemaReaderTest`
Expected: 编译失败，`cannot find symbol: class DatabaseSchemaReader`

- [ ] **Step 3: 写 ActualColumn / ActualTable / ActualSchema**

`ActualColumn.java`：

```java
package io.github.meteor.mpschema.db;

/**
 * 数据库中实际存在的一个列。
 *
 * @param name     列名
 * @param dataType {@code information_schema.COLUMNS.DATA_TYPE}，已转小写
 *                 （如 {@code bigint} / {@code varchar} / {@code decimal}）
 */
public record ActualColumn(String name, String dataType) {
}
```

`ActualTable.java`：

```java
package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import java.util.List;

/**
 * 数据库中实际存在的一张表。
 *
 * <p>MySQL 的表至少有一列，因此「表出现在本结构中」等价于「表存在」，
 * 无需额外查询 {@code information_schema.TABLES}。
 */
public record ActualTable(TableKey key, List<ActualColumn> columns) {

    public boolean hasColumn(String columnName) {
        return columns.stream().anyMatch(c -> c.name().equals(columnName));
    }

    public ActualColumn column(String columnName) {
        return columns.stream()
                .filter(c -> c.name().equals(columnName))
                .findFirst()
                .orElse(null);
    }
}
```

`ActualSchema.java`：

```java
package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import java.util.Map;

/** 一个数据源实际读到的结构。 */
public record ActualSchema(String datasource, Map<TableKey, ActualTable> tables) {

    public ActualTable table(TableKey key) {
        return tables.get(key);
    }

    public boolean hasTable(TableKey key) {
        return tables.containsKey(key);
    }
}
```

- [ ] **Step 4: 写 DatabaseSchemaReader**

```java
package io.github.meteor.mpschema.db;

import io.github.meteor.mpschema.metadata.TableKey;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 用 JDBC 直读 {@code information_schema.COLUMNS} 获取实际表结构。
 *
 * <p>只读 {@code DATA_TYPE}（如 {@code bigint}），不读 {@code COLUMN_TYPE}：
 * 本设计不校验长度与精度，读它也无人使用。
 */
public class DatabaseSchemaReader {

    /** 单条 SQL 的 IN 列表上限，避免超长语句。 */
    static final int IN_BATCH_SIZE = 500;

    /** 读取指定数据源中这些表的实际结构。表名集合为空时不做任何查询。 */
    public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys)
            throws SQLException {
        if (keys == null || keys.isEmpty()) {
            return new ActualSchema(datasourceName, Map.of());
        }

        Map<TableKey, ActualTable> collected = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection()) {
            String defaultSchema = currentDatabase(connection);
            // 按解析出的 schema 分组；未指定 schema 的用当前库
            Map<String, Set<String>> bySchema = new LinkedHashMap<>();
            for (TableKey key : keys) {
                String schema = key.schema() == null ? defaultSchema : key.schema();
                bySchema.computeIfAbsent(schema, k -> new LinkedHashSet<>()).add(key.table());
            }

            for (Map.Entry<String, Set<String>> entry : bySchema.entrySet()) {
                String schema = entry.getKey();
                if (schema == null) {
                    continue;
                }
                for (List<String> batch : batch(List.copyOf(entry.getValue()), IN_BATCH_SIZE)) {
                    collected.putAll(mapRows(queryColumns(connection, schema, batch)));
                }
            }
        }
        return new ActualSchema(datasourceName, Map.copyOf(collected));
    }

    /** 取当前库名；部分驱动/模式不支持时返回 null。 */
    private static String currentDatabase(Connection connection) {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT DATABASE()")) {
            return rs.next() ? rs.getString(1) : null;
        } catch (SQLException e) {
            return null;
        }
    }

    private static List<Map<String, Object>> queryColumns(Connection connection,
                                                          String schema,
                                                          List<String> tables) throws SQLException {
        String placeholders = tables.stream().map(t -> "?").collect(Collectors.joining(", "));
        String sql = "SELECT TABLE_SCHEMA, TABLE_NAME, COLUMN_NAME, DATA_TYPE "
                + "FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME IN (" + placeholders + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, schema);
            for (int i = 0; i < tables.size(); i++) {
                statement.setString(i + 2, tables.get(i));
            }
            try (ResultSet rs = statement.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("TABLE_SCHEMA", rs.getString("TABLE_SCHEMA"));
                    row.put("TABLE_NAME", rs.getString("TABLE_NAME"));
                    row.put("COLUMN_NAME", rs.getString("COLUMN_NAME"));
                    row.put("DATA_TYPE", rs.getString("DATA_TYPE"));
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    /** 行 → 表结构。纯函数，便于无数据库单测。 */
    public static Map<TableKey, ActualTable> mapRows(List<Map<String, Object>> rows) {
        Map<TableKey, ActualTable> result = new LinkedHashMap<>();
        if (rows == null) {
            return result;
        }
        Map<TableKey, List<ActualColumn>> buffer = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String tableName = asString(row.get("TABLE_NAME"));
            String columnName = asString(row.get("COLUMN_NAME"));
            if (tableName == null || columnName == null) {
                continue;
            }
            String schema = asString(row.get("TABLE_SCHEMA"));
            String dataType = asString(row.get("DATA_TYPE"));
            TableKey key = new TableKey(schema == null || schema.isBlank() ? null : schema, tableName);
            buffer.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new ActualColumn(columnName, dataType == null ? "" : dataType.toLowerCase()));
        }
        for (Map.Entry<TableKey, List<ActualColumn>> entry : buffer.entrySet()) {
            result.put(entry.getKey(), new ActualTable(entry.getKey(), List.copyOf(entry.getValue())));
        }
        return result;
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    /** 把列表切成每片最多 {@code size} 个元素。 */
    public static <T> List<List<T>> batch(List<T> source, int size) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < source.size(); i += size) {
            batches.add(List.copyOf(source.subList(i, Math.min(source.size(), i + size))));
        }
        return batches;
    }
}
```

> 注意：`mapRows` 的 `null` schema 分支与 `read` 中「未指定 schema 时用当前库」是两条不同路径 —— `read` 负责把 `null` schema 解析成当前库名后才查询，所以真实数据库返回的行几乎不会 `TABLE_SCHEMA` 为 null。`nullSchemaBecomesNullKeyComponent` 只是固化 `mapRows` 的容错行为。

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=DatabaseSchemaReaderTest`
Expected: PASS，7 个测试全绿

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 读取 information_schema 实际表结构，含行映射与分批纯函数"
```

---

## Task 8: MySqlTypeMapper —— Java 类型 → 允许的 MySQL 类型

**Files:**
- Create: `.../validate/MySqlTypeMapper.java`
- Test: `.../test/.../validate/MySqlTypeMapperTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.TypeCheckMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MySqlTypeMapperTest {

    private final MySqlTypeMapper mapper = new MySqlTypeMapper();

    @Test
    void unknownJavaTypeYieldsEmptyOptional() {
        assertThat(mapper.allowed(Object.class, TypeCheckMode.LOOSE)).isEmpty();
        assertThat(mapper.allowed(Object.class, TypeCheckMode.STRICT)).isEmpty();
    }

    @Test
    void strictModeAllowsOnlyCanonicalType() {
        assertThat(mapper.allowed(Long.class, TypeCheckMode.STRICT)).contains(Set.of("bigint"));
        assertThat(mapper.allowed(String.class, TypeCheckMode.STRICT)).contains(Set.of("varchar"));
        assertThat(mapper.allowed(BigDecimal.class, TypeCheckMode.STRICT)).contains(Set.of("decimal"));
    }

    @Test
    void strictModeRejectsWidening() {
        assertThat(mapper.isCompatible(Long.class, "int", TypeCheckMode.STRICT)).isFalse();
        assertThat(mapper.isCompatible(Integer.class, "bigint", TypeCheckMode.STRICT)).isFalse();
    }

    @Test
    void looseModeAllowsSafeWidening() {
        // Java Long 能容纳 int 值
        assertThat(mapper.isCompatible(Long.class, "int", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Long.class, "bigint", TypeCheckMode.LOOSE)).isTrue();
        // Java Integer 不能安全容纳 bigint 值
        assertThat(mapper.isCompatible(Integer.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void looseModeAllowsStringAgainstTextVariants() {
        for (String type : Set.of("varchar", "char", "text", "tinytext", "mediumtext", "longtext", "enum", "set", "json")) {
            assertThat(mapper.isCompatible(String.class, type, TypeCheckMode.LOOSE))
                    .as("String 应兼容 %s", type).isTrue();
        }
    }

    @Test
    void looseModeAllowsBigDecimalAgainstAnyNumeric() {
        for (String type : Set.of("decimal", "numeric", "bigint", "int", "tinyint", "double", "float")) {
            assertThat(mapper.isCompatible(BigDecimal.class, type, TypeCheckMode.LOOSE))
                    .as("BigDecimal 应兼容 %s", type).isTrue();
        }
    }

    @Test
    void numericAndStringAreNotInterchangeable() {
        assertThat(mapper.isCompatible(Long.class, "varchar", TypeCheckMode.LOOSE)).isFalse();
        assertThat(mapper.isCompatible(String.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
        assertThat(mapper.isCompatible(BigDecimal.class, "varchar", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void looseModeAllowsDatetimeAgainstTimestamp() {
        assertThat(mapper.isCompatible(LocalDateTime.class, "datetime", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalDateTime.class, "timestamp", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalDateTime.class, "date", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void dateTypesCoverTheExpectedJavaSet() {
        assertThat(mapper.isCompatible(LocalDate.class, "date", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(LocalTime.class, "time", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(java.util.Date.class, "datetime", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(java.util.Date.class, "date", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Instant.class, "timestamp", TypeCheckMode.LOOSE)).isTrue();
    }

    @Test
    void byteArrayMapsToBlobFamily() {
        for (String type : Set.of("blob", "tinyblob", "mediumblob", "longblob", "varbinary", "binary")) {
            assertThat(mapper.isCompatible(byte[].class, type, TypeCheckMode.LOOSE))
                    .as("byte[] 应兼容 %s", type).isTrue();
        }
        assertThat(mapper.isCompatible(byte[].class, "varchar", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void booleanMapsToTinyint() {
        assertThat(mapper.isCompatible(Boolean.class, "tinyint", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Boolean.class, "bit", TypeCheckMode.LOOSE)).isTrue();
        assertThat(mapper.isCompatible(Boolean.class, "bigint", TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void actualDataTypeComparisonIsCaseInsensitive() {
        assertThat(mapper.isCompatible(Long.class, "BIGINT", TypeCheckMode.LOOSE)).isTrue();
    }

    @Test
    void nullActualTypeIsIncompatible() {
        assertThat(mapper.isCompatible(Long.class, null, TypeCheckMode.LOOSE)).isFalse();
    }

    @Test
    void canonicalTypeIsExposedForMessages() {
        assertThat(mapper.canonicalDataType(Long.class)).isEqualTo("bigint");
        assertThat(mapper.canonicalDataType(Object.class)).isNull();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=MySqlTypeMapperTest`
Expected: 编译失败，`cannot find symbol: class MySqlTypeMapper`

- [ ] **Step 3: 写 MySqlTypeMapper**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.TypeCheckMode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Java 类型 → 允许的 MySQL {@code DATA_TYPE} 集合。
 *
 * <p>比对的是 {@code DATA_TYPE}（如 {@code bigint}），不含长度与精度 ——
 * MyBatis-Plus 的 {@code TableInfo} 不保留 Java 侧长度信息，无法校验长度。
 *
 * <p>映射表未命中的 Java 类型返回空 {@link Optional}，表示「不知道」而非「不兼容」，
 * 由调用方跳过并记 info 日志，避免枚举类型、自定义值对象造成误报。
 */
public class MySqlTypeMapper {

    /** 每个 Java 类型的规范（strict）类型 + 宽松（loose）可接受集合。 */
    private static final Map<Class<?>, Mapping> MAPPINGS = new LinkedHashMap<>();

    private record Mapping(String canonical, Set<String> loose) {
    }

    private static void put(Class<?> javaType, String canonical, String... looseExtras) {
        Set<String> loose = new LinkedHashSet<>();
        loose.add(canonical);
        for (String extra : looseExtras) {
            loose.add(extra);
        }
        MAPPINGS.put(javaType, new Mapping(canonical, Set.copyOf(loose)));
    }

    static {
        put(Long.class, "bigint", "int", "mediumint", "smallint", "tinyint");
        put(Integer.class, "int", "mediumint", "smallint", "tinyint");
        put(Short.class, "smallint", "tinyint");
        put(Byte.class, "tinyint");
        put(Boolean.class, "tinyint", "bit");
        put(BigDecimal.class, "decimal",
                "numeric", "bigint", "int", "mediumint", "smallint", "tinyint", "double", "float");
        put(Double.class, "double", "float", "decimal", "numeric");
        put(Float.class, "float");
        put(String.class, "varchar",
                "char", "text", "tinytext", "mediumtext", "longtext", "enum", "set", "json");
        put(LocalDate.class, "date");
        put(LocalTime.class, "time");
        put(LocalDateTime.class, "datetime", "timestamp");
        put(Date.class, "datetime", "timestamp", "date", "time");
        put(Instant.class, "datetime", "timestamp");
        put(OffsetDateTime.class, "datetime", "timestamp");
        put(ZonedDateTime.class, "datetime", "timestamp");
        put(byte[].class, "blob", "tinyblob", "mediumblob", "longblob", "varbinary", "binary");
    }

    /** 该 Java 类型允许出现的 MySQL {@code DATA_TYPE} 集合；未知类型返回空。 */
    public Optional<Set<String>> allowed(Class<?> javaType, TypeCheckMode mode) {
        Mapping mapping = MAPPINGS.get(javaType);
        if (mapping == null) {
            return Optional.empty();
        }
        if (mode == TypeCheckMode.STRICT) {
            return Optional.of(Set.of(mapping.canonical()));
        }
        return Optional.of(mapping.loose());
    }

    /** 该 Java 类型的规范 MySQL 类型，用于预警消息展示；未知类型返回 null。 */
    public String canonicalDataType(Class<?> javaType) {
        Mapping mapping = MAPPINGS.get(javaType);
        return mapping == null ? null : mapping.canonical();
    }

    /** 实际类型是否可接受。未知 Java 类型或 null 实际类型一律判为不兼容。 */
    public boolean isCompatible(Class<?> javaType, String actualDataType, TypeCheckMode mode) {
        if (actualDataType == null) {
            return false;
        }
        return allowed(javaType, mode)
                .map(set -> set.contains(actualDataType.toLowerCase()))
                .orElse(false);
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=MySqlTypeMapperTest`
Expected: PASS，14 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: Java 类型到 MySQL 类型映射，含 loose/strict 两种模式"
```

---

## Task 9: SchemaSnapshot 与 SchemaValidator 接口

**Files:**
- Create: `.../validate/SchemaSnapshot.java`
- Create: `.../validate/SchemaValidator.java`
- Test: `.../test/.../validate/SchemaSnapshotTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaSnapshotTest {

    @Test
    void delegatesLookupsToBothSides() {
        TableKey key = new TableKey(null, "t_order");
        ExpectedSchema expected = new ExpectedSchema("default",
                List.of(new ExpectedTable(key, "com.x.Order",
                        List.of(new ExpectedColumn("id", Long.class, true)))), List.of());
        ActualSchema actual = new ActualSchema("default", Map.of(key,
                new ActualTable(key, List.of(new ActualColumn("id", "bigint")))));

        SchemaSnapshot snapshot = new SchemaSnapshot("default", expected, actual);

        assertThat(snapshot.datasource()).isEqualTo("default");
        assertThat(snapshot.expected().tables()).hasSize(1);
        assertThat(snapshot.actual().hasTable(key)).isTrue();
        assertThat(snapshot.actual().table(key).hasColumn("id")).isTrue();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaSnapshotTest`
Expected: 编译失败，`cannot find symbol: class SchemaSnapshot`

- [ ] **Step 3: 写 SchemaSnapshot 与 SchemaValidator**

`SchemaSnapshot.java`：

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.metadata.ExpectedSchema;

/**
 * 一个数据源的「期望 vs 实际」配对快照。
 *
 * <p>只在一个数据源的两侧都成功获取后构造；读库失败由
 * {@code SchemaValidateRunner} 直接转成 issue，不进入校验器。
 */
public record SchemaSnapshot(String datasource, ExpectedSchema expected, ActualSchema actual) {
}
```

`SchemaValidator.java`：

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.SchemaIssue;

import java.util.List;

/**
 * 一类校验。
 *
 * <p>扩展方式：注册为 Spring Bean 即可被自动发现；用 {@code type()} 作为
 * {@code mp.schema-validate.checks} 的开关键。
 */
public interface SchemaValidator {

    /** 类型名，同时用于配置开关。 */
    String type();

    /** 执行校验。实现不抛异常；抛出的异常由 runner 兜底转成 issue。 */
    List<SchemaIssue> validate(SchemaSnapshot snapshot);
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaSnapshotTest`
Expected: PASS，1 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 新增 SchemaSnapshot 与 SchemaValidator 接口"
```

---

## Task 10: TableExistsValidator

**Files:**
- Create: `.../validate/TableExistsValidator.java`
- Test: `.../test/.../validate/TableExistsValidatorTest.java`
- Test fixture: `.../test/.../validate/SnapshotFixtures.java`

- [ ] **Step 1: 写测试夹具**

`SnapshotFixtures.java`：

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 手工构造 snapshot，用于纯逻辑校验器测试。 */
public final class SnapshotFixtures {

    private SnapshotFixtures() {
    }

    /** 期望列简写：name:javaType，typeCheckable 默认 true。 */
    public static ExpectedColumn expected(String name, Class<?> javaType) {
        return new ExpectedColumn(name, javaType, true);
    }

    /** 期望列简写：不可做类型校验。 */
    public static ExpectedColumn expectedNoTypeCheck(String name, Class<?> javaType) {
        return new ExpectedColumn(name, javaType, false);
    }

    /** 用简写构造一个期望表。 */
    public static ExpectedTable expectedTable(String table, ExpectedColumn... columns) {
        return new ExpectedTable(TableKey.parse(table), "com.x." + table, List.of(columns));
    }

    /** 用简写构造一个实际表。 */
    public static ActualTable actualTable(TableKey key, String... nameTypePairs) {
        List<ActualColumn> columns = new ArrayList<>();
        for (int i = 0; i < nameTypePairs.length; i += 2) {
            columns.add(new ActualColumn(nameTypePairs[i], nameTypePairs[i + 1]));
        }
        return new ActualTable(key, List.copyOf(columns));
    }

    /**
     * 构造 snapshot。
     *
     * @param expectedTables 期望表（实际侧按同名建表由 actualTables 指定）
     * @param actualTables   实际表，键为表名字符串
     */
    public static SchemaSnapshot snapshot(List<ExpectedTable> expectedTables,
                                         Map<String, ActualTable> actualTables) {
        ExpectedSchema expected = new ExpectedSchema("default", expectedTables, List.of());
        Map<TableKey, ActualTable> actual = new LinkedHashMap<>(actualTables.size());
        for (Map.Entry<String, ActualTable> entry : actualTables.entrySet()) {
            actual.put(TableKey.parse(entry.getKey()), entry.getValue());
        }
        return new SchemaSnapshot("default", expected, new ActualSchema("default", Map.copyOf(actual)));
    }

    /** 单表 snapshot 的便捷构造。 */
    public static SchemaSnapshot single(ExpectedTable expectedTable, ActualTable actualTableOrNull) {
        Map<String, ActualTable> actuals = new LinkedHashMap<>();
        if (actualTableOrNull != null) {
            actuals.put(expectedTable.key().display(), actualTableOrNull);
        }
        return snapshot(List.of(expectedTable), actuals);
    }
}
```

- [ ] **Step 2: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.meteor.mpschema.validate.SnapshotFixtures.expected;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedTable;
import static org.assertj.core.api.Assertions.assertThat;

class TableExistsValidatorTest {

    private final TableExistsValidator validator = new TableExistsValidator();

    @Test
    void typeIsTableExists() {
        assertThat(validator.type()).isEqualTo("table-exists");
    }

    @Test
    void reportsMissingTable() {
        ExpectedTable expected = expectedTable("t_order_log", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).kind()).isEqualTo(IssueKind.TABLE_MISSING);
        assertThat(issues.get(0).table()).isEqualTo("t_order_log");
        assertThat(issues.get(0).datasource()).isEqualTo("default");
    }

    @Test
    void passesWhenTablePresent() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingSchemaQualifiedTableIsReportedWithDisplayName() {
        ExpectedTable expected = expectedTable("other_db.t_schema", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).table()).isEqualTo("other_db.t_schema");
    }

    @Test
    void multipleMissingTablesAllReported() {
        List<ExpectedTable> tables = List.of(
                expectedTable("t_a", expected("id", Long.class)),
                expectedTable("t_b", expected("id", Long.class)));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.snapshot(tables, java.util.Map.of()));

        assertThat(issues).extracting(SchemaIssue::table).containsExactlyInAnyOrder("t_a", "t_b");
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=TableExistsValidatorTest`
Expected: 编译失败，`cannot find symbol: class TableExistsValidator`

- [ ] **Step 4: 写 TableExistsValidator**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;

/**
 * 校验实体映射的表在数据库中是否存在。
 *
 * <p>MySQL 的表至少有一列，因此「表出现在 information_schema.COLUMNS 结果中」
 * 等价于「表存在」，无需查询 information_schema.TABLES。
 */
public class TableExistsValidator implements SchemaValidator {

    public static final String TYPE = "table-exists";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        List<SchemaIssue> issues = new ArrayList<>();
        for (ExpectedTable table : snapshot.expected().tables()) {
            if (!snapshot.actual().hasTable(table.key())) {
                issues.add(SchemaIssue.tableMissing(snapshot.datasource(), table.key().display()));
            }
        }
        return issues;
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=TableExistsValidatorTest`
Expected: PASS，5 个测试全绿

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 表存在性校验器"
```

---

## Task 11: ColumnExistsValidator

**Files:**
- Create: `.../validate/ColumnExistsValidator.java`
- Test: `.../test/.../validate/ColumnExistsValidatorTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.meteor.mpschema.validate.SnapshotFixtures.expected;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedTable;
import static org.assertj.core.api.Assertions.assertThat;

class ColumnExistsValidatorTest {

    private final ColumnExistsValidator validator = new ColumnExistsValidator();

    @Test
    void typeIsColumnExists() {
        assertThat(validator.type()).isEqualTo("column-exists");
    }

    @Test
    void reportsEachMissingColumn() {
        ExpectedTable expected = expectedTable("t_order",
                expected("id", Long.class), expected("user_name", String.class), expected("status", Integer.class));
        TableKey key = TableKey.parse("t_order");

        // 实际只有 id，user_name 与 status 都缺
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).hasSize(2);
        assertThat(issues).allMatch(i -> i.kind() == IssueKind.COLUMN_MISSING);
        assertThat(issues).extracting(SchemaIssue::column).containsExactlyInAnyOrder("user_name", "status");
        assertThat(issues).allMatch(i -> "t_order".equals(i.table()));
    }

    @Test
    void passesWhenAllColumnsPresent() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void extraDatabaseColumnsAreNotReported() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        // 数据库多出一列 legacy_flag —— 不报
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint", "legacy_flag", "tinyint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingTableProducesNoColumnIssues() {
        ExpectedTable expected = expectedTable("t_gone", expected("id", Long.class));

        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(expected, null));

        // 表都不存在，报缺列没有意义；由 TableExistsValidator 负责
        assertThat(issues).isEmpty();
    }

    @Test
    void primaryKeyColumnIsValidatedToo() {
        // 实测事实：getFieldList() 不含主键，主键丢失是真实故障场景
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class), expected("name", String.class));
        TableKey key = TableKey.parse("t_order");

        // 实际表缺主键列 id
        List<SchemaIssue> issues = validator.validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "name", "varchar")));

        assertThat(issues).extracting(SchemaIssue::column).containsExactly("id");
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ColumnExistsValidatorTest`
Expected: 编译失败，`cannot find symbol: class ColumnExistsValidator`

- [ ] **Step 3: 写 ColumnExistsValidator**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;

/**
 * 校验实体映射的列在数据库表中是否存在。
 *
 * <p>表本身缺失时不报缺列 —— 那是 {@link TableExistsValidator} 的职责，
 * 重复报告只会让预警消息变长。
 *
 * <p>数据库多出的列不报：实体不需要映射表的所有列。
 */
public class ColumnExistsValidator implements SchemaValidator {

    public static final String TYPE = "column-exists";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        List<SchemaIssue> issues = new ArrayList<>();
        for (ExpectedTable expected : snapshot.expected().tables()) {
            ActualTable actual = snapshot.actual().table(expected.key());
            if (actual == null) {
                continue;
            }
            for (ExpectedColumn column : expected.columns()) {
                if (!actual.hasColumn(column.name())) {
                    issues.add(SchemaIssue.columnMissing(
                            snapshot.datasource(), expected.key().display(), column.name()));
                }
            }
        }
        return issues;
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ColumnExistsValidatorTest`
Expected: PASS，6 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 列存在性校验器"
```

---

## Task 12: ColumnTypeValidator

**Files:**
- Create: `.../validate/ColumnTypeValidator.java`
- Test: `.../test/.../validate/ColumnTypeValidatorTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.config.TypeCheckMode;
import io.github.meteor.mpschema.issue.IssueKind;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static io.github.meteor.mpschema.validate.SnapshotFixtures.expected;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedNoTypeCheck;
import static io.github.meteor.mpschema.validate.SnapshotFixtures.expectedTable;
import static org.assertj.core.api.Assertions.assertThat;

class ColumnTypeValidatorTest {

    private static ColumnTypeValidator validator(TypeCheckMode mode) {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setMode(mode);
        return new ColumnTypeValidator(props, new MySqlTypeMapper());
    }

    @Test
    void typeIsColumnType() {
        assertThat(validator(TypeCheckMode.LOOSE).type()).isEqualTo("column-type");
    }

    @Test
    void reportsMismatchWithBothTypesInDetail() {
        ExpectedTable expected = expectedTable("t_order", expected("amount", BigDecimal.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "amount", "varchar")));

        assertThat(issues).hasSize(1);
        SchemaIssue issue = issues.get(0);
        assertThat(issue.kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
        assertThat(issue.column()).isEqualTo("amount");
        assertThat(issue.detail()).contains("decimal").contains("BigDecimal").contains("varchar");
    }

    @Test
    void looseModeAcceptsWidening() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "int")));

        assertThat(issues).isEmpty();
    }

    @Test
    void strictModeRejectsWidening() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "int")));

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).kind()).isEqualTo(IssueKind.TYPE_MISMATCH);
    }

    @Test
    void columnsNotMarkedTypeCheckableAreSkipped() {
        // 声明了自定义 typeHandler 的列（通常是 JSON）
        ExpectedTable expected = expectedTable("t_order",
                expectedNoTypeCheck("payload", String.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "payload", "json")));

        assertThat(issues).isEmpty();
    }

    @Test
    void unknownJavaTypeIsSkippedNotFlagged() {
        ExpectedTable expected = expectedTable("t_order", expected("state", Object.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "state", "varchar")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingColumnIsNotReportedHere() {
        ExpectedTable expected = expectedTable("t_order", expected("ghost", Long.class));
        TableKey key = TableKey.parse("t_order");

        List<SchemaIssue> issues = validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")));

        assertThat(issues).isEmpty();
    }

    @Test
    void missingTableProducesNoTypeIssues() {
        ExpectedTable expected = expectedTable("t_gone", expected("id", Long.class));

        assertThat(validator(TypeCheckMode.LOOSE).validate(SnapshotFixtures.single(expected, null))).isEmpty();
    }

    @Test
    void matchingTypePasses() {
        ExpectedTable expected = expectedTable("t_order", expected("id", Long.class));
        TableKey key = TableKey.parse("t_order");

        assertThat(validator(TypeCheckMode.STRICT).validate(SnapshotFixtures.single(
                expected, SnapshotFixtures.actualTable(key, "id", "bigint")))).isEmpty();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ColumnTypeValidatorTest`
Expected: 编译失败，`cannot find symbol: class ColumnTypeValidator`

- [ ] **Step 3: 写 ColumnTypeValidator**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.config.TypeCheckMode;
import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedTable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 校验列类型是否兼容。
 *
 * <p>跳过三类情况，都不报问题：
 * <ul>
 *   <li>表不存在（{@link TableExistsValidator} 的职责）</li>
 *   <li>列不存在（{@link ColumnExistsValidator} 的职责）</li>
 *   <li>Java 类型无法映射到已知 MySQL 类型（枚举、自定义值对象），或实体声明了
 *       自定义 typeHandler</li>
 * </ul>
 */
public class ColumnTypeValidator implements SchemaValidator {

    public static final String TYPE = "column-type";

    private final MpSchemaValidateProperties properties;
    private final MySqlTypeMapper typeMapper;

    public ColumnTypeValidator(MpSchemaValidateProperties properties, MySqlTypeMapper typeMapper) {
        this.properties = properties;
        this.typeMapper = typeMapper;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
        TypeCheckMode mode = properties.getMode();
        List<SchemaIssue> issues = new ArrayList<>();

        for (ExpectedTable expected : snapshot.expected().tables()) {
            ActualTable actual = snapshot.actual().table(expected.key());
            if (actual == null) {
                continue;
            }
            for (ExpectedColumn column : expected.columns()) {
                if (!column.typeCheckable()) {
                    continue;
                }
                ActualColumn actualColumn = actual.column(column.name());
                if (actualColumn == null) {
                    continue;
                }
                Optional<Set<String>> allowed = typeMapper.allowed(column.javaType(), mode);
                if (allowed.isEmpty()) {
                    continue;
                }
                if (!allowed.get().contains(actualColumn.dataType())) {
                    issues.add(SchemaIssue.typeMismatch(
                            snapshot.datasource(),
                            expected.key().display(),
                            column.name(),
                            typeMapper.canonicalDataType(column.javaType()),
                            column.javaType() == null ? "null" : column.javaType().getSimpleName(),
                            actualColumn.dataType()));
                }
            }
        }
        return issues;
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=ColumnTypeValidatorTest`
Expected: PASS，9 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 列类型兼容性校验器"
```

---

## Task 13: 问题归并与企业微信消息构造

**Files:**
- Create: `.../alert/WeComMessageBuilder.java`
- Test: `.../test/.../alert/WeComMessageBuilderTest.java`

**说明：** 消息构造与发送分离 —— 构造是纯函数（可无网络单测），发送才涉及 HTTP。这对应 spec §7.1 的 `WeComMessageBuilderTest`。

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.issue.SchemaIssue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WeComMessageBuilderTest {

    private final WeComMessageBuilder builder = new WeComMessageBuilder();

    private static List<SchemaIssue> mixedIssues() {
        return List.of(
                SchemaIssue.tableMissing("default", "t_order_log"),
                SchemaIssue.columnMissing("default", "t_order", "user_name"),
                SchemaIssue.columnMissing("default", "t_order", "status"),
                SchemaIssue.columnMissing("default", "t_user", "nickname"),
                SchemaIssue.typeMismatch("default", "t_order", "amount", "decimal", "BigDecimal", "varchar"));
    }

    @Test
    void singleMessageContainsHeaderAndCount() {
        List<String> messages = builder.build(mixedIssues(), List.of(), 2048);

        assertThat(messages).hasSize(1);
        String body = messages.get(0);
        assertThat(body).contains("Schema 校验未通过");
        assertThat(body).contains("问题总数**：5");
        assertThat(body).contains("default");
    }

    @Test
    void issuesAreGroupedByKindThenTable() {
        String body = builder.build(mixedIssues(), List.of(), 2048).get(0);

        assertThat(body).contains("表不存在");
        assertThat(body).contains("字段缺失");
        assertThat(body).contains("类型不匹配");
        // 同一表的多个同类问题合并到一行
        assertThat(body).contains("`user_name`");
        assertThat(body).contains("`status`");
        // t_order 同时有「字段缺失」与「类型不匹配」两类问题，
        // 落在两个不同的 kind 块中，故表名出现两次（每块一次）
        assertThat(countOccurrences(body, "**t_order**：")).isEqualTo(2);
        // 块内同一表不重复出现：字段缺失块里 t_user 与 t_order 各一次
        assertThat(countOccurrences(body, "**t_user**：")).isEqualTo(1);
    }

    @Test
    void mentionedMobilesAreRendered() {
        String body = builder.build(mixedIssues(), List.of("13800000000", "13900000000"), 2048).get(0);

        assertThat(body).contains("13800000000");
        assertThat(body).contains("13900000000");
    }

    @Test
    void noMentionsMeansNoMentionLine() {
        String body = builder.build(List.of(SchemaIssue.tableMissing("d", "t")), List.of(), 2048).get(0);

        assertThat(body).doesNotContain("请关注");
    }

    @Test
    void multipleDatasourcesAreLabelled() {
        List<SchemaIssue> issues = List.of(
                SchemaIssue.tableMissing("master", "t_a"),
                SchemaIssue.tableMissing("order_db", "t_b"));

        String body = builder.build(issues, List.of(), 2048).get(0);

        assertThat(body).contains("master").contains("order_db");
    }

    @Test
    void oversizedPayloadIsSplitWithoutCuttingAnIssue() {
        List<SchemaIssue> many = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            many.add(SchemaIssue.columnMissing("default", "t_table_" + i, "column_with_a_long_name_" + i));
        }

        List<String> messages = builder.build(many, List.of(), 512);

        assertThat(messages).hasSizeGreaterThan(1);
        for (String message : messages) {
            // 每条消息（含分片标注）不超阈值太多；允许尾部标注少量超出
            assertThat(message.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(512 + 64);
            // 分片不切断单条问题：不出现半个列名
            assertThat(message).doesNotContain("column_with_a_long_nam`");
        }
    }

    @Test
    void singleIssueLargerThanLimitStillEmitsThatOneIssue() {
        // 单条问题本身就超阈值：必须发出而不是丢弃
        List<SchemaIssue> issues = List.of(
                SchemaIssue.typeMismatch("default", "t_" + "x".repeat(400), "c", "decimal", "BigDecimal", "varchar"));

        List<String> messages = builder.build(issues, List.of(), 128);

        assertThat(messages).hasSize(1);
        assertThat(messages.get(0)).contains("t_xxx");
    }

    @Test
    void emptyIssuesYieldNoMessages() {
        assertThat(builder.build(List.of(), List.of(), 2048)).isEmpty();
        assertThat(builder.build(null, List.of(), 2048)).isEmpty();
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=WeComMessageBuilderTest`
Expected: 编译失败，`cannot find symbol: class WeComMessageBuilder`

- [ ] **Step 3: 写 WeComMessageBuilder**

```java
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
        List<String> blocks = renderBlocks(issues);

        List<String> messages = new ArrayList<>();
        StringBuilder current = new StringBuilder(header);
        for (String block : blocks) {
            // 单个 block 自身超阈值时也必须发出，否则问题会被静默丢弃
            if (bytes(current.toString()) + bytes(block) > limit && current.length() > header.length()) {
                messages.add(current.toString());
                current = new StringBuilder(renderContinuationHeader(issues, messages.size()));
            }
            current.append(block);
        }
        if (current.length() > 0) {
            messages.add(current.toString());
        }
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

    /** 按「问题种类 → 表」两级归并，产出 markdown 块。 */
    private static List<String> renderBlocks(List<SchemaIssue> issues) {
        Map<IssueKind, Map<String, List<SchemaIssue>>> grouped = new EnumMap<>(IssueKind.class);
        Map<IssueKind, List<SchemaIssue>> tableless = new EnumMap<>(IssueKind.class);

        for (SchemaIssue issue : issues) {
            if (issue.table() == null) {
                tableless.computeIfAbsent(issue.kind(), k -> new ArrayList<>()).add(issue);
            } else {
                grouped.computeIfAbsent(issue.kind(), k -> new LinkedHashMap<>())
                        .computeIfAbsent(tableLabel(issue), k -> new ArrayList<>())
                        .add(issue);
            }
        }

        List<String> blocks = new ArrayList<>();
        for (IssueKind kind : IssueKind.values()) {
            Map<String, List<SchemaIssue>> byTable = grouped.get(kind);
            List<SchemaIssue> orphan = tableless.get(kind);
            boolean hasAny = (byTable != null && !byTable.isEmpty()) || (orphan != null && !orphan.isEmpty());
            if (!hasAny) {
                continue;
            }

            int count = (byTable == null ? 0 : byTable.values().stream().mapToInt(List::size).sum())
                    + (orphan == null ? 0 : orphan.size());
            StringBuilder sb = new StringBuilder();
            sb.append("### ").append(kind.label()).append("（").append(count).append("）\n");

            if (byTable != null) {
                for (Map.Entry<String, List<SchemaIssue>> entry : byTable.entrySet()) {
                    sb.append("> **").append(entry.getKey()).append("**：");
                    if (kind == IssueKind.TYPE_MISMATCH) {
                        sb.append(renderTypeMismatchList(entry.getValue()));
                    } else {
                        sb.append(renderColumnList(entry.getValue(), "`"));
                    }
                    sb.append('\n');
                }
            }
            if (orphan != null) {
                for (SchemaIssue issue : orphan) {
                    sb.append("> ").append(issue.detail()).append('\n');
                }
            }
            sb.append('\n');
            blocks.add(sb.toString());
        }
        return blocks;
    }

    private static String renderColumnList(List<SchemaIssue> issues, String quote) {
        Set<String> columns = new LinkedHashSet<>();
        for (SchemaIssue issue : issues) {
            columns.add(issue.column() == null ? issue.detail() : quote + issue.column() + quote);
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

    private static String tableLabel(SchemaIssue issue) {
        return issue.table();
    }

    private static int bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=WeComMessageBuilderTest`
Expected: PASS，8 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 企业微信消息构造，按种类与表两级归并并分片"
```

---

## Task 14: AlertSender 接口与 WeComAlertSender

**Files:**
- Create: `.../alert/AlertSender.java`
- Create: `.../alert/WeComAlertSender.java`
- Test: `.../test/.../alert/WeComAlertSenderTest.java`

**HTTP 客户端选择：** 用 spring-web 的 `RestClient`（Spring 6.1+，本机 6.2.12 已确认存在）。spring-web 声明为 `optional`，因此实现类必须**不能**在类签名或字段上暴露 `RestClient` 类型，否则宿主缺 spring-web 时会 `NoClassDefFoundError`。做法：把 `RestClient` 藏在方法体内按需创建，并用单独的 `@ConditionalOnClass` 守卫自动配置。

- [ ] **Step 1: 写失败的测试**

```java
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
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=WeComAlertSenderTest`
Expected: 编译失败，`cannot find symbol: class WeComAlertSender`

- [ ] **Step 3: 写 AlertSender**

```java
package io.github.meteor.mpschema.alert;

import io.github.meteor.mpschema.issue.SchemaIssue;

import java.util.List;

/**
 * 预警渠道。
 *
 * <p>扩展方式：注册为 Spring Bean，{@code type()} 与配置
 * {@code mp.schema-validate.alert.type} 匹配者被选中。
 *
 * <p>实现必须自行吞掉所有异常 —— 预警是旁路，不能成为新的故障点。
 */
public interface AlertSender {

    /** 渠道类型名。 */
    String type();

    /** 发送预警。实现不得抛出异常。 */
    void send(List<SchemaIssue> issues);
}
```

- [ ] **Step 4: 写 WeComAlertSender**

```java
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
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=WeComAlertSenderTest`
Expected: PASS，9 个测试全绿

> `com.sun.net.httpserver.HttpServer` 在 JDK 内置，无需额外依赖。若测试因模块可见性失败，改用 `spring-boot-starter-test` 里的 `MockRestServiceServer`。

- [ ] **Step 6: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 企业微信预警发送，失败仅记日志不阻断"
```

---

## Task 15: SchemaValidateRunner —— 编排与 fail-fast

**Files:**
- Create: `.../validate/SchemaValidateRunner.java`
- Test: `.../test/.../validate/SchemaValidateRunnerTest.java`

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.ExpectedColumn;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.ExpectedTable;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaValidateRunnerTest {

    private static SchemaUnit unit() {
        return new SchemaUnit("default", null, List.of(), List.of());
    }

    private static ExpectedTable expectedTable(String name) {
        return new ExpectedTable(TableKey.parse(name), "com.x.T", List.of(new ExpectedColumn("id", Long.class, true)));
    }

    /** 期望有一张表 t_missing，实际库里没有 → 产生 1 个问题。 */
    private static SchemaMetadataSource sourceWithOneExpectedTable() {
        return () -> List.of(unit());
    }

    /** 返回「期望 t_missing、实际为空」的 reader。 */
    private static DatabaseSchemaReader readerReturningEmpty() {
        return new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                return new ActualSchema(datasourceName, Map.of());
            }
        };
    }

    /** reader 返回实际表 t_missing 存在且含 id 列。 */
    private static DatabaseSchemaReader readerReturningMatch() {
        return new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                TableKey key = TableKey.parse("t_missing");
                return new ActualSchema(datasourceName, Map.of(key,
                        new io.github.meteor.mpschema.db.ActualTable(key,
                                List.of(new io.github.meteor.mpschema.db.ActualColumn("id", "bigint")))));
            }
        };
    }

    /** 期望侧由真实 TableInfo 提供；本测试直接注入 ExpectedSchema 以隔离编排逻辑。 */
    private static ExpectedSchema expectedSchema(String table) {
        return new ExpectedSchema("default", List.of(expectedTable(table)), List.of());
    }

    @Test
    void disabledPropertiesSkipsEverything() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setEnabled(false);
        props.setFailFast(true);

        List<SchemaValidator> validators = new ArrayList<>();
        validators.add(new TableExistsValidator());

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                validators,
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void failFastThrowsExceptionWithIssues() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                List.of(new TableExistsValidator()),
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues()).hasSize(1))
                .hasMessageContaining("t_missing");
    }

    @Test
    void failFastFalseOnlyLogsAndContinues() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(false);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningEmpty(),
                List.of(new TableExistsValidator()),
                List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void noIssuesMeansNoAlert() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props,
                sourceWithOneExpectedTable(),
                readerReturningMatch(),
                List.of(new TableExistsValidator(), new ColumnExistsValidator()),
                List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).isEmpty();
    }

    @Test
    void alertIsSentWhenConfiguredTypeMatches() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().setType("wecom");
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)).hasSize(1);
    }

    @Test
    void alertTypeMismatchSendsNothing() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.getAlert().setEnabled(true);
        props.getAlert().setType("dingtalk");
        List<List<SchemaIssue>> sent = new ArrayList<>();

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(alertSender("wecom", sent)),
                ds -> expectedSchema("t_missing"));

        runner.afterSingletonsInstantiated();

        assertThat(sent).isEmpty();
    }

    @Test
    void alertFailureNeverBlocksEvenWithFailFast() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(false);
        props.getAlert().setEnabled(true);
        props.getAlert().setType("wecom");

        AlertSender throwing = new AlertSender() {
            @Override
            public String type() {
                return "wecom";
            }

            @Override
            public void send(List<SchemaIssue> issues) {
                throw new IllegalStateException("network down");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(throwing),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void validatorFailureIsConvertedToIssueNotPropagated() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        SchemaValidator exploding = new SchemaValidator() {
            @Override
            public String type() {
                return "boom";
            }

            @Override
            public List<SchemaIssue> validate(SchemaSnapshot snapshot) {
                throw new IllegalStateException("validator bug");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(exploding), List.of(), ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues())
                        .anyMatch(i -> i.kind() == io.github.meteor.mpschema.issue.IssueKind.VALIDATOR_FAILURE));
    }

    @Test
    void disabledCheckTypeIsNotRun() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);
        props.getChecks().put("table-exists", false);

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), readerReturningEmpty(),
                List.of(new TableExistsValidator()), List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatCode(runner::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

    @Test
    void readFailureBecomesIssue() {
        MpSchemaValidateProperties props = new MpSchemaValidateProperties();
        props.setFailFast(true);

        DatabaseSchemaReader brokenReader = new DatabaseSchemaReader() {
            @Override
            public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys)
                    throws SQLException {
                throw new SQLException("access denied");
            }
        };

        SchemaValidateRunner runner = new SchemaValidateRunner(
                props, sourceWithOneExpectedTable(), brokenReader,
                List.of(new TableExistsValidator()), List.of(),
                ds -> expectedSchema("t_missing"));

        assertThatThrownBy(runner::afterSingletonsInstantiated)
                .isInstanceOf(SchemaValidateException.class)
                .satisfies(e -> assertThat(((SchemaValidateException) e).issues())
                        .anyMatch(i -> i.kind() == io.github.meteor.mpschema.issue.IssueKind.READ_FAILURE));
    }

    private static AlertSender alertSender(String type, List<List<SchemaIssue>> sink) {
        return new AlertSender() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public void send(List<SchemaIssue> issues) {
                sink.add(issues);
            }
        };
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaValidateRunnerTest`
Expected: 编译失败，`cannot find symbol: class SchemaValidateRunner`

- [ ] **Step 3: 写 SchemaValidateRunner**

```java
package io.github.meteor.mpschema.validate;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.issue.SchemaIssue;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.ExpectedSchema;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 校验编排入口。
 *
 * <p>时点选择 {@link SmartInitializingSingleton#afterSingletonsInstantiated()}：
 * 它在 {@code preInstantiateSingletons()} 末尾执行，早于 {@code ApplicationReadyEvent}，
 * 此时 Web 端口尚未对外就绪。失败时抛 {@link SchemaValidateException}，该异常会传出
 * {@code SpringApplication.run()}，使进程非零退出（已实测验证）。
 */
public class SchemaValidateRunner implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(SchemaValidateRunner.class);

    private final MpSchemaValidateProperties properties;
    private final SchemaMetadataSource metadataSource;
    private final DatabaseSchemaReader schemaReader;
    private final List<SchemaValidator> validators;
    private final List<AlertSender> alertSenders;
    private final Function<SchemaUnit, ExpectedSchema> expectedSchemaFactory;

    public SchemaValidateRunner(MpSchemaValidateProperties properties,
                                SchemaMetadataSource metadataSource,
                                DatabaseSchemaReader schemaReader,
                                List<SchemaValidator> validators,
                                List<AlertSender> alertSenders,
                                Function<SchemaUnit, ExpectedSchema> expectedSchemaFactory) {
        this.properties = properties;
        this.metadataSource = metadataSource;
        this.schemaReader = schemaReader;
        this.validators = List.copyOf(validators);
        this.alertSenders = List.copyOf(alertSenders);
        this.expectedSchemaFactory = expectedSchemaFactory;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!properties.isEnabled()) {
            log.debug("[mp-schema-validate] 校验未启用，跳过");
            return;
        }

        List<SchemaIssue> issues = new ArrayList<>();
        for (SchemaUnit unit : metadataSource.load()) {
            issues.addAll(validateUnit(unit));
        }

        if (issues.isEmpty()) {
            log.info("[mp-schema-validate] Schema 校验通过");
            return;
        }

        log.error("[mp-schema-validate] Schema 校验未通过，共 {} 个问题", issues.size());
        issues.forEach(issue -> log.error("[mp-schema-validate]   [{}] {} {}",
                issue.kind().label(),
                issue.table() == null ? "" : issue.table(),
                issue.detail()));

        sendAlert(issues);

        if (properties.isFailFast()) {
            throw new SchemaValidateException(issues);
        }
        log.error("[mp-schema-validate] fail-fast=false，继续启动");
    }

    private List<SchemaIssue> validateUnit(SchemaUnit unit) {
        ExpectedSchema expected = expectedSchemaFactory.apply(unit);
        if (!expected.skippedEntities().isEmpty()) {
            log.debug("[mp-schema-validate] 数据源 {} 跳过未注册实体（无 Mapper 引用）：{}",
                    unit.name(), expected.skippedEntities());
        }

        ActualSchema actual;
        try {
            actual = schemaReader.read(unit.name(), unit.dataSource(), expected.tableKeys());
        } catch (Exception e) {
            log.error("[mp-schema-validate] 读取数据源 {} 的表结构失败", unit.name(), e);
            return List.of(SchemaIssue.readFailure(unit.name(), e.toString()));
        }

        SchemaSnapshot snapshot = new SchemaSnapshot(unit.name(), expected, actual);
        List<SchemaIssue> issues = new ArrayList<>();
        for (SchemaValidator validator : validators) {
            if (!properties.isCheckEnabled(validator.type())) {
                log.debug("[mp-schema-validate] 校验类型 {} 已关闭，跳过", validator.type());
                continue;
            }
            try {
                issues.addAll(validator.validate(snapshot));
            } catch (Exception e) {
                log.error("[mp-schema-validate] 校验器 {} 执行失败", validator.type(), e);
                issues.add(SchemaIssue.validatorFailure(unit.name(), validator.type(), e.toString()));
            }
        }
        return issues;
    }

    private void sendAlert(List<SchemaIssue> issues) {
        if (!properties.getAlert().isEnabled()) {
            return;
        }
        String configuredType = properties.getAlert().getType();
        AlertSender selected = null;
        for (AlertSender sender : alertSenders) {
            if (configuredType != null && configuredType.equals(sender.type())) {
                if (selected != null) {
                    log.warn("[mp-schema-validate] 存在多个 type={} 的 AlertSender，使用第一个（{}）",
                            configuredType, selected.getClass().getName());
                    break;
                }
                selected = sender;
            }
        }
        if (selected == null) {
            log.warn("[mp-schema-validate] 未找到 type={} 的 AlertSender，跳过预警", configuredType);
            return;
        }
        try {
            selected.send(issues);
        } catch (Exception e) {
            log.warn("[mp-schema-validate] 预警发送失败（已忽略）：{}", e.toString());
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaValidateRunnerTest`
Expected: PASS，10 个测试全绿

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 校验编排入口，含 fail-fast 阻断与预警旁路"
```

---

## Task 16: 自动配置与注册入口

**Files:**
- Create: `.../autoconfigure/SchemaValidateAutoConfiguration.java`
- Create: `mp-schema-validate-starter/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Test: `.../test/.../autoconfigure/SchemaValidateAutoConfigurationTest.java`

**偏离 spec 说明（有意收窄）：** spec §6.7 提到给校验器也加 `@ConditionalOnProperty`。本计划**不给内置校验器加条件注解** —— 它们无条件注册为 Bean，启停完全由运行时 `checks` 映射（`isCheckEnabled`）控制。理由：两套开关机制（Bean 注册 + checks 映射）语义重叠且互相干扰，使用者会困惑「关掉 Bean 是不是就等于 checks=false」。预警渠道仍用 `@ConditionalOnProperty`，因为它是**可替换实现**而非可启停开关，语义不同。

- [ ] **Step 1: 写失败的测试**

```java
package io.github.meteor.mpschema.autoconfigure;

import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.alert.WeComAlertSender;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.validate.ColumnExistsValidator;
import io.github.meteor.mpschema.validate.ColumnTypeValidator;
import io.github.meteor.mpschema.validate.SchemaValidateRunner;
import io.github.meteor.mpschema.validate.SchemaValidator;
import io.github.meteor.mpschema.validate.TableExistsValidator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaValidateAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SchemaValidateAutoConfiguration.class));

    @Test
    void registersAllComponentsByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(MpSchemaValidateProperties.class);
            assertThat(context).hasSingleBean(SchemaMetadataSource.class);
            assertThat(context).hasSingleBean(SchemaValidateRunner.class);
            assertThat(context).hasSingleBean(TableExistsValidator.class);
            assertThat(context).hasSingleBean(ColumnExistsValidator.class);
            assertThat(context).hasSingleBean(ColumnTypeValidator.class);
            assertThat(context).getBeans(SchemaValidator.class).hasSize(3);
        });
    }

    @Test
    void disabledByPropertyRegistersNothing() {
        runner.withPropertyValues("mp.schema-validate.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(SchemaValidateRunner.class));
    }

    @Test
    void validatorsAreRegisteredEvenWhenCheckTypeDisabled() {
        // 启停交给运行时 checks 映射，不通过 Bean 注册控制
        runner.withPropertyValues("mp.schema-validate.checks.table-exists=false").run(context -> {
            assertThat(context).hasSingleBean(TableExistsValidator.class);
            MpSchemaValidateProperties props = context.getBean(MpSchemaValidateProperties.class);
            assertThat(props.isCheckEnabled("table-exists")).isFalse();
        });
    }

    @Test
    void wecomSenderRegisteredByDefaultType() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(AlertSender.class);
            assertThat(context.getBean(AlertSender.class)).isInstanceOf(WeComAlertSender.class);
        });
    }

    @Test
    void wecomSenderAbsentWhenTypeIsSomethingElse() {
        runner.withPropertyValues("mp.schema-validate.alert.type=dingtalk").run(context ->
                assertThat(context).doesNotHaveBean(WeComAlertSender.class));
    }

    @Test
    void userSuppliedMetadataSourceWins() {
        runner.withBean("customMetadataSource", SchemaMetadataSource.class,
                        () -> (SchemaMetadataSource) () -> java.util.List.of())
                .run(context -> assertThat(context).getBeans(SchemaMetadataSource.class).hasSize(1));
    }

    @Test
    void propertiesAreBound() {
        runner.withPropertyValues(
                        "mp.schema-validate.fail-fast=true",
                        "mp.schema-validate.mode=strict",
                        "mp.schema-validate.exclude-tables[0]=t_log",
                        "mp.schema-validate.base-packages[0]=com.example.entity")
                .run(context -> {
                    MpSchemaValidateProperties props = context.getBean(MpSchemaValidateProperties.class);
                    assertThat(props.isFailFast()).isTrue();
                    assertThat(props.getMode()).isEqualTo(io.github.meteor.mpschema.config.TypeCheckMode.STRICT);
                    assertThat(props.isTableExcluded("t_log")).isTrue();
                    assertThat(props.getBasePackages()).containsExactly("com.example.entity");
                });
    }
}
```

**注意跨测试污染**：`ApplicationContextRunner` 会 refresh 上下文，从而**真的触发** `SchemaValidateRunner.afterSingletonsInstantiated()`。而 `TableInfoHelper` 的缓存是**进程级 static** —— 若同 JVM 内先跑过 `TableInfoFixtures` 注册了实体，这些测试里的 `getTableInfos()` 就会返回那些实体，进而尝试用代理 `DataSource` 连库（`getConnection()` 返回 null）而抛异常。

本测试之所以仍能通过：默认 `fail-fast=false`，读库失败只被转成 `READ_FAILURE` issue 并记 error 日志，不抛异常。

**不要**为了让日志干净而在这些测试里设 `fail-fast=true` —— 那会让测试结果依赖执行顺序。若确实需要隔离，在每个测试上显式加 `mp.schema-validate.enabled=false`（除了那个专门验证启停的测试）。

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaValidateAutoConfigurationTest`
Expected: 编译失败，`cannot find symbol: class SchemaValidateAutoConfiguration`

- [ ] **Step 3: 写 SchemaValidateAutoConfiguration**

```java
package io.github.meteor.mpschema.autoconfigure;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import io.github.meteor.mpschema.alert.AlertSender;
import io.github.meteor.mpschema.alert.WeComAlertSender;
import io.github.meteor.mpschema.alert.WeComMessageBuilder;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.metadata.EntityScanner;
import io.github.meteor.mpschema.metadata.ExpectedSchemaBuilder;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SingleDataSourceMetadataSource;
import io.github.meteor.mpschema.metadata.BasePackageResolver;
import io.github.meteor.mpschema.validate.ColumnExistsValidator;
import io.github.meteor.mpschema.validate.ColumnTypeValidator;
import io.github.meteor.mpschema.validate.MySqlTypeMapper;
import io.github.meteor.mpschema.validate.SchemaValidateRunner;
import io.github.meteor.mpschema.validate.SchemaValidator;
import io.github.meteor.mpschema.validate.TableExistsValidator;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

import java.util.List;

/**
 * 自动配置入口。
 *
 * <p>排在 {@code MybatisPlusAutoConfiguration} 之后：本配置的 Bean 需要读取
 * MyBatis-Plus 已注册的 {@code TableInfo}，且校验在
 * {@code SmartInitializingSingleton} 阶段才真正执行 —— 那时 Mapper 已全部初始化。
 */
@AutoConfiguration(after = MybatisPlusAutoConfiguration.class)
@EnableConfigurationProperties(MpSchemaValidateProperties.class)
@ConditionalOnClass(TableInfoHelper.class)
public class SchemaValidateAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ExpectedSchemaBuilder expectedSchemaBuilder() {
        return new ExpectedSchemaBuilder();
    }

    @Bean
    @ConditionalOnMissingBean
    public MySqlTypeMapper mySqlTypeMapper() {
        return new MySqlTypeMapper();
    }

    @Bean
    @ConditionalOnMissingBean
    public DatabaseSchemaReader databaseSchemaReader() {
        return new DatabaseSchemaReader();
    }

    @Bean
    @ConditionalOnMissingBean
    public EntityScanner entityScanner(MpSchemaValidateProperties properties,
                                       ListableBeanFactory beanFactory) {
        List<String> packages = BasePackageResolver.resolve(properties.getBasePackages(), beanFactory);
        return new EntityScanner(packages, properties.getExcludeTables());
    }

    @Bean
    @ConditionalOnMissingBean
    public SchemaMetadataSource schemaMetadataSource(MpSchemaValidateProperties properties,
                                                     EntityScanner entityScanner) {
        // 只读 MyBatis-Plus 的注册表；不调用 initTableInfo 补齐，避免污染全局缓存
        return new SingleDataSourceMetadataSource(
                TableInfoHelper::getTableInfos, entityScanner, properties.getExcludeTables(), "default");
    }

    @Bean
    @ConditionalOnMissingBean
    public TableExistsValidator tableExistsValidator() {
        return new TableExistsValidator();
    }

    @Bean
    @ConditionalOnMissingBean
    public ColumnExistsValidator columnExistsValidator() {
        return new ColumnExistsValidator();
    }

    @Bean
    @ConditionalOnMissingBean
    public ColumnTypeValidator columnTypeValidator(MpSchemaValidateProperties properties,
                                                   MySqlTypeMapper typeMapper) {
        return new ColumnTypeValidator(properties, typeMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "mp.schema-validate", name = "enabled", havingValue = "true", matchIfMissing = true)
    public SchemaValidateRunner schemaValidateRunner(MpSchemaValidateProperties properties,
                                                     SchemaMetadataSource metadataSource,
                                                     DatabaseSchemaReader schemaReader,
                                                     List<SchemaValidator> validators,
                                                     List<AlertSender> alertSenders,
                                                     ExpectedSchemaBuilder expectedSchemaBuilder) {
        return new SchemaValidateRunner(
                properties,
                metadataSource,
                schemaReader,
                validators,
                alertSenders,
                unit -> expectedSchemaBuilder.build(unit.name(), unit.tables(), unit.skippedEntities()));
    }

    /** 企业微信预警。单独成配置类，改 alert.type 不会影响校验器注册。 */
    @AutoConfiguration
    @ConditionalOnClass(RestClient.class)
    @ConditionalOnProperty(prefix = "mp.schema-validate.alert", name = "type", havingValue = "wecom",
            matchIfMissing = true)
    public static class WeComAlertConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public WeComMessageBuilder weComMessageBuilder() {
            return new WeComMessageBuilder();
        }

        @Bean
        @ConditionalOnMissingBean(WeComAlertSender.class)
        public WeComAlertSender weComAlertSender(MpSchemaValidateProperties properties,
                                                 WeComMessageBuilder messageBuilder) {
            return new WeComAlertSender(properties, messageBuilder);
        }
    }
}
```

- [ ] **Step 4: 写 AutoConfiguration.imports**

`mp-schema-validate-starter/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`：

```
io.github.meteor.mpschema.autoconfigure.SchemaValidateAutoConfiguration
```

> 嵌套的 `WeComAlertConfiguration` 是 `SchemaValidateAutoConfiguration` 的内部类，随外部类一起被处理，**不需要**单独写进 imports 文件（写了反而会被注册两次）。

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn -q -pl mp-schema-validate-starter test -Dtest=SchemaValidateAutoConfigurationTest`
Expected: PASS，7 个测试全绿

- [ ] **Step 6: 跑全量单测**

Run: `mvn -q -pl mp-schema-validate-starter test`
Expected: 全部 PASS

- [ ] **Step 7: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "feat: 自动配置与 AutoConfiguration.imports 注册"
```

---

## Task 17: 集成测试 —— fail-fast 阻断启动（实证 spec §8.1）

**Files:**
- Create: `mp-schema-validate-starter/src/test/java/io/github/meteor/mpschema/it/SchemaValidateFailFastIT.java`

**这是全计划最重要的一条测试。** spec §8.1 把「异常能否真正阻断启动」列为必须实证的风险点。本测试用**真实 `SpringApplication.run()`**（非 `@SpringBootTest`）验证，因为它要断言的正是「run() 本身抛出」。

**无需数据库**：测试用自定义 `SchemaMetadataSource` 与 `DatabaseSchemaReader` Bean 顶替数据库访问，期望侧走**真实的** `ExpectedSchemaBuilder` + 真实 `TableInfo`（用 `TableInfoFixtures` 构造），只把「读库」这一步换掉。这样既不需要数据库，又覆盖了从 TableInfo 到 issue 的完整链路。

- [ ] **Step 1: 写测试**

```java
package io.github.meteor.mpschema.it;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.github.meteor.mpschema.autoconfigure.SchemaValidateAutoConfiguration;
import io.github.meteor.mpschema.config.MpSchemaValidateProperties;
import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.issue.SchemaValidateException;
import io.github.meteor.mpschema.metadata.SchemaMetadataSource;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import io.github.meteor.mpschema.metadata.TableInfoFixtures;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 实证：fail-fast=true 时，SmartInitializingSingleton 抛出的异常会传出
 * SpringApplication.run()，进程无法完成启动。
 *
 * <p>刻意不使用 @SpringBootTest —— 需要观察的就是 run() 本身的抛出行为。
 *
 * <p>两个独立的应用配置，不用继承：@Configuration 子类覆写父类 @Bean 方法会导致
 * 同名 BeanDefinition 冲突（Spring Boot 默认禁止 Bean 覆盖）。
 */
@Tag("integration")
class SchemaValidateFailFastIT {

    private static final DataSource DUMMY_DATASOURCE = (DataSource) Proxy.newProxyInstance(
            SchemaValidateFailFastIT.class.getClassLoader(),
            new Class<?>[]{DataSource.class},
            (p, m, a) -> null);

    /** 实体映射 t_order，但 reader 返回「库中什么表都没有」 → 表不存在。 */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SchemaValidateAutoConfiguration.class)
    static class SchemaMismatchApp {

        @Bean
        SchemaMetadataSource metadataSource() {
            return () -> List.of(new SchemaUnit("default", DUMMY_DATASOURCE,
                    List.of(TableInfoFixtures.tableInfo(Order.class)), List.of()));
        }

        @Bean
        DatabaseSchemaReader schemaReader() {
            return new DatabaseSchemaReader() {
                @Override
                public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                    return new ActualSchema(datasourceName, Map.of());
                }
            };
        }
    }

    /** 同上，但 reader 返回 t_order 且含 id 列 → 校验通过。 */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SchemaValidateAutoConfiguration.class)
    static class SchemaMatchingApp {

        @Bean
        SchemaMetadataSource metadataSource() {
            return () -> List.of(new SchemaUnit("default", DUMMY_DATASOURCE,
                    List.of(TableInfoFixtures.tableInfo(Order.class)), List.of()));
        }

        @Bean
        DatabaseSchemaReader schemaReader() {
            return new DatabaseSchemaReader() {
                @Override
                public ActualSchema read(String datasourceName, DataSource dataSource, List<TableKey> keys) {
                    TableKey key = TableKey.parse("t_order");
                    return new ActualSchema(datasourceName, Map.of(key, new ActualTable(key,
                            List.of(new ActualColumn("id", "bigint")))));
                }
            };
        }
    }

    /** 被校验的实体，映射到 t_order，只用一个主键列，便于构造「一致/不一致」两种实际结构。 */
    @com.baomidou.mybatisplus.annotation.TableName("t_order")
    static class Order {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
    }

    private static SpringApplicationBuilder app(Class<?> source, boolean failFast) {
        return new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .properties(
                        "mp.schema-validate.enabled=true",
                        "mp.schema-validate.fail-fast=" + failFast,
                        // 指向不存在的包：让 EntityScanner 扫不到任何东西。
                        // 本测试的 metadataSource 是自定义 Bean，不走扫描，
                        // 但默认 base-packages 会退回 @SpringBootApplication 所在包，
                        // 可能把测试类的内部类 Order 当成 mapper-less 实体而干扰断言。
                        "mp.schema-validate.base-packages[0]=io.github.meteor.mpschema.it.nonexistent",
                        "mp.schema-validate.alert.enabled=false",
                        "spring.main.banner-mode=off");
    }

    @Test
    void failFastTrueAbortsStartupWithSchemaValidateException() {
        assertThatThrownBy(() -> app(SchemaMismatchApp.class, true).run())
                .isInstanceOf(SchemaValidateException.class)
                .hasMessageContaining("t_order");
    }

    @Test
    void failFastFalseStartsNormally() {
        assertThatCode(() -> {
            try (var context = app(SchemaMismatchApp.class, false).run()) {
                assertThat(context.isActive()).isTrue();
                assertThat(context.getBean(MpSchemaValidateProperties.class).isFailFast()).isFalse();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void consistentSchemaStartsNormally() {
        assertThatCode(() -> {
            try (var context = app(SchemaMatchingApp.class, true).run()) {
                assertThat(context.isActive()).isTrue();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void disabledValidationNeverBlocksEvenWithFailFast() {
        assertThatCode(() -> {
            try (var context = new SpringApplicationBuilder(SchemaMismatchApp.class)
                    .web(WebApplicationType.NONE)
                    .properties(
                            "mp.schema-validate.enabled=false",
                            "mp.schema-validate.fail-fast=true",
                            "spring.main.banner-mode=off")
                    .run()) {
                assertThat(context.isActive()).isTrue();
            }
        }).doesNotThrowAnyException();
    }
}
```

**注意**：`app(...)` 把 `base-packages` 指向一个不存在的包，使 `EntityScanner` 扫不到任何东西 —— 本测试的 `metadataSource` 是自定义 Bean，不依赖扫描，但默认 `base-packages` 会退回当前包，可能把测试类的内部类 `Order` 当成 mapper-less 实体而干扰日志断言。`Order` 是通过 `TableInfoFixtures.tableInfo(...)` 直接注册进 MP 全局缓存的，故 `TableInfoHelper.getTableInfos()` 能读到它（`metadataSource` 覆写后其实不用，但保持一致便于理解）。

- [ ] **Step 2: 运行测试**

Run: `mvn -q -pl mp-schema-validate-starter test -Pintegration -Dtest=SchemaValidateFailFastIT`
Expected: PASS，4 个测试全绿

> 若 `failFastTrueAbortsStartupWithSchemaValidateException` 失败并报告实际异常是别的类型或包装形式，**以实测结果为准调整断言**，并在该测试的注释中记录观察到的真实类型。这条测试的目的就是记录真相，不是让代码迁就断言。
>
> 若因同一 JVM 内多次 `TableInfoHelper.initTableInfo` 注册同名表名 → 不同实体类而互相干扰，把两个 App 的内部类 `Order` 换成两个不同 `@TableName`（`t_order_a` / `t_order_b`），reader 与断言同步改名。

- [ ] **Step 3: 确认默认构建会跳过它**

Run: `mvn -q -pl mp-schema-validate-starter test`
Expected: PASS，且 `SchemaValidateFailFastIT` **未**执行（被 `excludedGroups=integration` 排除）

- [ ] **Step 4: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "test: 实证 fail-fast 阻断启动，含通过/失败/禁用三条路径"
```

---

## Task 18: 真 MySQL 集成测试（默认跳过）

**Files:**
- Create: `mp-schema-validate-starter/src/test/java/io/github/meteor/mpschema/it/MySqlSchemaReaderIT.java`
- Create: `mp-schema-validate-starter/src/test/java/io/github/meteor/mpschema/it/MetadataSourceChainIT.java`

**前置条件**：本地 MySQL 可连，账号 `root`/`root`（可用环境变量 `IT_MYSQL_URL` / `IT_MYSQL_USER` / `IT_MYSQL_PASSWORD` 覆盖）。库 `mp_schema_it` **由测试自己创建**，因此连库前先连到不带库名的 URL。若 MySQL 不可用，**跳过本任务并在 PR 中注明未执行** —— 不要伪造通过结论。

本任务包含两个测试类：`MySqlSchemaReaderIT` 验证 `information_schema` 读取（对应 spec §8.3 的方言词汇表），`MetadataSourceChainIT` 验证 spec §8.2 的关键假设 —— 「真实 Spring 上下文 + 真实 MyBatis-Plus 下，`TableInfo → Configuration → Environment → DataSource` 链路确实指向应用的数据源」。后者是数据源感知架构的地基，**必须实证**。

- [ ] **Step 1: 写测试**

```java
package io.github.meteor.mpschema.it;

import io.github.meteor.mpschema.db.ActualColumn;
import io.github.meteor.mpschema.db.ActualSchema;
import io.github.meteor.mpschema.db.ActualTable;
import io.github.meteor.mpschema.db.DatabaseSchemaReader;
import io.github.meteor.mpschema.metadata.TableKey;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 真 MySQL 集成测试。默认跳过：
 * <pre>mvn -pl mp-schema-validate-starter test -Pintegration</pre>
 *
 * <p>H2 不能替代：H2 的 information_schema.COLUMNS 没有 COLUMN_TYPE，
 * 且 DATA_TYPE 返回 character varying / numeric / timestamp 而非
 * varchar / decimal / datetime，会掩盖真实差异（已实测）。
 */
@Tag("integration")
class MySqlSchemaReaderIT {

    private static final String SCHEMA = "mp_schema_it";
    private static final String SERVER_URL = env("IT_MYSQL_URL",
            "jdbc:mysql://localhost:3306/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&allowMultiQueries=true");
    private static final String USER = env("IT_MYSQL_USER", "root");
    private static final String PASSWORD = env("IT_MYSQL_PASSWORD", "root");

    private static DataSource dataSource;
    private static DatabaseSchemaReader reader;

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    @BeforeAll
    static void setUp() throws Exception {
        // 先连到不带库名的 URL，才能建库
        DataSource bootstrap = datasource(SERVER_URL);
        try {
            try (Connection connection = bootstrap.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE IF NOT EXISTS " + SCHEMA);
            }
        } catch (SQLException e) {
            // 无 MySQL 环境：跳过整类测试，而不是失败
            assumeTrue(false, "本地 MySQL 不可用，跳过 MySqlSchemaReaderIT：" + e.getMessage());
            return;
        }

        dataSource = datasource(SERVER_URL.replace("3306/?", "3306/" + SCHEMA + "?"));
        reader = new DatabaseSchemaReader();

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS t_order");
            statement.execute("CREATE TABLE t_order ("
                    + "id BIGINT NOT NULL AUTO_INCREMENT, "
                    + "user_name VARCHAR(64) NOT NULL, "
                    + "amount DECIMAL(10,2) NOT NULL, "
                    + "created_at DATETIME NOT NULL, "
                    + "PRIMARY KEY (id))");
        }
    }

    private static DataSource datasource(String url) {
        return DataSourceBuilder.create()
                .url(url)
                .username(USER)
                .password(PASSWORD)
                .driverClassName("com.mysql.cj.jdbc.Driver")
                .build();
    }

    @AfterAll
    static void tearDown() throws Exception {
        if (dataSource == null) {
            return;
        }
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS t_order");
        }
    }

    @Test
    void readsDataTypesInMySqlVocabulary() throws Exception {
        TableKey key = new TableKey(SCHEMA, "t_order");

        ActualSchema schema = reader.read("it", dataSource, List.of(key));

        assertThat(schema.hasTable(key)).isTrue();
        ActualTable table = schema.table(key);
        assertThat(table.columns()).extracting(ActualColumn::name)
                .containsExactlyInAnyOrder("id", "user_name", "amount", "created_at");
        // MySQL 词汇表，不是 H2 的 character varying / numeric
        assertThat(table.column("id").dataType()).isEqualTo("bigint");
        assertThat(table.column("user_name").dataType()).isEqualTo("varchar");
        assertThat(table.column("amount").dataType()).isEqualTo("decimal");
        assertThat(table.column("created_at").dataType()).isEqualTo("datetime");
    }

    @Test
    void missingTableIsAbsentFromResult() throws Exception {
        TableKey key = new TableKey(SCHEMA, "t_absent");

        ActualSchema schema = reader.read("it", dataSource, List.of(key));

        assertThat(schema.hasTable(key)).isFalse();
    }

    @Test
    void unqualifiedTableKeyResolvesAgainstConnectionDatabase() throws Exception {
        ActualSchema schema = reader.read("it", dataSource, List.of(new TableKey(null, "t_order")));

        assertThat(schema.hasTable(new TableKey(SCHEMA, "t_order")))
                .as("URL 已指定库 " + SCHEMA + "，DATABASE() 应返回它")
                .isTrue();
    }
}
```

- [ ] **Step 2: 运行测试（需本地 MySQL）**

Run: `mvn -q -pl mp-schema-validate-starter test -Pintegration -Dtest=MySqlSchemaReaderIT`
Expected: PASS，3 个测试全绿

> 无 MySQL 环境时：`assumeTrue(false, ...)` 会把整类标记为 skipped（不是 failed）。在 PR 描述中写明「MySqlSchemaReaderIT 被跳过，原因：本地无 MySQL」。

- [ ] **Step 3: 写 MetadataSourceChainIT —— 实证数据源归属链路**

`MetadataSourceChainIT.java`：

```java
package io.github.meteor.mpschema.it;

import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.github.meteor.mpschema.metadata.EntityScanner;
import io.github.meteor.mpschema.metadata.SchemaUnit;
import io.github.meteor.mpschema.metadata.SingleDataSourceMetadataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实证 spec §8.2：真实 Spring 上下文 + 真实 MyBatis-Plus 下，
 * {@code TableInfo → Configuration → Environment → DataSource} 链路
 * 确实指向应用配置的数据源。
 *
 * <p>这是「数据源感知」架构的地基：若链路断裂，多数据源分组与单数据源读取都会失效。
 */
@Tag("integration")
class MetadataSourceChainIT {

    @com.baomidou.mybatisplus.annotation.TableName("t_chain")
    static class ChainEntity {
        @com.baomidou.mybatisplus.annotation.TableId("id")
        private Long id;
    }

    static class ChainMapper implements com.baomidou.mybatisplus.core.mapper.BaseMapper<ChainEntity> {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @org.mybatis.spring.annotation.MapperScan(basePackageClasses = ChainMapper.class)
    static class ChainApp {

        @Bean
        DataSource dataSource() {
            // 真实可用的内存库，确保 MyBatis-Plus 正常初始化 SqlSessionFactory
            return org.springframework.boot.jdbc.DataSourceBuilder.create()
                    .url("jdbc:h2:mem:chain;MODE=MySQL;DB_CLOSE_DELAY=-1")
                    .username("sa")
                    .password("")
                    .driverClassName("org.h2.Driver")
                    .build();
        }
    }

    @Test
    void tableInfoResolvesToApplicationDataSource() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ChainApp.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off")
                .run()) {

            DataSource appDataSource = context.getBean(DataSource.class);

            TableInfo info = com.baomidou.mybatisplus.core.metadata.TableInfoHelper
                    .getTableInfo(ChainEntity.class);
            assertThat(info).as("MapperScan 应已注册 ChainEntity 的 TableInfo").isNotNull();

            assertThat(info.getConfiguration()).as("TableInfo 应能取到 Configuration").isNotNull();
            assertThat(info.getConfiguration().getEnvironment()).isNotNull();
            DataSource resolved = info.getConfiguration().getEnvironment().getDataSource();
            assertThat(resolved).as("链路应指向应用的数据源").isNotNull();

            // 用 SingleDataSourceMetadataSource 走一遍真实分组
            SingleDataSourceMetadataSource source = new SingleDataSourceMetadataSource(
                    com.baomidou.mybatisplus.core.metadata.TableInfoHelper::getTableInfos,
                    new EntityScanner(List.of(), List.of()),
                    List.of(),
                    "default");

            List<SchemaUnit> units = source.load();
            assertThat(units).isNotEmpty();
            assertThat(units.get(0).dataSource())
                    .as("分组出的数据源应与应用数据源是同一实例")
                    .isSameAs(resolved);
            assertThat(units.get(0).tables())
                    .extracting(TableInfo::getTableName)
                    .contains("t_chain");
        }
    }
}
```

> 若 `resolved` 与 `appDataSource` 不是同一实例（例如被 `@Primary` 包装器或延迟代理替换），**不要改断言迁就**；这正说明 spec §3.1 的假设在生产环境不成立，需要改为按 DataSource 的 `equals`/连接 URL 分组。把观察结果记录下来并回到设计讨论。

- [ ] **Step 4: 运行两个测试类（需本地 MySQL 与 H2）**

Run: `mvn -q -pl mp-schema-validate-starter test -Pintegration -Dtest='MySqlSchemaReaderIT,MetadataSourceChainIT'`
Expected: PASS。`MySqlSchemaReaderIT` 3 项全绿；`MetadataSourceChainIT` 1 项全绿。MySQL 不可用时前者被 `assumeTrue` 标记为 skipped。

- [ ] **Step 5: Commit**

```bash
git add mp-schema-validate-starter/src
git commit -m "test: 真 MySQL 读取 + 数据源归属链路实证"
```

---

## Task 19: Demo 应用

**Files:**
- Create: `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/DemoApplication.java`
- Create: `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/entity/Order.java`
- Create: `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/entity/User.java`
- Create: `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/mapper/OrderMapper.java`
- Create: `mp-schema-validate-demo/src/main/java/io/github/meteor/mpschemademo/mapper/UserMapper.java`
- Create: `mp-schema-validate-demo/src/main/resources/application.yml`
- Create: `mp-schema-validate-demo/src/main/resources/application-pass.yml`
- Create: `mp-schema-validate-demo/src/main/resources/application-fail.yml`
- Create: `mp-schema-validate-demo/src/main/resources/schema.sql`
- Create: `mp-schema-validate-demo/src/main/resources/schema-pass.sql`
- Create: `mp-schema-validate-demo/src/main/resources/demo-README.md`
- Modify: `mp-schema-validate-demo/pom.xml` （Step 8 加回 `spring-boot-maven-plugin` + `repackage`）

- [ ] **Step 1: 写 demo 主类**

`DemoApplication.java`：

```java
package io.github.meteor.mpschemademo;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("io.github.meteor.mpschemademo.mapper")
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}
```

- [ ] **Step 2: 写实体**

`entity/Order.java`（注意 `createTime` 与库中 `create_time` 通过 `@TableField` 显式指定，故意让 `coupon_code` 在库中缺失）：

```java
package io.github.meteor.mpschemademo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 演示实体：coupon_code 在 schema.sql 中故意缺失，用于触发「字段缺失」问题。 */
@TableName("t_order")
public class Order {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    /** 库中为 varchar(32)，实体声明为数值 → 触发「类型不匹配」 */
    @TableField("amount")
    private BigDecimal amount;

    @TableField("coupon_code")
    private String couponCode;

    @TableField("create_time")
    private LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public void setCouponCode(String couponCode) {
        this.couponCode = couponCode;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
```

`entity/User.java`：

```java
package io.github.meteor.mpschemademo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 演示实体：结构与库中一致，用于对照「通过」的实体。 */
@TableName("t_user")
public class User {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("user_name")
    private String userName;

    @TableField("create_time")
    private java.time.LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public java.time.LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(java.time.LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
```

- [ ] **Step 3: 写 Mapper**

`mapper/OrderMapper.java`：

```java
package io.github.meteor.mpschemademo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.meteor.mpschemademo.entity.Order;

public interface OrderMapper extends BaseMapper<Order> {
}
```

`mapper/UserMapper.java`：

```java
package io.github.meteor.mpschemademo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.meteor.mpschemademo.entity.User;

public interface UserMapper extends BaseMapper<User> {
}
```

- [ ] **Step 4: 写 schema.sql —— 故意与实体不一致**

```sql
-- Demo 用表结构。刻意与实体不一致，用于演示三类问题：
--   1) t_ghost 表在实体中存在但库里没有        → 表不存在
--   2) t_order.coupon_code 列缺失              → 字段缺失
--   3) t_order.amount 为 varchar 而非数值      → 类型不匹配

DROP TABLE IF EXISTS t_order;
CREATE TABLE t_order (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    amount      VARCHAR(32)  NOT NULL,   -- 与实体 BigDecimal 不匹配
    create_time DATETIME     NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_user;
CREATE TABLE t_user (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_name   VARCHAR(64) NOT NULL,
    create_time DATETIME    NOT NULL,
    PRIMARY KEY (id)
);

-- 故意不建 t_ghost
```

`schema-pass.sql`（与实体完全一致，供 `pass` profile 使用）：

```sql
-- 与实体完全一致的表结构，用于演示「校验通过」。
DROP TABLE IF EXISTS t_order;
CREATE TABLE t_order (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    user_id     BIGINT         NOT NULL,
    amount      DECIMAL(10,2)  NOT NULL,
    coupon_code VARCHAR(32)    NULL,
    create_time DATETIME       NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_user;
CREATE TABLE t_user (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_name   VARCHAR(64) NOT NULL,
    create_time DATETIME    NOT NULL,
    PRIMARY KEY (id)
);

DROP TABLE IF EXISTS t_ghost;
CREATE TABLE t_ghost (
    id BIGINT NOT NULL AUTO_INCREMENT,
    PRIMARY KEY (id)
);
```

- [ ] **Step 5: 写 GhostEntity 触发「表不存在」**

`entity/GhostEntity.java`：

```java
package io.github.meteor.mpschemademo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 演示实体：库中不存在 t_ghost 表 → 触发「表不存在」。 */
@TableName("t_ghost")
public class GhostEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
```

`mapper/GhostEntityMapper.java`：

```java
package io.github.meteor.mpschemademo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.meteor.mpschemademo.entity.GhostEntity;

public interface GhostEntityMapper extends BaseMapper<GhostEntity> {
}
```

- [ ] **Step 6: 写三个 profile 配置**

`application.yml`：

```yaml
server:
  port: 18080

spring:
  application:
    name: mp-schema-validate-demo
  datasource:
    url: jdbc:mysql://localhost:3306/mp_schema_demo?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&allowMultiQueries=true
    username: root
    password: root
    driver-class-name: com.mysql.cj.jdbc.Driver
  sql:
    init:
      mode: always
      schema-locations: classpath:schema.sql
      continue-on-error: true

mybatis-plus:
  configuration:
    map-underscore-to-camel-case: true

mp:
  schema-validate:
    enabled: true
    fail-fast: false
    mode: loose
    alert:
      enabled: false
      type: wecom
      wecom:
        # 留空占位；填入真实 webhook 后把 alert.enabled 改为 true 即可收到预警
        webhook-url: ""
        mentioned-mobile: []
        max-bytes-per-message: 2048
```

`application-pass.yml`（改用与实体一致的 DDL）：

```yaml
spring:
  sql:
    init:
      schema-locations: classpath:schema-pass.sql

mp:
  schema-validate:
    fail-fast: true
```

`application-fail.yml`（不一致 + 阻断启动）：

```yaml
mp:
  schema-validate:
    fail-fast: true
```

- [ ] **Step 7: 写 demo 说明**

`mp-schema-validate-demo/src/main/resources/demo-README.md`：

```markdown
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
```

- [ ] **Step 8: 加回 spring-boot-maven-plugin 并验证产出可执行 fat jar**

Task 0 刻意没在 demo pom 里声明 `spring-boot-maven-plugin`（那时还没 main class，`repackage` 会失败）。现在 `DemoApplication` 已存在，把插件加进 demo pom 的 `<build>`：

```xml
    <build>
        <pluginManagement>
            <plugins>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>3.14.1</version>
                    <configuration>
                        <release>${java.version}</release>
                        <parameters>true</parameters>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-jar-plugin</artifactId>
                    <version>3.4.2</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-resources-plugin</artifactId>
                    <version>3.3.1</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-install-plugin</artifactId>
                    <version>3.1.4</version>
                </plugin>
                <!--
                  BOM 提供 spring-boot-maven-plugin 的版本，但【不会】自动绑定 repackage goal
                  ——那是 spring-boot-starter-parent 独有的 pluginManagement 配置。
                  实测：不写 executions 时产物是普通 jar（无 BOOT-INF），不能 java -jar 运行。
                -->
                <plugin>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-maven-plugin</artifactId>
                    <version>${spring-boot.version}</version>
                    <executions>
                        <execution>
                            <goals>
                                <goal>repackage</goal>
                            </goals>
                        </execution>
                    </executions>
                </plugin>
            </plugins>
        </pluginManagement>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

然后验证：

Run: `mvn -q -DskipTests package`

Expected: BUILD SUCCESS。且 demo 的产物是**可执行 fat jar**：

```bash
unzip -l mp-schema-validate-demo/target/mp-schema-validate-demo-1.0.0-SNAPSHOT.jar | grep -c BOOT-INF
```

Expected: 计数 > 0（说明 `repackage` 已执行）。若为 0，检查 `<executions>` 是否漏了。

- [ ] **Step 9: Commit**

```bash
git add mp-schema-validate-demo
git commit -m "feat: demo 应用演示通过/预警/阻断三种行为"
```

---

## Task 20: README 与收尾

**Files:**
- Create: `README.md`

- [ ] **Step 1: 写 README**

`README.md`：

```markdown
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
```

- [ ] **Step 2: 全量构建与测试**

Run: `mvn -q clean install`
Expected: BUILD SUCCESS，starter 的全部单测通过，集成测试被跳过

- [ ] **Step 3: Commit**

```bash
git add README.md
git commit -m "docs: 新增 README"
```

---

## 完成标准

计划执行的验收条件，逐条核对：

1. `mvn clean install` 成功，starter 单测全绿
2. **starter 目录可整目录拷到本仓库外独立构建**（Task 0 Step 7）—— 用户明确要求
3. `mvn -pl mp-schema-validate-starter test -Pintegration` 成功，`SchemaValidateFailFastIT` 4 项全绿（**必须核对 `Tests run` 不为 0** —— 见 Task 0 的 Surefire 陷阱）
4. `MySqlSchemaReaderIT` 有真 MySQL 时通过；无则明确记录未执行（skip 而非 fail）
5. `MetadataSourceChainIT` 通过（数据源归属链路实证）
6. demo 产物是含 `BOOT-INF` 的可执行 fat jar，三种行为均实测符合预期
7. README 描述与实际行为一致，无残留 TBD

## 已知风险与未决事项

| 事项 | 状态 | 处理 |
|---|---|---|
| 企业微信 markdown 正文的精确字节上限 | **未验证**（需真机） | 默认取保守值 2048；真机验证后调整 `max-bytes-per-message` 默认值 |
| `@AutoConfiguration(after = MybatisPlusAutoConfiguration.class)` 在多模块宿主下是否总能排在后面 | 单测覆盖了独立上下文；未在真实多模块应用验证 | 若发现排序问题，改为在校验器 Bean 上注入 `SqlSessionFactory` 强制依赖 |
| `EntityScanner` 对 mapper-less 实体的识别依赖 `Class.forName` | 单元测试覆盖 | 类加载失败时静默跳过（返回 null），可能漏报；如需可见，改为 warn 日志 |
| `SchemaValidateAutoConfigurationTest` 会真实触发 `SchemaValidateRunner`，而 `TableInfoHelper` 缓存是进程级 static | 已在 Task 16 注明 | 依赖 `fail-fast=false` 使读库失败不抛异常；**不要**在这些测试里开 fail-fast，否则结果依赖执行顺序 |
| 多数据源 | 一期不做 | 接口 `SchemaMetadataSource` 已预留；二期新增实现类即可 |
| 两个子模块的 pom 各自重复 `spring-boot.version` / `mybatis-plus.version` 属性 | 有意的代价 | 换取「整目录拷走即可构建」。若将来并入统一 BOM 管理，可在那时收敛 |




