package com.spark.user.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
public class LoginSecurityConfig {

    @Bean
    @Order(1)
    @Conditional(LoginJwtVerificationCondition.class)
    SecurityFilterChain loginJwtChain(HttpSecurity http, JwtDecoder loginJwtDecoder) throws Exception {
        LoginAuthenticationEntryPoint entryPoint = new LoginAuthenticationEntryPoint();
        http.securityMatcher(protectedApi());
        stateless(http);
        http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
        http.oauth2ResourceServer(oauth -> oauth
                .authenticationEntryPoint(entryPoint)
                .jwt(jwt -> jwt.decoder(loginJwtDecoder)));
        http.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain openApiChain(HttpSecurity http) throws Exception {
        stateless(http);
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    // 승인된 공개 경로는 이 매처에 넣지 않는다. /api/v1/auth/** 전체를 열지 않기 위해서다.
    private static RequestMatcher protectedApi() {
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        return new OrRequestMatcher(
                paths.matcher(HttpMethod.GET, "/api/v1/users/*"),
                paths.matcher(HttpMethod.PATCH, "/api/v1/users/*"),
                paths.matcher(HttpMethod.DELETE, "/api/v1/users/*"),
                paths.matcher(HttpMethod.GET, "/api/v1/users/*/address"),
                paths.matcher(HttpMethod.POST, "/api/v1/users/*/address"),
                paths.matcher(HttpMethod.GET, "/api/v1/users/*/account"),
                paths.matcher(HttpMethod.POST, "/api/v1/users/*/account"),
                paths.matcher(HttpMethod.GET, "/api/v1/admin/*"),
                paths.matcher(HttpMethod.POST, "/api/v1/auth/social/signup"),
                paths.matcher(HttpMethod.POST, "/api/v1/auth/social/login"),
                paths.matcher(HttpMethod.POST, "/api/v1/auth/password/reset"),
                paths.matcher(HttpMethod.PATCH, "/api/v1/auth/password"));
    }

    private static void stateless(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable);
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.logout(AbstractHttpConfigurer::disable);
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    }
}
