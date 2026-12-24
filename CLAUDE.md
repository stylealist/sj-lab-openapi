# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

sj-lab 저장소를 넘나드는 작업의 총괄 기준 저장소는 `C:\developer\workspace\sj-lab`입니다.
전체 구조·API 계약·배포 경로는 그 저장소의 `docs/system-architecture.md`, 로컬 포트·기동 순서는
`docs/dev-environment.md`를 따릅니다.

## 이 서비스의 역할

Eureka에 등록되는 Spring Boot 3.3.2 / Java 17 마이크로서비스(`sj-lab-openapi`, context-path `/open-api`)로,
공개 API 카탈로그를 내려주고 요청을 검사해 원천 서비스로 중계합니다. 게이트웨이 경로는 `/open-api/**`입니다.

**요청 흐름**: `ApiProxyController`(`/v1/**`) → `ApiProxyService`(카탈로그 조회 → 파라미터 검사 → 원천 호출)
→ `RestTemplate` → 원천. 카탈로그는 `ApiCatalogService`가 기동 시 한 번 읽습니다.

**원천은 셋입니다**(2026-12-08 둘, 2026-12-24 셋) — 지도·시설물은 `mapservice-rest`, 부동산 실거래는 `sj-lab-estate`,
비슷한 단지(AI)는 `fast-api-ai`. 카탈로그 항목의 `upstreamService`(`map`/`estate`/`fast-api-ai`)가 어느 쪽인지 정하고,
**적지 않으면 `map`** 입니다(옛 항목은 모두 지도였습니다). 주소는 `openapi.upstream.base-url`(지도)과
`openapi.upstream.services.<이름>`(그 밖)에서 옵니다. 카탈로그는 v1.4 · 31개입니다(2026-12-24).

## 반드시 지킬 것

- **백엔드(`mapservice-rest`)에 새 조회 기능이 생기면 같은 작업에서 여기에도 함께 열 것** — 판단 기준(GET·무인증·응답 크기·민감도)과 절차·확인 방법은 `sj-lab/docs/openapi-expose-checklist.md`. 새 `map.*` 주변시설 레이어는 `sj-lab/docs/layer-add-checklist.md` 체크리스트를 따르고 작업 후 `python C:\developer\workspace\sj-lab\scripts\check-layer-sync.py`로 누락을 확인한다. 애매하면 열지 말고 사용자에게 먼저 물어볼 것.
- **임장 노트(`sj-lab-estate`)와 AI(`fast-api-ai`)에 새 조회 기능이 생겨도 같다**(2026-12-24 사용자 지정). 열지 않기로 했으면 `sj-lab/scripts/check-feature-sync.py` 의 `PUBLIC_API_EXCLUDED` 에 까닭을 적는다. 그 검사가 원천 세 곳의 GET 주소마다 "카탈로그에 열림" 또는 "까닭이 적힌 제외" 인지 보고, 카탈로그의 `upstream` 이 원천 코드에 없으면(경로를 바꾸고 이쪽만 남은 것) 실패로 잡는다. 규칙과 제외 목록은 `sj-lab/docs/feature-sync-checklist.md`.
  - **2026-12-24 에 연 것**: 단지 영역(`/v1/estate/{propertyType}/complexes/{aptSeq}/boundary`, GeoJSON Feature, 없으면 `available:false`)과 비슷한 단지(`/v1/similar/{propertyType}/{seq}`, 새 묶음 `ai`). 비슷한 단지는 색인을 만드는 2분 동안 200 + `ready:false` 이고, 빌라는 연립다세대(`-R`)만 된다.
  - **같은 날 고친 것**: 부동산 12개 항목의 `propertyType` 설명이 "아파트만 열려 있고 오피스텔 · 빌라는 503" 으로 남아 있었다. 셋 다 열린 지 오래라 설명을 바꿨다. **매물 종류가 늘면 그 설명도 함께 고칠 것.**
  - **열지 않은 것**: 시설물 보고서 PDF 와 내업 기록 조회는 담당자 이름 · 전화가 들어 있어 열지 않는다. 색인 상태(`/similar/status`)는 운영 정보라 관리자 수집 현황에만 있다.
- **공개 범위는 `src/main/resources/catalog/api-catalog.json` 한 파일이 정합니다.** 화면(활용 페이지)이 그리는
  문서와 중계 허용 목록이 같은 파일이라, 새 API를 열 때는 이 파일에만 항목을 추가하면 되고 컨트롤러를 늘리지 않습니다.
  거꾸로 **여기에 없는 경로·파라미터는 원천으로 올라가지 않습니다** — 이게 공개 범위의 경계이므로 검사를 우회하는
  코드를 넣지 말 것.
- **공공데이터 6종의 `bbox` 는 필수로 유지할 것**(카탈로그 v1.1, 2026-09-30). `required: false` 로 되돌리면
  `bbox` 없는 호출이 전국 전체를 조립해 응답이 수십 MB 가 되고(실측 버스정류장 85MB·병원 61MB) 원천 호출이
  `read-timeout-ms: 20000` 을 넘깁니다. 외부에 열린 API라 호출자 한 명이 서비스를 흔들 수 있습니다.
  검증은 `ApiProxyService` 가 하며 없으면 `400 MISSING_PARAMETER` 입니다.
- **원천을 늘릴 때 세 곳을 함께 볼 것**(2026-12-08).
  ① `application.yml` 의 `openapi.upstream.services` 에 이름 → 주소,
  ② 카탈로그 항목의 `upstreamService`,
  ③ 테스트 `ApiCatalogServiceTests` 가 **원천 이름과 경로 접두어가 맞는지**(`estate` 면 `/estate/`) 검사합니다.
  모르는 이름을 적으면 조용히 기본 원천으로 가 404 가 납니다 — 설정이 빠졌다고 서비스가 못 뜨는 것보다
  낫다고 보고 그렇게 두었습니다.
- **`RestTemplate` 을 기동할 때 하나로 정하지 말 것**(2026-12-08 바뀜). 원천이 둘이 되면서 한쪽은
  Eureka 서비스 이름, 다른 쪽은 실제 주소일 수 있어(로컬이 그렇습니다) **호출할 때 주소를 보고**
  고릅니다(`restTemplateFor`).
- **경로가 겹치면 더 구체적인 쪽이 이깁니다**(2026-12-08). `/v1/estate/{propertyType}/complexes/search` 는
  `.../complexes/{aptSeq}` 에도 맞습니다. 종전처럼 **적어 둔 순서대로** 고르면 카탈로그에서 줄 위치만
  바꿔도 조용히 다른 API 가 불립니다 — `findByPath` 가 `AntPathMatcher` 의 비교기로 가장 구체적인 것을
  고르게 두었으니 `findFirst` 로 되돌리지 말 것.
- **부동산은 집계가 무거운 API 에 지역을 필수로 둡니다**(2026-12-08). 매매·전월세 월별 추세와 거래
  목록은 `sggCd`, 지역 순위는 `sidoCd` 가 `required: true` 입니다. 없으면 990만 행을 모두 읽어
  전국 집계가 수 초~수십 초이고(실측 전월세 28.7초) `read-timeout-ms: 20000` 을 넘깁니다.
  **회원 기능(`/estate/member/**`)은 열지 않습니다** — 로그인이 필요한 개인 기록입니다.
  지도용 경계·핀(`/estate/{type}/map/**`)도 열지 않았습니다(전국 시도 집계가 캐시에 없으면 28초).
- **다른 묶음과 겹치는 것은 넣지 말 것**(2026-12-08 사용자 지적, 카탈로그 v1.4). 부동산의 시군구·
  읍면동 목록은 **행정구역 묶음과 같은 값**이었습니다(강남구 읍면동 14개가 이름까지 전부 일치).
  적재 현황(`/meta`)도 거래 자료가 아니라 **언제 수집이 돌았는지 같은 운영 정보**라 함께 내렸습니다.
  같은 것이 두 군데 있으면 **어느 쪽이 맞는지 고르는 일**이 쓰는 사람 몫이 됩니다 — 지역 코드·이름은
  `/v1/admin-area/**` 하나로 받고, 부동산 묶음에는 거래 자료만 둡니다.
- **조회(GET)만 엽니다.** 내업 기록 쓰기·사진 업로드·첨부 중계(`/map/qfield/.../media`)는 카탈로그에 넣지 말 것
  (쓰기 API이거나 외부 계정이 필요합니다). 테스트 `ApiCatalogServiceTests`가 `method: GET`과 경로 접두어를 검사합니다.
- **DB를 직접 읽지 말 것.** 같은 SQL이 두 저장소에 생기면 `mapservice-rest`의 뷰·쿼리가 바뀔 때 한쪽만 고쳐져
  답이 달라집니다. 데이터는 항상 원천 호출로 가져옵니다.
- **원천 경로가 바뀌면 카탈로그의 `upstream` 값도 같은 작업에서 고칠 것.** `mapservice-rest`의 컨트롤러 매핑
  (`/map/busStop-info` 등 표기가 제각각입니다)을 그대로 적어야 합니다.
- `RestTemplate`은 두 개입니다 — `loadBalancedUpstreamRestTemplate`(Eureka 서비스 이름용, `@LoadBalanced`)과
  `directUpstreamRestTemplate`(실제 주소용). `@LoadBalanced`가 붙은 쪽은 호스트를 **서비스 이름으로 해석**해서
  `http://localhost:8100` 같은 주소에는 쓸 수 없으므로, `UpstreamProperties.isServiceName()`으로 고르는 구조를
  유지할 것.
- 응답은 원천의 상태코드·본문·`Content-Type`을 그대로 전달합니다. 원천이 400·404를 주면 그대로 내보내고,
  연결 자체가 실패할 때만 502로 바꿉니다. **본문을 가공하지 말 것**(프론트가 원천 형식 그대로 파싱합니다).
- 비밀값이 없는 저장소입니다(public). DB 접속 정보·토큰을 넣지 말 것.

## 명령어

```
mvnw.cmd clean package     # 빌드 (target/sj-lab-openapi.jar)
mvnw.cmd test              # 테스트
java -jar target/sj-lab-openapi.jar --spring.profiles.active=local --server.port=8110
```

검증용으로 띄울 때는 8100(게이트웨이)·8761(Eureka)을 쓰지 말고 별도 포트를 쓰고, 확인 후 그 프로세스만 종료할 것.

## 현재 범위와 남은 작업

- **카탈로그 + 중계 + API 키·사용량**까지 구현돼 있고 **운영에 켜져 있습니다**(2026-09-30). 코드 기본값은 여전히
  꺼짐(`OPENAPI_API_KEY_ENABLED=false`)이고, 운영은 차트 `sj-lab-openapi/values.yaml`의 `apiKey.enabled: true` +
  Secret `openapi-db-credentials`로 켭니다. 로컬은 표가 있는 DB 접속값과 `OPENAPI_API_KEY_ENABLED=true`를 넣어야 동작합니다.
- **키 없는 호출은 막혀 있습니다**(2026-10-01, `OPENAPI_API_KEY_REQUIRED=true`). 키도 로그인 토큰도 없으면
  `401 API_KEY_REQUIRED` 입니다. 그래서 하루 한도가 실제로 걸립니다. 코드 기본값은 `required=true` 이지만
  **키 저장소가 준비되지 않았으면 통과시키지 않고 503** 을 냅니다 — "필수"가 조용히 풀리지 않게 하려는 것이니
  이 분기를 "열어 두기"로 바꾸지 말 것. 다시 열려면 사용자와 먼저 상의할 것.
- 남은 것: 공개 API 의 기계가 읽는 규격(OpenAPI 3) 제공, 카탈로그에 에러 코드 표 넣기.

## API 키 관련 규칙

- **계정당 키는 1개이고, 자동으로 배정됩니다**(2026-10-01). `GET /open-api/keys` 가 키가 없으면 그 자리에서
  하나 만들어 돌려주므로 화면에 발급 버튼이 없습니다. 바꾸려면 폐기(`DELETE`) 후 다시 조회합니다.
- **키 원문(`key_plain`)도 저장합니다**(2026-10-01, 사용자 요청으로 방침 변경). 다른 서버·프로그램에서 부를 때
  키를 모르면 쓸 수 없어서, 본인 화면에서 언제든 전체 값을 보고 복사할 수 있게 했습니다.
  **검증은 계속 `key_hash`(SHA-256)로만 하고, 원문은 로그에 찍지 마세요.** 컬럼이 없는 DB 에서도 떠야 하므로
  `ApiKeyRepository.hasPlainColumn()` 폴백(앞자리만 표시)을 없애지 말 것. 스크립트는
  `sj-lab/db/api/openapi_api_key_plain.sql` 입니다.
- 화면(활용 페이지)에서 부를 때는 키 원문 대신 **로그인 토큰(`Authorization: Bearer`)** 만으로도 호출되며,
  사용량은 그 계정 키에 쌓입니다(`ApiKeyService.verifyForLoggedInUser`). 단 **실행해 보기는 이 폴백을 쓰지 않습니다** —
  밖에서 부르는 것과 똑같이 키로만 보내, 키를 비우면 진짜 401 이 보이게 합니다.
- **표는 `api` 스키마**(`api.openapi_api_key`, `api.openapi_api_usage`)입니다(2026-09-29 결정 — 공개 API 관련 표는
  지도 데이터 `map` 과 분리). 스키마 이름은 `openapi.api-key.schema`(기본 `api`)로 바꿀 수 있고, SQL 에 그대로
  들어가는 값이라 `ApiKeyProperties`가 식별자 형식을 검증합니다. **`qfield` 스키마에는 절대 두지 말 것** —
  `sj-qfieldsync`가 "삭제된 프로젝트 테이블"로 보고 지웁니다. DDL 실행은 에이전트가 하지 않습니다(`sj-lab/db/<스키마>/*.sql`).
- **표가 없어도 서비스는 떠야 합니다.** `ApiKeyRepository`가 `to_regclass`로 존재를 확인해 캐시하고(없으면 60초 뒤 재확인),
  없으면 키 API 만 503이고 공개 조회는 그대로 갑니다. 이 폴백을 없애지 마세요.
- **DataSource 는 조건부입니다**(`ApiKeyStoreConfig`, `@ConditionalOnProperty`). 그래서 메인 클래스에서
  `DataSourceAutoConfiguration`을 제외했습니다 — 되돌리면 DB 설정 없이는 기동이 실패합니다.
- **`apiKey` 쿼리 파라미터는 원천으로 올려보내지 말 것**(`ApiProxyService`에서 먼저 뺍니다). 그대로 두면
  "모르는 파라미터"로 400이 나거나 원천 로그에 키가 남습니다.
- 로그인 확인은 `sj-lab-authserver`의 `/auth/me`에 위임합니다(JWT 시크릿을 서비스마다 복사하지 않기 위해).
  토큰 검증 로직을 이 저장소에 복제하지 마세요.
- **관리자가 계정마다 하루 한도를 바꾸거나 호출을 멈출 수 있습니다**(2026-12-22, 관리자 페이지 "API 사용량" 의 "관리").
  정책은 `api.openapi_account_policy`(계정당 한 줄: `daily_quota` · `suspended_yn` · `suspend_reason`)에 있고
  **쓰는 쪽은 `sj-lab-admin`, 읽는 쪽이 이 서비스**입니다. 표 생성 `sj-lab/db/api/openapi_account_policy.sql`.
  - **키가 아니라 계정에 둡니다.** 키는 폐기하면 `GET /open-api/keys` 가 새로 만들어 주므로, 키에 걸어 둔 정지는
    폐기 한 번으로 풀립니다. 그래서 `api.openapi_api_key.daily_quota` 를 고치지 않고 따로 둡니다.
  - 호출마다 `ApiKeyService.applyPolicy` 가 읽습니다(캐시 없음 — 저장하면 바로 걸립니다). 정지면 **403 `API_KEY_SUSPENDED`** 와
    사유를 돌려주고, 한도가 적혀 있으면 키의 한도 대신 그 값으로 429 를 정합니다. 키 화면(`GET /open-api/keys`)도
    정책 한도를 보여 주고, 정지된 계정에는 **새 키를 만들지 않고** `suspended:true` · `suspendReason` 을 붙입니다.
    폐기 후 새로 받기(`POST`)도 막습니다.
  - **표가 없거나 읽다 실패하면 정책이 없는 것으로 봅니다**(fail-open). 정책 표 하나 때문에 공개 API 전체가 멈추면 안 됩니다.
    표 유무는 다른 표와 같이 60초마다 다시 봅니다.
- 키 발급 POST 는 본문을 문자열로 받아 직접 JSON 을 읽습니다 — `Map` 으로 받으면 `Content-Type` 이 없을 때
  415 가 나가 진짜 원인(401)이 가려집니다(2026-09-29 실제 발생).
