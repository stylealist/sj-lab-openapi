package com.example.openapi.key;

import com.example.openapi.config.ApiKeyProperties;
import com.example.openapi.proxy.ApiProxyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 키 발급·조회·폐기와, 호출에 쓰인 키 검사. */
@Service
public class ApiKeyService {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyService.class);
    private static final String KEY_PREFIX = "sjlab_";
    private static final int KEY_BYTES = 24;
    /**
     * 계정당 살아 있는 키 개수. 1 이다(2026-09-30) — 키가 쌓이면 어느 것이 어디에 쓰이는지 알 수 없고,
     * 폐기해도 쓰던 곳이 조용히 멈춘다. 새로 받으려면 쓰던 키를 먼저 폐기하게 해서
     * "지금 쓰는 키가 무엇인지"를 항상 한 개로 유지한다.
     * 폐기는 행을 지우지 않으므로(use_yn='n') 지난 키의 사용 기록은 남는다.
     */
    private static final int MAX_KEYS_PER_USER = 1;

    private final ApiKeyRepository repository;
    private final ApiKeyProperties properties;
    private final SecureRandom random = new SecureRandom();

    public ApiKeyService(ApiKeyRepository repository, ApiKeyProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    public boolean isReady() {
        return properties.isEnabled() && repository.isReady();
    }

    private void requireReady() {
        if (!isReady()) {
            throw new ApiProxyException(HttpStatus.SERVICE_UNAVAILABLE, "NOT_CONFIGURED",
                    "API 키 기능이 아직 준비되지 않았습니다. 키 없이도 공개 API 조회는 그대로 됩니다.");
        }
    }

    /**
     * 관리자가 정한 계정 정책을 따른다(2026-12-22, 관리자 페이지 "API 사용량" 탭).
     * 정지된 계정은 403 이고, 하루 한도는 정책 값이 키 표의 값보다 먼저다.
     * 정책은 계정에 붙어 있어서 키를 폐기하고 새로 받아도 그대로 따라간다.
     */
    ApiKeyRepository.ApiKeyOwner applyPolicy(ApiKeyRepository.ApiKeyOwner owner) {
        Optional<ApiKeyRepository.AccountPolicy> policy = repository.findPolicy(owner.ownerUsername());
        if (policy.isEmpty()) {
            return owner;
        }
        if (policy.get().suspended()) {
            throw suspended(policy.get());
        }
        Integer quota = policy.get().dailyQuota();
        return quota == null ? owner
                : new ApiKeyRepository.ApiKeyOwner(owner.keyId(), owner.ownerUsername(), quota, owner.todayCount());
    }

    private static ApiProxyException suspended(ApiKeyRepository.AccountPolicy policy) {
        String reason = policy.reason();
        return new ApiProxyException(HttpStatus.FORBIDDEN, "API_KEY_SUSPENDED",
                "관리자가 이 계정의 OpenAPI 사용을 멈췄습니다."
                        + (StringUtils.hasText(reason) ? " 사유: " + reason.trim() : "")
                        + " 문의는 sj-lab 저장소 · 문의 화면을 이용해 주세요.");
    }

    /** 키 목록에 실제로 걸리는 하루 한도를 보여 준다(정책이 있으면 그 값). */
    private List<ApiKeyRecord> withPolicyQuota(List<ApiKeyRecord> records, Optional<ApiKeyRepository.AccountPolicy> policy) {
        if (policy.isEmpty() || policy.get().dailyQuota() == null) {
            return records;
        }
        int quota = policy.get().dailyQuota();
        return records.stream()
                .map(r -> new ApiKeyRecord(r.keyId(), r.keyPrefix(), r.apiKey(), r.label(), quota,
                        r.todayCount(), r.regDate(), r.lastUsedAt()))
                .toList();
    }

    /** 발급. 키 원문은 이 응답에만 담기고 DB 에는 해시만 남으므로, 다시 볼 수 없다. */
    public Map<String, Object> issue(String username, String label) {
        requireReady();
        Optional<ApiKeyRepository.AccountPolicy> policy = repository.findPolicy(username);
        if (policy.isPresent() && policy.get().suspended()) {
            throw suspended(policy.get()); // 폐기 후 새로 받는 것으로 정지를 피하지 못하게
        }
        if (repository.findByOwner(username).size() >= MAX_KEYS_PER_USER) {
            throw new ApiProxyException(HttpStatus.CONFLICT, "TOO_MANY_KEYS",
                    "키는 계정당 1개입니다. 이미 있는 키를 폐기한 뒤 새로 발급하세요.");
        }

        byte[] bytes = new byte[KEY_BYTES];
        random.nextBytes(bytes);
        String secret = KEY_PREFIX + HexFormat.of().formatHex(bytes);
        String prefix = secret.substring(0, KEY_PREFIX.length() + 8);
        String safeLabel = StringUtils.hasText(label) ? label.trim() : "내 키";
        if (safeLabel.length() > 100) {
            throw new ApiProxyException(HttpStatus.BAD_REQUEST, "INVALID_LABEL", "이름은 100자까지입니다.");
        }

        // 원문도 함께 저장한다(2026-10-01) — 본인 화면에서 언제든 보고 복사할 수 있어야 해서다.
        // 컬럼이 없는 DB 에서는 repository 가 알아서 원문 없이 넣고, 화면은 앞자리만 보여 준다.
        // 검증은 어느 경우든 해시로만 한다. 이 값은 로그에 찍지 않는다.
        long keyId = repository.insertKey(username, prefix, hash(secret), secret, safeLabel,
                properties.getDailyQuota());
        log.info("API 키 발급: 계정={} keyId={}", username, keyId);

        int quota = policy.isPresent() && policy.get().dailyQuota() != null
                ? policy.get().dailyQuota() : properties.getDailyQuota();
        return Map.of(
                "keyId", keyId,
                "apiKey", secret,
                "keyPrefix", prefix,
                "label", safeLabel,
                "dailyQuota", quota,
                "notice", "이 키를 헤더(X-API-Key)에 넣어 부르세요.");
    }

    public List<ApiKeyRecord> list(String username) {
        requireReady();
        return withPolicyQuota(repository.findByOwner(username), repository.findPolicy(username));
    }

    /**
     * 계정당 1개를 자동으로 배정한다. 이미 있으면 그대로 두고, 없으면 만들어 원문을 함께 돌려준다.
     * 발급 버튼을 누르지 않아도 로그인만 하면 키가 있도록 하기 위한 것이다(2026-10-01).
     *
     * <p>원문은 저장하지 않으므로(해시만) <b>여기서 만든 그 순간에만</b> 돌려줄 수 있다.
     * 이미 있는 경우에는 원문 없이 목록만 준다 — 화면은 원문을 몰라도
     * 로그인 토큰으로 호출할 수 있다({@link #verifyForLoggedInUser}).
     */
    public Map<String, Object> ensureKey(String username) {
        requireReady();
        Optional<ApiKeyRepository.AccountPolicy> policy = repository.findPolicy(username);
        List<ApiKeyRecord> existing = withPolicyQuota(repository.findByOwner(username), policy);
        if (policy.isPresent() && policy.get().suspended()) {
            // 정지된 계정은 새 키를 만들지 않고, 화면이 사유를 보여 줄 수 있게 알린다(2026-12-22).
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("items", existing);
            result.put("created", false);
            result.put("suspended", true);
            result.put("suspendReason", policy.get().reason());
            return result;
        }
        if (!existing.isEmpty()) {
            return Map.of("items", existing, "created", false);
        }
        Map<String, Object> created = issue(username, "내 키");
        log.info("API 키 자동 배정: 계정={}", username);
        return Map.of("items", withPolicyQuota(repository.findByOwner(username), policy), "created", true,
                "issued", created);
    }

    /**
     * 로그인한 사용자를 그 계정의 키로 간주해 호출을 허용한다.
     * 키 원문을 저장하지 않으므로, 화면이 원문을 모른 채로도 호출하고 사용량을 남길 수 있게 하는 경로다.
     * 키가 아직 없으면 이 시점에 자동 배정한다(원문은 돌려주지 않는다 — 화면이 필요로 하지 않는다).
     */
    public Optional<ApiKeyRepository.ApiKeyOwner> verifyForLoggedInUser(String username) {
        if (!isReady()) {
            throw new ApiProxyException(HttpStatus.SERVICE_UNAVAILABLE, "NOT_CONFIGURED",
                    "지금은 키를 확인할 수 없어 호출을 받지 못합니다. 잠시 후 다시 시도해 주세요.");
        }
        ApiKeyRepository.ApiKeyOwner owner = repository.findActiveByOwner(username)
                .orElseGet(() -> {
                    issue(username, "내 키");
                    log.info("API 키 자동 배정(호출 중): 계정={}", username);
                    return repository.findActiveByOwner(username).orElseThrow(() ->
                            new ApiProxyException(HttpStatus.INTERNAL_SERVER_ERROR, "KEY_ASSIGN_FAILED",
                                    "키를 배정하지 못했습니다."));
                });
        owner = applyPolicy(owner);

        if (owner.todayCount() >= owner.dailyQuota()) {
            throw new ApiProxyException(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED",
                    "오늘 호출 한도(" + owner.dailyQuota() + "회)를 다 썼습니다. 내일 다시 이용해 주세요.");
        }
        return Optional.of(owner);
    }

    public void revoke(long keyId, String username) {
        requireReady();
        if (!repository.revoke(keyId, username)) {
            throw new ApiProxyException(HttpStatus.NOT_FOUND, "KEY_NOT_FOUND", "그런 키가 없습니다.");
        }
        log.info("API 키 폐기: 계정={} keyId={}", username, keyId);
    }

    /**
     * 호출에 붙은 키를 검사한다. 키가 없으면 빈 값(현재는 키 없이도 부를 수 있음),
     * 키가 틀리면 401, 하루 한도를 넘었으면 429.
     */
    public Optional<ApiKeyRepository.ApiKeyOwner> verifyForCall(String presentedKey) {
        if (!StringUtils.hasText(presentedKey)) {
            return Optional.empty();
        }
        if (!isReady()) {
            throw new ApiProxyException(HttpStatus.SERVICE_UNAVAILABLE, "NOT_CONFIGURED",
                    "키 확인 기능이 준비되지 않았습니다. 지금은 키 없이 불러 주세요.");
        }
        ApiKeyRepository.ApiKeyOwner owner = repository.findActiveByHash(hash(presentedKey.trim()))
                .orElseThrow(() -> new ApiProxyException(HttpStatus.UNAUTHORIZED, "INVALID_API_KEY",
                        "쓸 수 없는 키입니다. 폐기됐거나 잘못 입력한 키가 아닌지 확인해 주세요."));
        owner = applyPolicy(owner);

        if (owner.todayCount() >= owner.dailyQuota()) {
            throw new ApiProxyException(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED",
                    "오늘 호출 한도(" + owner.dailyQuota() + "회)를 다 썼습니다. 내일 다시 이용해 주세요.");
        }
        return Optional.of(owner);
    }

    /** 호출 기록. 기록에 실패해도 이미 만든 응답은 그대로 내보낸다. */
    public void recordUsage(ApiKeyRepository.ApiKeyOwner owner, String apiId, int statusCode, int elapsedMs) {
        try {
            repository.recordUsage(owner.keyId(), apiId, statusCode, elapsedMs);
        } catch (RuntimeException e) {
            log.warn("사용량 기록 실패 keyId={} api={} 원인={}", owner.keyId(), apiId, e.getClass().getSimpleName());
        }
    }

    private String hash(String secret) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다", e);
        }
    }
}
