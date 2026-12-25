package com.creneaulibre.backend.notification;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

@Configuration
class NotificationConfig {

    /** Webhook si son URL est définie, sinon simple journalisation. Une URL malformée empêche le démarrage. */
    @Bean
    NotificationSender notificationSender(
            RestClient.Builder builder,
            @Value("${app.notifications.webhook-url}") String webhookUrl,
            @Value("${app.notifications.connect-timeout}") Duration connectTimeout,
            @Value("${app.notifications.read-timeout}") Duration readTimeout) {
        return webhookUrl.isBlank()
                ? new LogNotificationSender()
                : new WebhookNotificationSender(
                        builder, URI.create(webhookUrl.strip()), connectTimeout, readTimeout);
    }

    /** À l'arrêt, laisse aux envois en file le temps de partir. */
    @Bean
    ThreadPoolTaskExecutor notificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("notification-");
        executor.setCorePoolSize(4);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
