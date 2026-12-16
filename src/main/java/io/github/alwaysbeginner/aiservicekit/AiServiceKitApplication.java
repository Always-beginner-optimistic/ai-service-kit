package io.github.alwaysbeginner.aiservicekit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AiServiceKitApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiServiceKitApplication.class, args);
    }
}
