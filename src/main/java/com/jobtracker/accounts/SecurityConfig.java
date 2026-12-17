package com.jobtracker.accounts;

import org.springframework.boot.actuate.endpoint.web.WebServerNamespace;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AccessProperties.class)
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, GoogleSignIn googleSignIn, AccessProperties access)
            throws Exception {
        http
                .authorizeHttpRequests(requests -> {
                    if (!access.inviteOnly()) {
                        requests.requestMatchers(HttpMethod.GET, "/").permitAll();
                    }
                    requests
                            .requestMatchers(HttpMethod.GET, "/welcome", "/privacy", "/terms", "/js/**").permitAll()
                            .requestMatchers(EndpointRequest.toAdditionalPaths(WebServerNamespace.SERVER, HealthEndpoint.class))
                            .permitAll()
                            .requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll()
                            .requestMatchers("/error", "/unsubscribe", "/unsubscribe/all").permitAll()
                            .anyRequest().authenticated();
                })
                .csrf(csrf -> csrf.ignoringRequestMatchers("/unsubscribe", "/unsubscribe/all"))
                .oauth2Login(login -> login
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(googleSignIn))
                        .failureHandler(new SignInFailureHandler()))
                .logout(logout -> logout.logoutSuccessUrl(access.inviteOnly() ? "/welcome?signedOut" : "/"));
        if (access.inviteOnly()) {
            http.exceptionHandling(exceptions -> exceptions
                    .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/welcome")));
        }
        return http.build();
    }
}
