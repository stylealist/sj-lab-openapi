package com.example.openapi.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 데이터 원천 호출 설정.
 *
 * <p>원천은 하나가 아니다 — 지도 데이터는 {@code mapservice-rest}, 부동산 실거래는
 * {@code sj-lab-estate} 가 가지고 있다(2026-12-08). 카탈로그 항목의 {@code upstreamService}
 * 가 어느 쪽인지 정하고, 적지 않으면 지도({@code map})다. **공개 API 가 DB 를 직접 읽지
 * 않는다는 규칙은 그대로다** — 어느 쪽이든 그 서비스를 불러 중계한다.
 *
 * <p>기본값은 Eureka 서비스 이름(<code>http://MAPSERVICE-REST</code>)이라 클라이언트 로드밸런서가 필요하지만,
 * 설정으로 실제 주소(예: <code>http://localhost:8100</code>)를 넣을 수도 있다. 로드밸런서가 붙은
 * RestTemplate 은 호스트를 서비스 이름으로 해석하므로 실제 주소에서는 쓸 수 없어, 두 개를 만들어 두고
 * {@link UpstreamProperties#isServiceName()} 결과로 고른다.
 */
@Configuration
public class UpstreamConfig {

    @Bean
    @ConfigurationProperties(prefix = "openapi.upstream")
    public UpstreamProperties upstreamProperties() {
        return new UpstreamProperties();
    }

    /** 서비스 이름(lb) 호출용 */
    @Bean
    @LoadBalanced
    public RestTemplate loadBalancedUpstreamRestTemplate(RestTemplateBuilder builder, UpstreamProperties properties) {
        return build(builder, properties);
    }

    /** 실제 주소 호출용 */
    @Bean
    public RestTemplate directUpstreamRestTemplate(RestTemplateBuilder builder, UpstreamProperties properties) {
        return build(builder, properties);
    }

    private RestTemplate build(RestTemplateBuilder builder, UpstreamProperties properties) {
        return builder
                .setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                .build();
    }

    public static class UpstreamProperties {
        /** 기본 원천(지도). 카탈로그가 {@code upstreamService} 를 적지 않으면 여기로 간다. */
        private String baseUrl = "http://MAPSERVICE-REST";
        /** 이름 → 주소. 예: {@code estate: http://SJ-LAB-ESTATE} */
        private Map<String, String> services = new LinkedHashMap<>();
        private int connectTimeoutMs = 3000;
        private int readTimeoutMs = 20000;

        /** 호스트가 Eureka 서비스 이름인지(점·포트가 없고 localhost 가 아니면 서비스 이름으로 본다) */
        public boolean isServiceName() {
            return isServiceName(baseUrl);
        }

        public static boolean isServiceName(String url) {
            String host = url.replaceFirst("^https?://", "");
            int slash = host.indexOf('/');
            if (slash >= 0) {
                host = host.substring(0, slash);
            }
            return !host.contains(".") && !host.contains(":") && !"localhost".equalsIgnoreCase(host);
        }

        /**
         * 카탈로그가 적은 원천 이름을 주소로 바꾼다.
         *
         * <p>모르는 이름이면 기본 원천으로 보낸다 — 설정이 빠졌다고 서비스를 못 뜨게 하는 것보다,
         * 그 경로만 원천에서 404 가 나는 쪽이 원인을 찾기 쉽다.
         */
        public String baseUrlFor(String service) {
            if (service == null || service.isBlank() || "map".equalsIgnoreCase(service)) {
                return baseUrl;
            }
            String found = services.get(service);
            return found == null || found.isBlank() ? baseUrl : found;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public Map<String, String> getServices() {
            return services;
        }

        public void setServices(Map<String, String> services) {
            this.services = services == null ? new LinkedHashMap<>() : services;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }
    }
}
