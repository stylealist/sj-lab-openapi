package com.example.openapi.key;

import com.example.openapi.config.ApiKeyProperties;
import com.example.openapi.proxy.ApiProxyException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 관리자 페이지가 정한 계정 정책(정지 · 하루 한도)을 따르는지(2026-12-22). DB 없이 정책만 바꿔 끼운다.
 */
class ApiKeyPolicyTests {

    private static final ObjectProvider<JdbcTemplate> NO_JDBC = new ObjectProvider<>() {
        @Override
        public JdbcTemplate getObject(Object... args) {
            return null;
        }

        @Override
        public JdbcTemplate getObject() {
            return null;
        }

        @Override
        public JdbcTemplate getIfAvailable() {
            return null;
        }

        @Override
        public JdbcTemplate getIfUnique() {
            return null;
        }
    };

    private static ApiKeyService serviceWith(ApiKeyRepository.AccountPolicy policy) {
        ApiKeyProperties properties = new ApiKeyProperties();
        ApiKeyRepository repository = new ApiKeyRepository(NO_JDBC, properties) {
            @Override
            public Optional<AccountPolicy> findPolicy(String username) {
                return Optional.ofNullable(policy);
            }
        };
        return new ApiKeyService(repository, properties);
    }

    private static final ApiKeyRepository.ApiKeyOwner OWNER =
            new ApiKeyRepository.ApiKeyOwner(7L, "demo", 1000, 12);

    @Test
    void 정책이_없으면_그대로다() {
        assertSame(OWNER, serviceWith(null).applyPolicy(OWNER));
    }

    @Test
    void 정책_한도가_키_한도보다_먼저다() {
        ApiKeyRepository.ApiKeyOwner applied =
                serviceWith(new ApiKeyRepository.AccountPolicy(50, false, null)).applyPolicy(OWNER);
        assertEquals(50, applied.dailyQuota());
        assertEquals(12, applied.todayCount());
        assertEquals(7L, applied.keyId());
    }

    @Test
    void 한도를_비워_두면_키_한도를_쓴다() {
        assertSame(OWNER, serviceWith(new ApiKeyRepository.AccountPolicy(null, false, null)).applyPolicy(OWNER));
    }

    @Test
    void 정지된_계정은_403_과_사유() {
        ApiProxyException e = assertThrows(ApiProxyException.class,
                () -> serviceWith(new ApiKeyRepository.AccountPolicy(null, true, "과다 호출")).applyPolicy(OWNER));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
        assertEquals("API_KEY_SUSPENDED", e.getCode());
        assertTrue(e.getMessage().contains("과다 호출"));
    }

    @Test
    void 표가_없으면_정책도_없다() {
        ApiKeyProperties properties = new ApiKeyProperties();
        ApiKeyRepository repository = new ApiKeyRepository(NO_JDBC, properties);
        assertTrue(repository.findPolicy("demo").isEmpty());
    }
}
