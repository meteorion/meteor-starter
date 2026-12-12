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
     *
     * <p>空白项会被丢弃：Spring 的扫描器把空串当成「类路径根」，会把整个 classpath
     * 都纳入候选；只写了空白的配置等同于没配。
     */
    public static List<String> resolve(List<String> configured, ListableBeanFactory beanFactory) {
        List<String> explicit = configured == null ? List.of() : configured.stream()
                .filter(pkg -> pkg != null && !pkg.isBlank())
                .map(String::trim)
                .toList();
        if (!explicit.isEmpty()) {
            return List.copyOf(explicit);
        }
        if (beanFactory == null || !AutoConfigurationPackages.has(beanFactory)) {
            return List.of();
        }
        return List.copyOf(AutoConfigurationPackages.get(beanFactory));
    }
}
