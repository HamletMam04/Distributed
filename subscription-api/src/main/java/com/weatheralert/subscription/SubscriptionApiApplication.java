package com.weatheralert.subscription;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point. {@code @SpringBootApplication} = {@code @Configuration} + {@code @EnableAutoConfiguration}
 * + {@code @ComponentScan} of this package and its sub-packages (web, service, domain, ...).
 */
@SpringBootApplication
public class SubscriptionApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(SubscriptionApiApplication.class, args);
    }
}
