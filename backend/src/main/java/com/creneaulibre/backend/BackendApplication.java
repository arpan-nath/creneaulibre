package com.creneaulibre.backend;

import com.creneaulibre.backend.config.ApplicationExit;
import com.creneaulibre.backend.config.SystemExit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ApplicationContextInitializer;

@SpringBootApplication
public class BackendApplication {

    public static void main(String[] args) {
        application().run(args);
    }

    /** The real exit is registered here, and not by a configuration: the tests load all the configurations. */
    static SpringApplication application() {
        SpringApplication application = new SpringApplication(BackendApplication.class);
        ApplicationContextInitializer<?> realExit = context ->
                context.getBeanFactory().registerSingleton(ApplicationExit.class.getName(), new SystemExit());
        application.addInitializers(realExit);
        return application;
    }
}
