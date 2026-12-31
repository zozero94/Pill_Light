# 약신호등 교훈 — Data · Room · Domain

대상 경로: `data/`, `domain/`

> 반복 발생할 수 있는 함정·설계 규칙만 기록한다. 15건을 넘으면 중복 항목을 합쳐 정리한다.

1. **Room 이중 테이블 `@Transaction`과 비동기 2회 방출:** `active_medication` + `dose_schedule` 다중 테이블 쓰기는 `@Transaction`으로 감싸고 단일 최초 시각이 아닌 처방별 시프트된 알람 맵을 반환한다. Room은 두 테이블 Flow observer를 비동기 무효화해 `combine().collectLatest`가 2회 방출할 수 있으므로(동기 conflated `FakeMedicationRepository`와 다름) `reloadInitialWindow` 상단에서 원샷 포커스 유지 플래그를 비우지 않고, `completeCardGroup`/`ToggleAlarm(false)` 일정 절단 후 되돌리기 시 `totalDoses`/`mealRelation`을 동기화하며, OS `rescheduleNextAlarm`은 `pending >= now` 슬롯만 대상으로 한다.
2. **`mergeCardGroups` 식사 시간대 버킷팅:** `floorDiv(1440)`/`mod(1440)` 전에 반드시 로컬 UTC 오프셋(예: KST `+540m`)을 적용한다. 미적용 시 KST 점심(12:30=03:30 UTC)과 저녁(18:30=09:30 UTC)이 같은 UTC 오전 버킷으로 합쳐진다.
3. **일정 상한·롤링 알람·카드 그룹 병합:** 일정 한도(1~6회/일, 365일=2,190행)와 병합 로직은 Room 저장소와 Fake 테스트가 `CustomScheduleSpec` 상수를 공유한다. OS 알람 스케줄러에는 롤링 `getUpcomingPendingAlarmMinutes(limit=30)`만 넘기고, 병합 시 식사 버킷당 최대 1슬롯을 매칭하며, `isCompleted` 필터링과 고유 `'grp-*'` `cardGroupId` 발급으로 완료된 기본 처방과 활성 병합 그룹 충돌을 막는다.
4. **`DoseScheduleEntity` PK 랜덤 고유 토큰:** 프로세스 재시작마다 `0L`로 초기화되는 메모리 카운터(`customScheduleRevisionSeq`)를 PK에 쓰면 `OnConflictStrategy.REPLACE`가 기존 `TAKEN` 이력을 `PENDING`으로 덮어쓸 수 있다. 랜덤 고유 토큰을 사용한다.
5. **`app_meta` 단일 메타 테이블 Flow & 전체 초기화 원자성:** `streakDays`·`themeMode` 등 여러 컬럼이 공유하는 `app_meta` 테이블의 단일 컬럼 Flow에는 반드시 `distinctUntilChanged()`를 붙인다. 전체 데이터 초기화와 OS 알람 해제는 함께 `withContext(NonCancellable)`로 묶어 DB 커밋 직후 화면 이탈 시 유령 알람을 막는다.
6. **`RoomDrugCatalogLocalDataSource` Mutex·스냅샷·초기화:** DB 쓰기와 메모리 미러 갱신은 동일 전용 `Mutex` 안에서 diff-only(신규·사유 변경분만 upsert)로 수행하고 불변 스냅샷으로 O(1) 조회한다. `clearAllMedicationDataAtomic` 시 `dur_contraindication_rule` 테이블과 메모리 스냅샷도 함께 비운다.
7. **iOS `pill_light.db` 백업 제외:** 건강 데이터 보호 및 SQLite WAL iCloud 백업 손상을 막기 위해 Android `allowBackup=false`와 맞춰 `NSURLIsExcludedFromBackupKey=true`를 설정한다.
8. **건강기능식품(`HTFS_*`) DUR 오탐 제외:** 건강기능식품은 `ingredientName`에 제조사명, `efficacyGroup`에 `'영양제'`가 저장된다. 성분 토큰·효능군 중복 DUR 검사에서 둘 다 제외해 같은 브랜드의 무관한 영양제 오탐을 막는다.
9. **DUR 병용금기 시 `safeDrugs` 기준 일정 일관성:** `hasBlockingConflicts` 때문에 `safeDrugs`만 등록하는 경우 `hasMixedDrugDosages` 배너뿐 아니라 대표 일정·`alarmPlan`·CTA 일수도 동일한 `safeDrugs` 기준으로 계산한다. `replaceRecognizedDrug`도 `removeRecognizedDrug`와 마찬가지로 `alarmPlan` 재계산과 안내 다이얼로그 자동 닫기를 공유한다.
10. **무제한 롤링 리필 시각 기준 분리:** `ResyncUpcomingAlarmsUseCase`에 다음 알람 조회용 `now + 1L`과 현재 시각의 `localHourMinute`를 함께 넘기면 `dayStart`가 +1분 이상 밀려 90일치 리필 알람이 어긋난다. 리필 전용 `refillNow` 파라미터로 `localHourMinute`와 같은 순간을 전달하고, 집계 쿼리(`PrescriptionScheduleStats`)로 과거 `TAKEN` 행 전수 로드를 피하며, `ToggleAlarm(false)` 시 병합 카드는 `scheduleSpec = null`로 처방별 원본 스펙을 보존한다.
11. **Room DUR 규칙 스코프 조정 및 `MFDS_*` 폴백 보호:** upsert-only 동기화는 서버에서 제거된 규칙(`D000147` 등)을 기존 기기에 영구 잔존시킨다. 검증된 `< 500` 규칙 응답(0건 포함)은 `reconcileContraindicationRulesForCodes`로 원자 교체한다. `enrichDrugForRegistration`은 `MFDS_*` 폴백 시 기존 성분 메타데이터를 덮어쓰지 않고 세션 캐시에도 넣지 않는다.
12. **정식 출시 `version = 1` · `fallbackToDestructiveMigration` 금지:** 복약 기록 유실을 막기 위해 `getRoomDatabase()`에 `fallbackToDestructiveMigration`을 두지 않는다. `1.0.0` 이후 스키마가 바뀔 때는 반드시 명시적 `Migration`과 스키마 검증 테스트를 함께 추가한다.
