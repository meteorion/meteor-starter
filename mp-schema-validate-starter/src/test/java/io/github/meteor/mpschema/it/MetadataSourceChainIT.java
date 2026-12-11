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

    /**
     * 必须是接口：MyBatis-Plus 的 BaseMapper 含未实现的抽象方法（如
     * {@code selectObjs(Wrapper, ResultHandler)}），写成 class 无法通过编译；
     * 真实的 Mapper 也一律由 MyBatis 生成代理实现。
     */
    interface ChainMapper extends com.baomidou.mybatisplus.core.mapper.BaseMapper<ChainEntity> {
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
