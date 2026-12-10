package com.jobtracker.labels;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class LabelsConfig {

    @Bean
    TitleClassifier titleClassifier() {
        return new TitleClassifier();
    }
}
