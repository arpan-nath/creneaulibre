package com.creneaulibre.backend.consent;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ContactHashProperties.class)
public class ContactHashConfig {
}
