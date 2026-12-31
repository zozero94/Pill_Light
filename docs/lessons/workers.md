# 약신호등 교훈 — Workers · D1 · 식약처 API

대상 경로: `workers/`

> 반복 발생할 수 있는 함정·설계 규칙만 기록한다. 15건을 넘으면 중복 항목을 합쳐 정리한다.

1. **HKG 인그레스 우회:** 한국 ISP(SK Broadband 등) 트래픽이 HKG로 인그레스되면 Gemini Developer API가 HTTP 400을 반환할 수 있다. HKG/지역 제한 colo는 `locationHint='wnam'`으로 샤딩된 SQLite Durable Object로 라우팅한다.
2. **무료 플랜 50 subrequest 한도 (요청 & Cron):**
   - 요청: 약봉투당 OCR 오타 복구 `budget=2`로 제한하고, D1 2글자 접두사 조회에서 조기 반환한 뒤 MFDS 팬아웃을 수행한다.
   - Cron: 일요일 전체 DUR 동기화(`syncDurContraindicationRules`)와 평일 롤링 마스터 동기화(32+10=42 fetch)를 같은 틱에 묶지 않고 요일 분기로 단독 실행한다. 1페이지 `totalCount` 선체크(월 1회만 전체 정밀 검사)와 평일 D1 기존 행 조회 `db.batch()`로 50쿼리/호출 한도를 지킨다.
3. **D1 무료 쓰기 한도 & 인덱스/FTS5 검색:** D1 쓰기는 테이블 1행 + 갱신 인덱스당 1 write로 계산된다(35,194행 × 6 = 211k > 일 100k 한도). 대용량 테이블에서 `LIKE 'prefix%'`·`LIKE '%...%'`·3컬럼 `OR` 대신 접두사는 `prefixRangeBounds`(>= / <) 단일 인덱스 분리 쿼리, 중간 포함·성분명·오타 검색은 `drug_master_fts`(`tokenize='trigram'`, `escapeFts5Phrase`) `MATCH`를 쓴다. **FTS5 쿼리를 쓰는 Worker 배포 전 반드시 `npm run seed:fts`로 원격 `drug_master_fts`를 먼저 생성·적재한다.**
4. **D1 요청별 프록시와 모듈 TTL 캐시:** 프로덕션 `env.PILL_LIGHT_DB`는 요청마다 새 프록시 객체를 생성하므로 `WeakMap<env.PILL_LIGHT_DB>` 캐시는 요청 간 100% 미스난다. 모듈 스코프 TTL 캐시를 쓰고(테스트 모의 객체만 `WeakMap` 분리), pipeline 진입 시 1회만 조회해 전달한다.
5. **D1 읽기 실패·`DUR_NONE_%` 오염·복합제/고아 행 방어:** `loadDrugDurInfo` 등 D1 읽기 실패를 `null`로 취급하면 `DUR_NONE_*` 7일 캐시 오염이 발생하므로 `{ ok, row }`로 구분하고 `ON CONFLICT`에서 `DUR_NONE_%`의 덮어쓰기를 차단한다. `buildDurContraindicationSnapshot`은 `ORI`/`MIX` 다성분 문자열을 역매핑 사전에 넣지 않고, 2패스로 단일-단일 규칙에 이미 커버된 복합제 행·무고 공용 성분(`D000147` 등)만 제외해 복합 전용 규칙(에르고타민+카페인, 코비시스타트 등)은 보존한다. `seed:dur`는 2..N페이지 HTTP 401/403 시 즉시 예외를 던지고, 원격 쓰기 전 수집 하한(95%)·`dur_rules` 축소 가드(`0.7`)·엄격 UTC ISO-8601·최소 행 수(`10,000`)를 검증한 뒤 `updated_at < nowIso` 고아 행과 `drug_dur_info`와 불일치(`ingr_code`/`efficacy_group`)하는 옛 `D%` `drugs` 캐시를 함께 정리하며, 외용 국소 제형(플라스타/파스 포함 및 국내 외용 전용 `D000769` 케토코나졸 액제)은 전신 병용금기 매핑에서 제외한다.
6. **`tryConsumeQuota` D1 장애 폴백:** `{ allowed, store: 'd1' | 'memory' }`를 반환해 `rollbackQuota`가 잘못된 저장소에서 차감하지 않게 하고, Step 1 정리에서 D1 쿼터 에러가 나면 `scheduled()` MFDS API 청크를 건너뛴다.
7. **Verifier OCR 텍스트 키 프로토타입 오염 방어:** `acceptedGuidanceByName`, `acceptedDosageByName`처럼 OCR 텍스트를 키로 쓰는 맵은 `{}` 대신 `Object.create(null)` 또는 `Map`을 사용한다. `'constructor'`/`'toString'` 같은 키 유입 시 HTTP 500 `TypeError`와 쿼터 손실을 막는다.
8. **`/v1/drugs/enrich` 폴백 거부·직접 매칭 검증·캐시 가드:** 호출부는 HTTP 200 `ocr_*` 폴백 페이로드를 거부하고 `withTimeoutOrNull(4s)`로 감싼다. 서버 `directMaster` 조회는 `isVerifiedProductNameMatch`와 `areDosagesCompatibleForCache`를 모두 통과해야 채택하고, `wasUnresolvedFallback`을 숫자 `itemSeq` 복원 **이전**에 판정해 `MFDS_*` 폴백 결과가 6시간 Edge Cache에 고정되지 않게 한다.
9. **식약처 `item_name` 괄호 성분명 매칭 검증:** 식약처 검색은 괄호 성분명 접미사에도 매칭된다(예: `'아세트아미노펜'` → `'타이레놀8시간이알서방정(아세트아미노펜)'`). 매칭 채택 전 괄호 앞 제품 어간(stem)을 반드시 검증한다.
10. **`extractCoreProductStem` 정규화 순서:** 식약처 정식 명칭에는 대괄호 성분명(`오티렌정[애엽...]`), 밑줄 단일 포장단위(`시네츄라시럽_(15mL)`), 유니코드 호환 단위(`㎎`/`㎖`/`㎍`)가 섞인다. `extractProductPrefixBeforeBracket(/[(\[]/)` → `removeDosageTokens` → 끝 특수문자 제거 → `FORM_SUFFIX_REGEX` 순서로 정규화한다.
11. **수출 전용 품목 엄격 구분:** `'(수출명: ...)'`(~583건)은 국내 시판 약품이고 `'/수출\s*전?용/'`(~3,359건)만 국내 미유통 수출 전용이다. `isExportOnlyDrugName`으로 엄격히 구분해 오삭제와 오타 복구 납치(`오티렌정` → `오티론정`)를 동시에 막는다.
12. **제형+용량 뒤 공백 성분명 및 Gate 4 폴백:** `stripSpacedTrailingIngredient`는 제형(비정제·지속정 포함) 뒤 선택적 용량까지 매칭하고 공백·개행을 먼저 정규화하며, 독립 수식어(`에스`/`디`/`비` 등)는 완전 일치만 보호하고 `산` 대신 `산제`를 보호해 다빈도 성분명 분리를 막지 않는다. `sanitizeDrugName`은 수량(`1정` 등) 제거를 성분명 분리 이전에 실행한다. Gate 4 폴백은 2번째 토큰이 보호 수식어·제형명이면 거부하고 순수 제형명(`서방정`)도 차단하며 단독 용량은 보존한다. Pass 2 탈락 재판독(`droppedUngroundedCount > 0`)은 `pass1MatchedCount < MAX_DRUGS_PER_BAG`일 때만 실행한다.
13. **커스텀 도메인 WAF·Edge Cache·`preview_urls`:** 모바일 API 존에서 Bot Fight Mode(`fight_mode`)는 끄고 Custom WAF·Rate Limit만 `pilllight-api.zozero94.com`에 한정하며 `wrangler.jsonc`에 `workers_dev: false`·`preview_urls: false`를 함께 둔다. `caches.default` 키는 동일 origin `/__edge_cache/<version>/...`로 만들고 `X-Device-Id`를 넣지 않으며, 클라이언트 응답은 항상 `Cache-Control: private, no-store`로 내리고 D1/MFDS 실패 시 캐시하지 않는다. 정상 0건 검색은 300초 네거티브 캐시(`NEGATIVE_SEARCH_CACHE_TTL_SECONDS`)로 보호하고, D1 `seed:dur` 재시딩 후에는 `EDGE_CACHE_SCHEMA_VERSION`을 범프해 구 캐시를 즉시 무효화한다.
14. **인증 게이트·HMAC 교정 토큰 단일화:** `/v1/*` 인증(`requireValidDeviceId`)은 라우터 진입부 1곳에서 본문 파싱(`5MB`) 전에 실행한다. `correctionToken`은 `data` 레이어 내부에만 보관하고, 서버는 `deviceIdHash` 바인딩·32자 이상 시크릿·D1 `drug_master`/`drugs` 정식 품목 검증(정식 `item_name` 저장 + 자기 교정 차단)을 강제한다.
15. **한글 이름·주민번호 PII 필터 함정:** `정/주/산`으로 끝나는 한국인 이름(`김수정`, `박미정`, `이현주`, `김태산`), 마스킹 주민번호(`900101-*******`), 문장 내 6자리 생년월일(`홍길동 900101`)이 필터를 우회하므로 2~4자 순한글은 2자 이상 명확한 제형 접미사(`서방정`, `캡슐` 등)만 허용한다. (단, `타이레놀`·`게보린정` 등 짧은 약품명도 같이 제외되는 트레이드오프 인지)
