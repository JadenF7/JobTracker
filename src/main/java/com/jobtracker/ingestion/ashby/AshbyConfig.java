package com.jobtracker.ingestion.ashby;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class AshbyConfig {

    @Bean
    RestClient ashbyRestClient(RestClient.Builder builder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(30));

        return builder
                .baseUrl("https://api.ashbyhq.com/posting-api/job-board")
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, "JobTracker/0.1")
                .build();
    }
}
