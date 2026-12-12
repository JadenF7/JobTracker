package com.jobtracker.accounts;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration(proxyBeanMethods = false)
class AccountsWebConfig implements WebMvcConfigurer {

    private final SignedInUserResolver signedInUserResolver;

    AccountsWebConfig(SignedInUserResolver signedInUserResolver) {
        this.signedInUserResolver = signedInUserResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(signedInUserResolver);
    }
}
