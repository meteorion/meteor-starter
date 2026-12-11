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
