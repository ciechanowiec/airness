package org.sample;

import lombok.SneakyThrows;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Names the public endpoints and preserves Spring's error responses.
 */
@Configuration(proxyBeanMethods = false)
public final class Security {

    /**
     * Builds the chain every request is decided by.
     *
     * @param http the chain under construction
     * @return the built chain
     */
    @Bean
    @SneakyThrows
    SecurityFilterChain chain(HttpSecurity http) {
        return http.authorizeHttpRequests(
            registry -> registry
                .requestMatchers("/parameters", "/repeated", "/ignored", "/named", "/failure", "/error").permitAll()
                .anyRequest().authenticated()
        ).build();
    }
}
