package com.creneaulibre.backend.config;

import org.hibernate.cfg.JdbcSettings;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Keeps the log of the slow queries of Hibernate disabled, whatever the properties and the environment variables: it
 * writes the SQL at INFO with its values, which contain patient data.
 */
@Configuration
class SlowQueryLogConfig {

    /** Applied after spring.jpa.properties.*. Explicitly 0: if it is absent, Hibernate reads the old name of the property. */
    @Bean
    HibernatePropertiesCustomizer disablesTheSlowQueryLog() {
        return properties -> properties.put(JdbcSettings.LOG_SLOW_QUERY, 0L);
    }
}
