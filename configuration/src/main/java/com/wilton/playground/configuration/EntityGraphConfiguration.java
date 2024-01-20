package com.wilton.playground.configuration;

import com.cosium.spring.data.jpa.entity.graph.repository.support.EntityGraphJpaRepositoryFactoryBean;
import com.wilton.playground.PlaygroundApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Enables dynamic entity graphs
 * See <a href="https://github.com/Cosium/spring-data-jpa-entity-graph/issues/63">github repo</a>
 */
@Configuration
@EnableJpaRepositories(
        repositoryFactoryBeanClass = EntityGraphJpaRepositoryFactoryBean.class,
        basePackageClasses = PlaygroundApplication.class
)
public class EntityGraphConfiguration {
}
