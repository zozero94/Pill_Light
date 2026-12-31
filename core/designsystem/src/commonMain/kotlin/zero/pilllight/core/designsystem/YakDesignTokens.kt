package zero.pilllight.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class YakColorPalette(
    val isDark: Boolean,
    val canvasBg: Color,
    val cardWhite: Color,
    val cardInnerRowBg: Color,
    val pastCardSurface: Color,
    val pastIconBoxBg: Color,
    val softSurfaceChip: Color,
    val safeGreen: Color,
    val safeGreenBright: Color,
    val safeGreenTint: Color,
    val safeGreenTintSoft: Color,
    val safeGreenDark: Color,
    val onSafeGreenTint: Color,
    val warnYellow: Color,
    val warnYellowTint: Color,
    val onYellowDark: Color,
    val onWarnYellowTint: Color,
    val streakBadgeBg: Color,
    val streakBadgeInk: Color,
    val dangerRed: Color,
    val dangerRedTint: Color,
    val onDangerRedTint: Color,
    val modalScrim: Color,
    val trafficHousing: Color,
    val trafficHousingBorder: Color,
    val pillHousingDark: Color,
    val dotRed: Color,
    val dotYellow: Color,
    val dotGreen: Color,
    val socketDim: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val calendarSundayRed: Color,
    val calendarSaturdayBlue: Color,
    val borderSubtle: Color,
    val dividerSubtle: Color,
    val switchTrackOff: Color,
    val inputClearBg: Color,
    val inputClearIcon: Color,
)

val LightYakColors = YakColorPalette(
    isDark = false,
    canvasBg = Color(0xFFF7FAF8),
    cardWhite = Color(0xFFFFFFFF),
    cardInnerRowBg = Color(0xFFF9F9FF),
    pastCardSurface = Color(0xFFF3F4F6),
    pastIconBoxBg = Color(0xFFE5E7EB),
    softSurfaceChip = Color(0xFFF1F3FF),
    safeGreen = Color(0xFF00873A), // WCAG AA 4.64:1 with white text
    safeGreenBright = Color(0xFF22C55E),
    safeGreenTint = Color(0xFFDCFCE7),
    safeGreenTintSoft = Color(0xFFD5FCE0),
    safeGreenDark = Color(0xFF006B2C),
    onSafeGreenTint = Color(0xFF006B2C),
    warnYellow = Color(0xFFFACC15),
    warnYellowTint = Color(0xFFFEF9C3),
    onYellowDark = Color(0xFF1F2937),
    onWarnYellowTint = Color(0xFF1F2937),
    streakBadgeBg = Color(0xFFFFE083),
    streakBadgeInk = Color(0xFF231B00),
    dangerRed = Color(0xFFDC2626), // WCAG AA 4.83:1 with white text
    dangerRedTint = Color(0xFFFEE2E2),
    onDangerRedTint = Color(0xFFB91C1C),
    modalScrim = Color(0x73141B2B),
    trafficHousing = Color(0xFF191F28),
    trafficHousingBorder = Color.Transparent,
    pillHousingDark = Color(0xFF293040),
    dotRed = Color(0xFFDA3437),
    dotYellow = Color(0xFFFED01B),
    dotGreen = Color(0xFF62DF7D),
    socketDim = Color(0xFF28303D),
    textPrimary = Color(0xFF141B2B),
    textSecondary = Color(0xFF3E4A3D),
    textMuted = Color(0xFF6B7280), // WCAG AA 4.60:1 on CanvasBg
    calendarSundayRed = Color(0xFFDC2626), // WCAG AA 4.83:1 on CardWhite
    calendarSaturdayBlue = Color(0xFF2563EB),
    borderSubtle = Color(0xFFE2E8E4),
    dividerSubtle = Color(0xFFEEF2EF),
    switchTrackOff = Color(0xFF7B8794), // WCAG 1.4.11 >= 3.4:1 on CanvasBg/CardWhite
    inputClearBg = Color(0xFFD8DFE8),
    inputClearIcon = Color(0xFF334155),
)

/**
 * Stitch PillLight Dark Mode Palette (`108e39dcf7c2441a8edd965a34f955f7`).
 */
val DarkYakColors = YakColorPalette(
    isDark = true,
    canvasBg = Color(0xFF0F141B),
    cardWhite = Color(0xFF18202B),
    cardInnerRowBg = Color(0xFF202A37),
    pastCardSurface = Color(0xFF141A22),
    pastIconBoxBg = Color(0xFF202A37),
    softSurfaceChip = Color(0xFF202A37),
    safeGreen = Color(0xFF15803D), // WCAG AA 5.02:1 with white text
    safeGreenBright = Color(0xFF22C55E),
    safeGreenTint = Color(0xFF133122),
    safeGreenTintSoft = Color(0xFF133122),
    safeGreenDark = Color(0xFF15803D),
    onSafeGreenTint = Color(0xFF4ADE80), // WCAG AA 8.09:1 on SafeGreenTint (#133122)
    warnYellow = Color(0xFFFACC15),
    warnYellowTint = Color(0xFF332B10),
    onYellowDark = Color(0xFF1F2937),
    onWarnYellowTint = Color(0xFFFACC15),
    streakBadgeBg = Color(0xFFFACC15),
    streakBadgeInk = Color(0xFF1F2937),
    dangerRed = Color(0xFFDC2626), // WCAG AA 4.83:1 with white text
    dangerRedTint = Color(0xFF38191D),
    onDangerRedTint = Color(0xFFFCA5A5), // WCAG AA 7.80:1 on DangerRedTint (#38191D)
    modalScrim = Color(0xA6000000),
    trafficHousing = Color(0xFF11161E),
    trafficHousingBorder = Color(0xFF2E3A4B),
    pillHousingDark = Color(0xFF11161E),
    dotRed = Color(0xFFEF4444),
    dotYellow = Color(0xFFFACC15),
    dotGreen = Color(0xFF22C55E),
    socketDim = Color(0xFF28303D),
    textPrimary = Color(0xFFF3F6FA),
    textSecondary = Color(0xFFA7B4C4),
    textMuted = Color(0xFF7B8899),
    calendarSundayRed = Color(0xFFF87171), // WCAG AA 6.18:1 on CardWhite (#18202B)
    calendarSaturdayBlue = Color(0xFF60A5FA), // WCAG AA 7.53:1 on CardWhite (#18202B)
    borderSubtle = Color(0xFF283342),
    dividerSubtle = Color(0xFF222C3A),
    switchTrackOff = Color(0xFF64748B), // WCAG 1.4.11 >= 3.4:1 on CanvasBg/CardWhite
    inputClearBg = Color(0xFF3B485B),
    inputClearIcon = Color(0xFFE2E8F0),
)

val LocalYakColors = staticCompositionLocalOf { LightYakColors }

@Composable
fun YakTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkYakColors else LightYakColors
    val materialColors = if (darkTheme) {
        darkColors(
            primary = palette.safeGreen,
            primaryVariant = palette.safeGreenDark,
            secondary = palette.warnYellow,
            background = palette.canvasBg,
            surface = palette.cardWhite,
            error = palette.dangerRed,
            onPrimary = Color.White,
            onSecondary = palette.onYellowDark,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onError = Color.White,
        )
    } else {
        lightColors(
            primary = palette.safeGreen,
            primaryVariant = palette.safeGreenDark,
            secondary = palette.warnYellow,
            background = palette.canvasBg,
            surface = palette.cardWhite,
            error = palette.dangerRed,
            onPrimary = Color.White,
            onSecondary = palette.onYellowDark,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onError = Color.White,
        )
    }
    CompositionLocalProvider(
        LocalYakColors provides palette,
        LocalContentColor provides palette.textPrimary,
    ) {
        MaterialTheme(
            colors = materialColors,
            content = content,
        )
    }
}

object YakColors {
    val CanvasBg: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.canvasBg
    val CardWhite: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.cardWhite
    val CardInnerRowBg: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.cardInnerRowBg
    val PastCardSurface: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.pastCardSurface
    val PastIconBoxBg: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.pastIconBoxBg
    val SoftSurfaceChip: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.softSurfaceChip
    val InputClearBg: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.inputClearBg
    val InputClearIcon: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.inputClearIcon
    val SafeGreen: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.safeGreen
    val SafeGreenBright: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.safeGreenBright
    val SafeGreenTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.safeGreenTint
    val SafeGreenTintSoft: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.safeGreenTintSoft
    val SafeGreenDark: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.safeGreenDark
    val OnSafeGreenTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.onSafeGreenTint
    val WarnYellow: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.warnYellow
    val WarnYellowTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.warnYellowTint
    val OnYellowDark: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.onYellowDark
    val OnWarnYellowTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.onWarnYellowTint
    val StreakBadgeBg: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.streakBadgeBg
    val StreakBadgeInk: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.streakBadgeInk
    val DangerRed: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dangerRed
    val DangerRedTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dangerRedTint
    val OnDangerRedTint: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.onDangerRedTint
    val ModalScrim: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.modalScrim
    val TrafficHousing: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.trafficHousing
    val TrafficHousingBorder: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.trafficHousingBorder
    val PillHousingDark: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.pillHousingDark
    val DotRed: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dotRed
    val DotYellow: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dotYellow
    val DotGreen: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dotGreen
    val SocketDim: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.socketDim
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.textMuted
    val CalendarSundayRed: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.calendarSundayRed
    val CalendarSaturdayBlue: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.calendarSaturdayBlue
    val BorderSubtle: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.borderSubtle
    val DividerSubtle: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.dividerSubtle
    val SwitchTrackOff: Color @Composable @ReadOnlyComposable get() = LocalYakColors.current.switchTrackOff
    val IsDark: Boolean @Composable @ReadOnlyComposable get() = LocalYakColors.current.isDark
}

object YakTestTags {
    const val PERMISSION_ALLOW_BTN = "permission_allow_btn"
    const val PERMISSION_SKIP_BTN = "permission_skip_btn"
    const val ALARM_NOTIFICATION_PERMISSION_DIALOG = "alarm_notification_permission_dialog"
    const val ALARM_NOTIFICATION_PERMISSION_SETTINGS_BTN = "alarm_notification_permission_settings_btn"
    const val ALARM_NOTIFICATION_PERMISSION_DISMISS_BTN = "alarm_notification_permission_dismiss_btn"

    const val HOME_TAKE_NOW_BTN = "home_take_now_btn"
    const val HOME_UNDO_DOSE_BTN_PREFIX = "home_undo_dose_btn_"
    const val HOME_REMAINING_TEXT = "home_remaining_text"
    const val HOME_SCAN_BTN = "home_scan_btn"
    const val HOME_ADD_SUPPLEMENT_BTN = "home_add_supplement_btn"
    const val HOME_SETTINGS_BTN = "home_settings_btn"
    const val HOME_EXPAND_DRUGS_BTN_PREFIX = "home_expand_drugs_btn_"
    const val HOME_DOSE_CARD_PREFIX = "home_dose_card_"
    const val HOME_DOSE_BAG_TITLE_PREFIX = "home_dose_bag_title_"
    const val HOME_DOSE_DRUG_ROW_PREFIX = "home_dose_drug_row_"
    const val HOME_DOSE_BAG_GROUP_PREFIX = "home_dose_bag_group_"
    const val HOME_EXPAND_BAG_GROUP_BTN_PREFIX = "home_expand_bag_group_btn_"
    const val HOME_OPEN_MONTHLY_CALENDAR_BTN = "home_open_monthly_calendar_btn"
    const val HOME_WEEKLY_DAY_PREFIX = "home_weekly_day_"
    const val HOME_CALENDAR_NOTICE = "home_calendar_notice"
    const val HOME_DUR_BANNER = "home_dur_banner"
    const val CALENDAR_BACK_BTN = "calendar_back_btn"
    const val CALENDAR_TODAY_BTN = "calendar_today_btn"
    const val CALENDAR_PREV_MONTH_BTN = "calendar_prev_month_btn"
    const val CALENDAR_NEXT_MONTH_BTN = "calendar_next_month_btn"
    const val CALENDAR_MONTH_LABEL = "calendar_month_label"
    const val CALENDAR_MONTH_PAGER = "calendar_month_pager"
    const val CALENDAR_DAY_PREFIX = "calendar_day_"
    const val CALENDAR_SLOT_PREFIX = "calendar_slot_"
    const val NAV_TAB_HOME = "nav_tab_home"
    const val NAV_TAB_CAMERA = "nav_tab_camera"
    const val NAV_TAB_MY_BAGS = "nav_tab_my_bags"

    const val CAMERA_SHUTTER_BTN = "camera_shutter_btn"
    const val CAMERA_CLOSE_BTN = "camera_close_btn"
    const val CAMERA_FLASH_BTN = "camera_flash_btn"
    const val CAMERA_GALLERY_BTN = "camera_gallery_btn"
    const val CAMERA_PERMISSION_BTN = "camera_permission_btn"
    const val CAMERA_ERROR_BANNER = "camera_error_banner"

    const val DUR_ROULETTE_STAGE = "dur_roulette_stage"
    const val DUR_SIGNAL_HEADLINE = "dur_signal_headline"
    const val DUR_TOOLTIP_BUBBLE = "dur_tooltip_bubble"
    const val DUR_SLOT_CHIP_PREFIX = "dur_slot_chip_"
    const val DUR_REGISTER_ALARMS_BTN = "dur_register_alarms_btn"
    const val DUR_REGISTER_ALL_WITH_CONFLICTS_BTN = "dur_register_all_with_conflicts_btn"
    const val DUR_INCLUDE_CONFLICT_DIALOG = "dur_include_conflict_dialog"
    const val DUR_INCLUDE_CONFLICT_CONFIRM_BTN = "dur_include_conflict_confirm_btn"
    const val DUR_INCLUDE_CONFLICT_CANCEL_BTN = "dur_include_conflict_cancel_btn"
    const val DUR_CONFLICT_CARD_PREFIX = "dur_conflict_card_"
    const val DUR_REMOVE_DRUG_BTN_PREFIX = "dur_remove_drug_btn_"
    const val DUR_EDIT_DRUG_BTN_PREFIX = "dur_edit_drug_btn_"
    const val DUR_UNVERIFIED_BADGE_PREFIX = "dur_unverified_badge_"
    const val DUR_MANUAL_BADGE_PREFIX = "dur_manual_badge_"
    const val DUR_DRUG_CLASS_CHIP_PREFIX = "dur_drug_class_chip_"
    const val DUR_RETRY_CAPTURE_BTN = "dur_retry_capture_btn"
    const val DUR_DISMISS_WITHOUT_ALARM_BTN = "dur_dismiss_without_alarm_btn"
    const val DUR_QUICK_ADD_BTN = "dur_quick_add_btn"
    const val DUR_ADD_DRUG_BTN = "dur_add_drug_btn"
    const val DUR_CUSTOM_SCHEDULE_BTN = "dur_custom_schedule_btn"
    const val DUR_MIXED_DOSAGE_BANNER = "dur_mixed_dosage_banner"
    const val DUR_MIXED_DOSAGE_INFO_BTN = "dur_mixed_dosage_info_btn"
    const val DUR_MIXED_DOSAGE_DIALOG = "dur_mixed_dosage_dialog"
    const val DUR_MIXED_DOSAGE_DIALOG_CONFIRM_BTN = "dur_mixed_dosage_dialog_confirm_btn"
    const val DUR_CAPTURED_BAG_PREVIEW_BTN = "dur_captured_bag_preview_btn"
    const val DUR_CAPTURED_BAG_DIALOG = "dur_captured_bag_dialog"
    const val DUR_CAPTURED_BAG_DIALOG_CLOSE_BTN = "dur_captured_bag_dialog_close_btn"
    const val DUR_CAPTURED_BAG_ZOOM_RESET_BTN = "dur_captured_bag_zoom_reset_btn"
    const val CUSTOM_SCHEDULE_BACK_BTN = "custom_schedule_back_btn"
    const val CUSTOM_SCHEDULE_START_TODAY_BTN = "custom_schedule_start_today_btn"
    const val CUSTOM_SCHEDULE_START_TOMORROW_BTN = "custom_schedule_start_tomorrow_btn"
    const val CUSTOM_SCHEDULE_START_CALENDAR_BTN = "custom_schedule_start_calendar_btn"
    const val CUSTOM_SCHEDULE_TODAY_PASSED_HINT = "custom_schedule_today_passed_hint"
    const val CUSTOM_SCHEDULE_DAYS_STEPPER = "custom_schedule_days_stepper"
    const val CUSTOM_SCHEDULE_UNLIMITED_TOGGLE = "custom_schedule_unlimited_toggle"
    const val CUSTOM_SCHEDULE_UNLIMITED_BANNER = "custom_schedule_unlimited_banner"
    const val CUSTOM_SCHEDULE_INTERVAL_STEPPER = "custom_schedule_interval_stepper"
    const val CUSTOM_SCHEDULE_DAILY_COUNT_STEPPER = "custom_schedule_daily_count_stepper"
    const val CUSTOM_SCHEDULE_TAB_PREFIX = "custom_schedule_tab_"
    const val CUSTOM_SCHEDULE_WEEKDAY_PREFIX = "custom_schedule_weekday_"
    const val CUSTOM_SCHEDULE_TIME_ROW_PREFIX = "custom_schedule_time_row_"
    const val CUSTOM_SCHEDULE_CALENDAR_DIALOG = "custom_schedule_calendar_dialog"
    const val CUSTOM_SCHEDULE_CALENDAR_MONTH_LABEL = "custom_schedule_calendar_month_label"
    const val CUSTOM_SCHEDULE_CALENDAR_PAGER = "custom_schedule_calendar_pager"
    const val CUSTOM_SCHEDULE_CALENDAR_PREV_BTN = "custom_schedule_calendar_prev_btn"
    const val CUSTOM_SCHEDULE_CALENDAR_NEXT_BTN = "custom_schedule_calendar_next_btn"
    const val CUSTOM_SCHEDULE_CALENDAR_DAY_PREFIX = "custom_schedule_calendar_day_"
    const val CUSTOM_SCHEDULE_CALENDAR_CLOSE_BTN = "custom_schedule_calendar_close_btn"
    const val CUSTOM_SCHEDULE_TIME_DIALOG = "custom_schedule_time_dialog"
    const val CUSTOM_SCHEDULE_TIME_SELECTED_TEXT = "custom_schedule_time_selected_text"
    const val CUSTOM_SCHEDULE_TIME_WHEEL_AMPM = "custom_schedule_time_wheel_ampm"
    const val CUSTOM_SCHEDULE_TIME_WHEEL_HOUR = "custom_schedule_time_wheel_hour"
    const val CUSTOM_SCHEDULE_TIME_WHEEL_MINUTE = "custom_schedule_time_wheel_minute"
    const val CUSTOM_SCHEDULE_TIME_CONFIRM_BTN = "custom_schedule_time_confirm_btn"
    const val CUSTOM_SCHEDULE_TIME_CANCEL_BTN = "custom_schedule_time_cancel_btn"
    const val CUSTOM_SCHEDULE_APPLY_BTN = "custom_schedule_apply_btn"
    const val PILL_ZOOM_RESET_BTN = "pill_zoom_reset_btn"

    const val SEARCH_INPUT = "search_input"
    const val SEARCH_CLEAR_BTN = "search_clear_btn"
    const val SEARCH_LOADING_DIALOG = "search_loading_dialog"
    const val SEARCH_LOADING_INDICATOR = "search_loading_indicator"
    const val LOADING_DIALOG = "yak_loading_dialog"
    const val SEARCH_DUPLICATE_NOTICE = "search_duplicate_notice"
    const val SEARCH_RESULT_ADD_PREFIX = "search_result_add_"
    const val SEARCH_MANUAL_ADD_BTN = "search_manual_add_btn"
    const val SEARCH_EMPTY_MANUAL_ADD_BTN = "search_empty_manual_add_btn"
    const val SEARCH_MANUAL_SHEET_INPUT = "search_manual_sheet_input"
    const val SEARCH_MANUAL_SHEET_CLEAR_BTN = "search_manual_sheet_clear_btn"
    const val SEARCH_MANUAL_SHEET_SUBMIT_BTN = "search_manual_sheet_submit_btn"
    const val SEARCH_MANUAL_SHEET_CLOSE_BTN = "search_manual_sheet_close_btn"
    const val SEARCH_CLOSE_BTN = "search_close_btn"
    const val BOTTOM_SHEET_SCRIM = "bottom_sheet_scrim"

    const val PILL_THUMBNAIL_ZOOM_BTN = "pill_thumbnail_zoom_btn"
    const val PILL_ZOOM_DIALOG = "pill_zoom_dialog"
    const val PILL_ZOOM_CLOSE_BTN = "pill_zoom_close_btn"

    const val MY_BAGS_ADD_SUPPLEMENT_TOP_BTN = "my_bags_add_supplement_top_btn"
    const val MY_BAGS_SETTINGS_BTN = "my_bags_settings_btn"
    const val MY_BAGS_ADD_FOLDER_BTN = "my_bags_add_folder_btn"
    const val MY_BAGS_FILTER_ALL = "my_bags_filter_all"
    const val MY_BAGS_FILTER_COMPLETED = "my_bags_filter_completed"
    const val MY_BAGS_FILTER_FOLDER_PREFIX = "my_bags_filter_folder_"
    const val MY_BAGS_EMPTY_SCAN_BTN = "my_bags_empty_scan_btn"
    const val MY_BAGS_EMPTY_QUICK_ADD_BTN = "my_bags_empty_quick_add_btn"
    const val MY_BAGS_CARD_PREFIX = "my_bags_card_"
    const val MY_BAGS_DUR_ICON_PREFIX = "my_bags_dur_icon_"
    const val MY_BAGS_EXPAND_DRUGS_BTN_PREFIX = "my_bags_expand_drugs_btn_"
    const val BAG_DETAIL_DUR_BANNER = "bag_detail_dur_banner"
    const val BAG_DETAIL_DUR_ALERT_ITEM_PREFIX = "bag_detail_dur_alert_item_"
    const val BAG_DETAIL_BACK_BTN = "bag_detail_back_btn"
    const val BAG_DETAIL_RENAME_BTN = "bag_detail_rename_btn"
    const val BAG_DETAIL_FOLDER_BTN = "bag_detail_folder_btn"
    const val BAG_DETAIL_ALARM_SWITCH = "bag_detail_alarm_switch"
    const val BAG_DETAIL_EDIT_SCHEDULE_BTN = "bag_detail_edit_schedule_btn"
    const val BAG_DETAIL_ADD_DRUG_BTN = "bag_detail_add_drug_btn"
    const val BAG_DETAIL_UNMERGE_BTN = "bag_detail_unmerge_btn"
    const val BAG_DETAIL_COMPLETE_BTN = "bag_detail_complete_btn"
    const val BAG_DETAIL_RESTORE_BTN = "bag_detail_restore_btn"
    const val BAG_DETAIL_DELETE_BTN = "bag_detail_delete_btn"
    const val BAG_DETAIL_RENAME_INPUT = "bag_detail_rename_input"
    const val BAG_DETAIL_RENAME_CLEAR_BTN = "bag_detail_rename_clear_btn"
    const val BAG_DETAIL_RENAME_SAVE_BTN = "bag_detail_rename_save_btn"
    const val BAG_DETAIL_FOLDER_CLOSE_BTN = "bag_detail_folder_close_btn"
    const val BAG_DETAIL_FOLDER_NONE_CHIP = "bag_detail_folder_none_chip"
    const val BAG_DETAIL_FOLDER_CHIP_PREFIX = "bag_detail_folder_chip_"
    const val BAG_DETAIL_FEEDBACK_BANNER = "bag_detail_feedback_banner"
    const val BAG_DETAIL_DELETE_CONFIRM_BTN = "bag_detail_delete_confirm_btn"
    const val BAG_DETAIL_DELETE_CANCEL_BTN = "bag_detail_delete_cancel_btn"
    const val BAG_DETAIL_REMOVE_DRUG_BTN_PREFIX = "bag_detail_remove_drug_btn_"
    const val BAG_DETAIL_REMOVE_DRUG_CONFIRM_BTN = "bag_detail_remove_drug_confirm_btn"
    const val BAG_DETAIL_REMOVE_DRUG_CANCEL_BTN = "bag_detail_remove_drug_cancel_btn"
    const val MY_BAGS_DRAG_HINT_BANNER = "my_bags_drag_hint_banner"
    const val MY_BAGS_DRAG_HINT_CLOSE_BTN = "my_bags_drag_hint_close_btn"
    const val MY_BAGS_FEEDBACK_BANNER = "my_bags_feedback_banner"

    const val FOLDER_SHEET_CONTAINER = "folder_sheet_container"
    const val FOLDER_NAME_INPUT = "folder_name_input"
    const val FOLDER_NAME_CLEAR_BTN = "folder_name_clear_btn"
    const val FOLDER_RECOMMEND_CHIP_PREFIX = "folder_recommend_chip_"
    const val FOLDER_CARD_ROW_PREFIX = "folder_card_row_"
    const val FOLDER_CREATE_SUBMIT_BTN = "folder_create_submit_btn"
    const val FOLDER_SHEET_CLOSE_BTN = "folder_sheet_close_btn"

    const val FOLDER_MANAGE_CLOSE_BTN = "folder_manage_close_btn"
    const val FOLDER_MANAGE_NAME_INPUT = "folder_manage_name_input"
    const val FOLDER_MANAGE_CLEAR_BTN = "folder_manage_clear_btn"
    const val FOLDER_MANAGE_SAVE_BTN = "folder_manage_save_btn"
    const val FOLDER_MANAGE_DELETE_BTN = "folder_manage_delete_btn"

    const val SETTINGS_BACK_BTN = "settings_back_btn"
    const val SETTINGS_SECTION_ALARM_ROW = "settings_section_alarm_row"
    const val SETTINGS_SECTION_PERMISSIONS_ROW = "settings_section_permissions_row"
    const val SETTINGS_SECTION_DISPLAY_DATA_ROW = "settings_section_display_data_row"
    const val SETTINGS_SECTION_APP_INFO_ROW = "settings_section_app_info_row"
    const val SETTINGS_FEEDBACK_BANNER = "settings_feedback_banner"
    const val SETTINGS_NOTIFICATION_ROW = "settings_notification_row"
    const val SETTINGS_BATTERY_ROW = "settings_battery_row"
    const val SETTINGS_CAMERA_ROW = "settings_camera_row"
    const val SETTINGS_THEME_OPTION_PREFIX = "settings_theme_option_"
    const val SETTINGS_RESET_DATA_ROW = "settings_reset_data_row"
    const val SETTINGS_PRIVACY_ROW = "settings_privacy_row"
    const val SETTINGS_DISCLAIMER_ROW = "settings_disclaimer_row"
    const val SETTINGS_VERSION_TEXT = "settings_version_text"
    const val SETTINGS_BATTERY_SHEET_OPEN_BTN = "settings_battery_sheet_open_btn"
    const val SETTINGS_SHEET_CLOSE_BTN = "settings_sheet_close_btn"
    const val SETTINGS_SHEET_CONFIRM_BTN = "settings_sheet_confirm_btn"
    const val SETTINGS_RESET_CONFIRM_DIALOG = "settings_reset_confirm_dialog"
    const val SETTINGS_RESET_CONFIRM_BTN = "settings_reset_confirm_btn"
    const val SETTINGS_RESET_CANCEL_BTN = "settings_reset_cancel_btn"

    const val SETTINGS_ALARM_MODE_PREFIX = "settings_alarm_mode_"
    const val SETTINGS_ALARM_RING_BEHAVIOR_PREFIX = "settings_alarm_ring_behavior_"
    const val SETTINGS_ALARM_SOUND_ROW = "settings_alarm_sound_row"
    const val SETTINGS_ALARM_SNOOZE_ROW = "settings_alarm_snooze_row"
    const val SETTINGS_ALARM_VIBRATE_SWITCH = "settings_alarm_vibrate_switch"
    const val SETTINGS_ALARM_BYPASS_SILENT_SWITCH = "settings_alarm_bypass_silent_switch"
    const val SETTINGS_ALARM_LOCKSCREEN_DRUGS_SWITCH = "settings_alarm_lockscreen_drugs_switch"
    const val SETTINGS_ALARM_EXACT_ALARM_ROW = "settings_alarm_exact_alarm_row"
    const val SETTINGS_ALARM_FULL_SCREEN_INTENT_ROW = "settings_alarm_full_screen_intent_row"
    const val SETTINGS_ALARM_SOUND_OPTION_PREFIX = "settings_alarm_sound_option_"
    const val SETTINGS_ALARM_DEVICE_RINGTONE_BTN = "settings_alarm_device_ringtone_btn"
    const val SETTINGS_ALARM_SNOOZE_OPTION_PREFIX = "settings_alarm_snooze_option_"

    const val ALARM_ALERT_ROOT = "alarm_alert_root"
    const val ALARM_ALERT_TIME_TEXT = "alarm_alert_time_text"
    const val ALARM_ALERT_DRUG_LIST = "alarm_alert_drug_list"
    const val ALARM_ALERT_LOCKED_MASK = "alarm_alert_locked_mask"
    const val ALARM_ALERT_REVEAL_DRUGS_BTN = "alarm_alert_reveal_drugs_btn"
    const val ALARM_ALERT_TAKE_NOW_BTN = "alarm_alert_take_now_btn"
    const val ALARM_ALERT_SNOOZE_CHIP_PREFIX = "alarm_alert_snooze_chip_"
    const val ALARM_ALERT_DISMISS_BTN = "alarm_alert_dismiss_btn"
    const val ALARM_ALERT_COMPLETED_BANNER = "alarm_alert_completed_banner"

    const val SETTINGS_DEBUG_MENU_ROW = "settings_debug_menu_row"

    const val DEBUG_BACK_BTN = "debug_back_btn"
    const val DEBUG_FEEDBACK_BANNER = "debug_feedback_banner"
    const val DEBUG_ALARM_FIRE_NOW_BTN = "debug_alarm_fire_now_btn"
    const val DEBUG_ALARM_DELAYED_5S_BTN = "debug_alarm_delayed_5s_btn"
    const val DEBUG_ALARM_OVERRIDE_PREFIX = "debug_alarm_override_"
    const val DEBUG_ALARM_OPEN_ALERT_BTN = "debug_alarm_open_alert_btn"
    const val DEBUG_ALARM_OPEN_LOCKED_ALERT_BTN = "debug_alarm_open_locked_alert_btn"
    const val DEBUG_ALARM_SOUND_PREVIEW_PREFIX = "debug_alarm_sound_preview_"
    const val DEBUG_ALARM_SOUND_STOP_BTN = "debug_alarm_sound_stop_btn"
    const val DEBUG_ALARM_REFRESH_BTN = "debug_alarm_refresh_btn"
    const val DEBUG_ALARM_RESYNC_BTN = "debug_alarm_resync_btn"
    const val DEBUG_ALARM_STOP_ALL_BTN = "debug_alarm_stop_all_btn"
    const val DEBUG_SEED_BASIC_BTN = "debug_seed_basic_btn"
    const val DEBUG_SEED_DUR_CONFLICT_BTN = "debug_seed_dur_conflict_btn"
    const val DEBUG_SEED_HISTORY_BTN = "debug_seed_history_btn"
    const val DEBUG_SEED_CLEAR_ALL_BTN = "debug_seed_clear_all_btn"
    const val DEBUG_PREVIEW_DUR_PREFIX = "debug_preview_dur_"
    const val DEBUG_PREVIEW_SPLASH_BTN = "debug_preview_splash_btn"
    const val DEBUG_PREVIEW_ONBOARDING_BTN = "debug_preview_onboarding_btn"
    const val DEBUG_ENV_PERM_PREFIX = "debug_env_perm_"
    const val DEBUG_SEND_NON_FATAL_BTN = "debug_send_non_fatal_btn"
    const val DEBUG_TRIGGER_CRASH_BTN = "debug_trigger_crash_btn"
    const val APP_TOAST_BANNER = "app_toast_banner"
}
