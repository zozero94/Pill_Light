package zero.friends.pilllight.core.model

enum class DebugAlarmFireOverride(val label: String) {
    CURRENT_PREFERENCES("현재 설정"),
    STANDARD("일반"),
    STRONG("강화"),
    SNOOZE("스누즈"),
}

enum class DebugDurPreviewScenario(val label: String) {
    SAFE("초록(안전)"),
    WARN("노랑(주의)"),
    DANGER("빨강(위험)"),
    UNMATCHED("미매칭 포함"),
    SCAN_ERROR("스캔 실패"),
}

enum class DebugSeedPreset(val label: String, val subtitle: String) {
    BASIC_DAILY(
        label = "기본 복약 세트",
        subtitle = "지남·예정·완료 슬롯 + PRN + 폴더 2개",
    ),
    DUR_CONFLICT(
        label = "DUR 충돌 세트",
        subtitle = "아스피린·타이레놀 (이부프로펜=빨강, 코대원=노랑)",
    ),
    THIRTY_DAY_HISTORY(
        label = "30일 캘린더 이력",
        subtitle = "23일 완료·일부 미복용·완료 약봉투 1개",
    ),
}

data class DebugEnvironmentInfo(
    val buildType: String = "unknown",
    val platformName: String = "",
    val osVersionLabel: String = "",
    val appVersionName: String = DEFAULT_APP_VERSION_NAME,
    val adUnitId: String = "",
    val isTestAdUnit: Boolean = true,
    val databaseVersion: Int = 7,
    val allowBackupEnabled: Boolean = false,
    val isCrashlyticsEnabled: Boolean = false,
)

data class DebugScheduledAlarmsSnapshot(
    val scheduledSlots: List<EpochMinute> = emptyList(),
    val snoozedSlots: List<EpochMinute> = emptyList(),
    val isCurrentlyRinging: Boolean = false,
)
