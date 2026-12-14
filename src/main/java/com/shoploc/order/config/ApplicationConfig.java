package com.shoploc.order.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Beans shared by the services: the clock (replaced by a fixed clock in the tests) and the shoploc.* settings. */
@Configuration
@EnableConfigurationProperties(ShoplocProperties.class)
public class ApplicationConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
