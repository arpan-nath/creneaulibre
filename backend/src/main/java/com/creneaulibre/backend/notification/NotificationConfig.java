package com.creneaulibre.backend.notification;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

@Configuration
class NotificationConfig {

    static final int CORE_POOL_SIZE = 4;
    static final int MAX_POOL_SIZE = 8;
    /** Quelques centaines de patients par annulation ; au-delà, mieux vaut un rejet tracé qu'une mémoire saturée. */
    static final int QUEUE_CAPACITY = 1000;

    /**
     * Webhook si son URL est définie. Sans URL, simple journalisation en dev et en test ; ailleurs, y compris sans
     * profil actif, l'application refuse de démarrer, de même que si l'URL est invalide ou n'est pas en https.
     */
    @Bean
    NotificationSender notificationSender(
            RestClient.Builder builder,
            Environment environment,
            @Value("${app.notifications.webhook-url:}") String webhookUrl,
            @Value("${app.notifications.connect-timeout}") Duration connectTimeout,
            @Value("${app.notifications.read-timeout}") Duration readTimeout) {
        boolean devOrTest = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.equals("dev") || profile.equals("test"));
        if (webhookUrl.isBlank()) {
            if (devOrTest) {
                return new LogNotificationSender();
            }
            throw new IllegalArgumentException("NOTIFICATION_WEBHOOK_URL doit être définie hors des profils dev et "
                    + "test, avec une URL https://, par exemple : https://notifications.example.com/hook");
        }
        return new WebhookNotificationSender(
                builder, parseWebhookUrl(webhookUrl.strip(), devOrTest), connectTimeout, readTimeout);
    }

    /** Les messages d'erreur ne citent pas la valeur : l'URL d'un webhook est souvent secrète. */
    private static URI parseWebhookUrl(String value, boolean httpAllowed) {
        URI url;
        try {
            url = new URI(value);
        } catch (URISyntaxException e) {
            // Cause volontairement omise : son message contient l'URL.
            throw new IllegalArgumentException("NOTIFICATION_WEBHOOK_URL n'est pas une URL valide");
        }
        boolean https = "https".equalsIgnoreCase(url.getScheme());
        boolean http = "http".equalsIgnoreCase(url.getScheme());
        if (!https && !(http && httpAllowed)) {
            throw new IllegalArgumentException("NOTIFICATION_WEBHOOK_URL doit commencer par "
                    + (httpAllowed ? "http:// ou https://" : "https:// hors des profils dev et test"));
        }
        if (url.getHost() == null || url.getHost().isBlank()) {
            throw new IllegalArgumentException("NOTIFICATION_WEBHOOK_URL doit contenir un nom d'hôte valide");
        }
        return url;
    }

    /**
     * File bornée. Pleine, l'envoi est rejeté par une exception que {@link OfferNotificationListener} journalise ;
     * surtout pas de CallerRunsPolicy, qui exécuterait l'envoi dans le fil de la requête.
     *
     * <p>Spring initialise l'exécuteur (afterPropertiesSet) ; à l'arrêt, les envois en file ont le temps de partir.
     */
    @Bean
    ThreadPoolTaskExecutor notificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("notification-");
        executor.setCorePoolSize(CORE_POOL_SIZE);
        executor.setMaxPoolSize(MAX_POOL_SIZE);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
