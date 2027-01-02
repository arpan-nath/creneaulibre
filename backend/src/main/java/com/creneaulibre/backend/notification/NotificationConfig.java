package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.ShutdownTimeouts;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties({NotificationProperties.class, RetryProperties.class, OpsAlertProperties.class,
        OptOutInboxProperties.class})
class NotificationConfig {

    private static final Logger log = LoggerFactory.getLogger(NotificationConfig.class);

    static final int CORE_POOL_SIZE = 4;
    static final int MAX_POOL_SIZE = 8;
    /**
     * Quelques centaines de patients par annulation ; au-delà, mieux vaut un rejet tracé qu'une mémoire saturée. The
     * outbox still holds the rejected messages: NotificationRetryJob submits them again.
     */
    static final int QUEUE_CAPACITY = 1000;

    /**
     * SMS par Twilio et courriels par Resend s'ils sont configurés, sinon par le webhook. Sans aucun des deux, simple
     * journalisation en dev et en test ; ailleurs, y compris sans profil actif, l'application refuse de démarrer.
     *
     * <p>Une configuration partielle d'un fournisseur est refusée hors dev et test, même si le webhook couvre le
     * canal ; en dev et en test, le fournisseur est ignoré avec un avertissement. Une URL invalide est refusée partout.
     *
     * <p>Only for {@link ConsentGatedNotificationSender}: injected anywhere else, it would send without any consent.
     */
    @Bean
    NotificationSender notificationSender(
            RestClient.Builder builder, Environment environment, NotificationProperties properties,
            InboundOptOuts optOuts, OpsAlertService alerts,
            @Value("${app.api-public-base-url:}") String apiBaseUrl) {
        boolean devOrTest = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.equals("dev") || profile.equals("test"));
        Supplier<RestClient> client = () ->
                NotificationHttp.client(builder, properties.connectTimeout(), properties.readTimeout());

        NotificationSender fallback = null;
        if (!properties.webhookUrl().isEmpty()) {
            fallback = new WebhookNotificationSender(client.get(),
                    parseUrl("NOTIFICATION_WEBHOOK_URL", properties.webhookUrl(), devOrTest));
        } else if (devOrTest) {
            fallback = new LogNotificationSender();
        } else if (properties.allowLogFallback()) {
            fallback = new LogNotificationSender();
        }

        NotificationSender sms = fallback;
        Twilio twilio = properties.twilio();
        if (!twilio.isAbsent() && isComplete("Twilio", twilio.missingVariables(), devOrTest)) {
            String statusCallback = TwilioStatusCallback.urlFor(apiBaseUrl);
            sms = new TwilioSmsNotificationSender(
                    client.get(), parseUrl("TWILIO_BASE_URL", twilio.baseUrl(), devOrTest), twilio, statusCallback,
                    optOuts, alerts);
        }
        NotificationSender email = fallback;
        Resend resend = properties.resend();
        if (!resend.isAbsent() && isComplete("Resend", resend.missingVariables(), devOrTest)) {
            email = new ResendEmailNotificationSender(
                    client.get(), parseUrl("RESEND_BASE_URL", resend.baseUrl(), devOrTest), resend);
        }

        if (sms == null || email == null) {
            String uncovered = sms != null ? "EMAIL" : email != null ? "SMS" : "SMS, EMAIL";
            throw new IllegalArgumentException("Canaux sans fournisseur : " + uncovered + ". Hors des profils dev et "
                    + "test, NOTIFICATION_WEBHOOK_URL doit être définie avec une URL https://, par exemple "
                    + "https://notifications.example.com/hook ; ou bien Twilio (TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, "
                    + "TWILIO_FROM_NUMBER) pour les SMS et Resend (RESEND_API_KEY, RESEND_FROM_EMAIL) pour les "
                    + "courriels");
        }
        if (!devOrTest && properties.allowLogFallback() && fallback instanceof LogNotificationSender
                && (sms == fallback || email == fallback)) {
            log.warn("NOTIFICATION_ALLOW_LOG_FALLBACK=true : repli temporaire en journalisation seulement. "
                    + "Les notifications des canaux sans fournisseur ne sont pas envoyées, elles sont seulement "
                    + "journalisées. Configurer Twilio, Resend ou NOTIFICATION_WEBHOOK_URL, puis retirer ce drapeau.");
        }
        // Même expéditeur pour les deux canaux (webhook ou journal) : rien à router.
        return sms == email ? sms : new RoutingNotificationSender(sms, email);
    }

    /** Ne cite que des noms de variables, jamais leurs valeurs. */
    private static boolean isComplete(String provider, List<String> missing, boolean devOrTest) {
        if (missing.isEmpty()) {
            return true;
        }
        String problem = "Configuration " + provider + " incomplète, variables manquantes : "
                + String.join(", ", missing);
        if (!devOrTest) {
            throw new IllegalArgumentException(problem);
        }
        log.warn("{}. Fournisseur ignoré", problem);
        return false;
    }

    /** Les messages d'erreur ne citent pas la valeur : l'URL d'un webhook est souvent secrète. */
    private static URI parseUrl(String variable, String value, boolean httpAllowed) {
        URI url;
        try {
            url = new URI(value);
        } catch (URISyntaxException e) {
            // Cause volontairement omise : son message contient l'URL.
            throw new IllegalArgumentException(variable + " n'est pas une URL valide");
        }
        boolean https = "https".equalsIgnoreCase(url.getScheme());
        boolean http = "http".equalsIgnoreCase(url.getScheme());
        if (!https && !(http && httpAllowed)) {
            throw new IllegalArgumentException(variable + " doit commencer par "
                    + (httpAllowed ? "http:// ou https://" : "https:// hors des profils dev et test"));
        }
        if (url.getHost() == null || url.getHost().isBlank()) {
            throw new IllegalArgumentException(variable + " doit contenir un nom d'hôte valide");
        }
        return url;
    }

    /** Only when Twilio sends the SMS: otherwise the reconciliation has nothing to ask. */
    @Bean
    TwilioMessageStatusClient twilioMessageStatusClient(
            RestClient.Builder builder, Environment environment, NotificationProperties properties) {
        boolean devOrTest = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.equals("dev") || profile.equals("test"));
        Twilio twilio = properties.twilio();
        if (twilio.isAbsent() || !twilio.missingVariables().isEmpty()) {
            return null;
        }
        return new TwilioMessageStatusClient(
                NotificationHttp.client(builder, properties.connectTimeout(), properties.readTimeout()),
                parseUrl("TWILIO_BASE_URL", twilio.baseUrl(), devOrTest), twilio);
    }

    @Bean
    RetryBackoff retryBackoff(RetryProperties retry) {
        return new RetryBackoff(retry, () -> ThreadLocalRandom.current().nextDouble());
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
        executor.setAwaitTerminationMillis(ShutdownTimeouts.NOTIFICATIONS.toMillis());
        return executor;
    }
}
