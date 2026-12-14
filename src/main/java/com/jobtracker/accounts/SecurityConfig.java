package com.jobtracker.accounts;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, GoogleSignIn googleSignIn) throws Exception {
        http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/", "/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers("/error", "/unsubscribe", "/unsubscribe/all").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers("/unsubscribe", "/unsubscribe/all"))
                .oauth2Login(login -> login.userInfoEndpoint(userInfo -> userInfo.oidcUserService(googleSignIn)))
                .logout(logout -> logout.logoutSuccessUrl("/"));
        return http.build();
    }
}
