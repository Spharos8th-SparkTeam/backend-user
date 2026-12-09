package com.spark.user.auth.google;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class GoogleIdTokenVerifierConfig {

    @Bean
    GoogleIdTokenVerifier googleIdTokenVerifier(GoogleAuthProperties properties) {
        return new GoogleJwksIdTokenVerifier(properties);
    }
}
