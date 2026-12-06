package com.jobtracker.ingestion.greenhouse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class GreenhouseConfig {

    @Bean
    RestClient greenhouseRestClient(RestClient.Builder builder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));

        return builder
                .baseUrl("https://boards-api.greenhouse.io/v1/boards")
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, "JobTracker/0.1")
                .build();
    }
}
