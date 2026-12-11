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
