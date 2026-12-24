package com.example.openapi.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 카탈로그 파일이 깨지면 서비스 전체가 못 뜨므로, 파일 자체를 검증한다. */
class ApiCatalogServiceTests {

    private ApiCatalogService service;

    @BeforeEach
    void setUp() throws IOException {
        service = new ApiCatalogService(new ObjectMapper());
        service.load();
    }

    @Test
    void 카탈로그가_로드되고_엔드포인트가_있다() {
        assertFalse(service.definitions().isEmpty());
        assertFalse(service.catalog().groups().isEmpty());
    }

    @Test
    void 모든_엔드포인트에_필수값이_있고_경로가_겹치지_않는다() {
        Set<String> paths = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (ApiCatalog.ApiDefinition def : service.definitions()) {
            assertTrue(def.path().startsWith("/v1/"), "공개 경로는 /v1/ 로 시작해야 한다: " + def.path());
            // 원천은 지도(mapservice-rest) · 부동산(sj-lab-estate) · AI(fast-api-ai, 2026-12-24) 셋이다.
            // 원천 이름과 경로 접두어가 어긋나면 엉뚱한 서비스를 부르므로 함께 본다.
            String service = def.upstreamServiceOrDefault();
            assertTrue(service.equals("map") || service.equals("estate") || service.equals("fast-api-ai"),
                    "모르는 원천 이름이다: " + service + " (" + def.id() + ")");
            assertTrue(def.upstream().startsWith("/" + service + "/"),
                    "원천 경로는 /" + service + "/ 로 시작해야 한다: " + def.upstream());
            assertEquals("GET", def.method(), "지금은 조회만 연다: " + def.id());
            assertTrue(paths.add(def.path()), "경로가 중복됐다: " + def.path());
            assertTrue(ids.add(def.id()), "id 가 중복됐다: " + def.id());
        }
    }

    @Test
    void 원천_이름마다_주소가_설정돼_있다() throws Exception {
        // 설정에 이름이 빠지면 조용히 지도 서버로 가 404 가 난다(UpstreamProperties.baseUrlFor). 미리 막는다.
        String yml = new String(
                getClass().getResourceAsStream("/application.yml").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        for (ApiCatalog.ApiDefinition def : service.definitions()) {
            String name = def.upstreamServiceOrDefault();
            if (name.equals("map")) {
                continue;
            }
            assertTrue(yml.contains("\n      " + name + ": "),
                    "application.yml 의 openapi.upstream.services 에 " + name + " 주소가 없다 (" + def.id() + ")");
        }
    }

    @Test
    void 경로변수가_있는_정의도_매칭된다() {
        ApiCatalog.ApiDefinition def = service.findByPath("/v1/facilities/abc-123").orElseThrow();
        assertEquals("facility-detail", def.id());
        assertEquals("abc-123", service.extractPathVariables(def, "/v1/facilities/abc-123").get("totalId"));
    }

    @Test
    void 글자가_박힌_경로가_경로변수보다_먼저다() {
        // /v1/estate/{propertyType}/complexes/search 는 .../complexes/{aptSeq} 에도 맞는다.
        // 적어 둔 순서가 아니라 **더 구체적인 쪽**이 이겨야 한다.
        ApiCatalog.ApiDefinition def = service.findByPath("/v1/estate/apt/complexes/search").orElseThrow();
        assertEquals("estate-complex-search", def.id());

        ApiCatalog.ApiDefinition detail = service.findByPath("/v1/estate/apt/complexes/11680-218").orElseThrow();
        assertEquals("estate-complex", detail.id());
        assertEquals("11680-218", service.extractPathVariables(detail, "/v1/estate/apt/complexes/11680-218").get("aptSeq"));
    }

    @Test
    void 정의에_없는_경로는_찾지_못한다() {
        assertTrue(service.findByPath("/v1/office-works").isEmpty());
    }
}
