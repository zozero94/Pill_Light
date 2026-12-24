package zero.friends.pilllight.core.designsystem

import androidx.compose.ui.graphics.Color

object YakColors {
    val CanvasBg = Color(0xFFF7FAF8)
    val CardWhite = Color(0xFFFFFFFF)
    val SafeGreen = Color(0xFF00873A) // WCAG AA 4.64:1 with white text
    val SafeGreenBright = Color(0xFF22C55E)
    val SafeGreenTint = Color(0xFFDCFCE7)
    val SafeGreenTintSoft = Color(0xFFD5FCE0)
    val SafeGreenDark = Color(0xFF006B2C)
    val WarnYellow = Color(0xFFFACC15)
    val WarnYellowTint = Color(0xFFFEF9C3)
    val OnYellowDark = Color(0xFF1F2937)
    val DangerRed = Color(0xFFDC2626) // WCAG AA 4.83:1 with white text
    val DangerRedTint = Color(0xFFFEE2E2)
    val TrafficHousing = Color(0xFF191F28)
    val PillHousingDark = Color(0xFF293040)
    val DotRed = Color(0xFFDA3437)
    val DotYellow = Color(0xFFFED01B)
    val DotGreen = Color(0xFF62DF7D)
    val SocketDim = Color(0xFF28303D)
    val TextPrimary = Color(0xFF141B2B)
    val TextSecondary = Color(0xFF3E4A3D)
    val TextMuted = Color(0xFF6B7280) // WCAG AA 4.60:1 on CanvasBg
    val BorderSubtle = Color(0xFFE2E8E4)
    val DividerSubtle = Color(0xFFEEF2EF)
}

object YakTestTags {
    const val PERMISSION_ALLOW_BTN = "permission_allow_btn"
    const val PERMISSION_SKIP_BTN = "permission_skip_btn"

    const val HOME_TAKE_NOW_BTN = "home_take_now_btn"
    const val HOME_REMAINING_TEXT = "home_remaining_text"
    const val HOME_SCAN_BTN = "home_scan_btn"
    const val HOME_ADD_SUPPLEMENT_BTN = "home_add_supplement_btn"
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
    const val DUR_CONFLICT_CARD_PREFIX = "dur_conflict_card_"
    const val DUR_REMOVE_DRUG_BTN_PREFIX = "dur_remove_drug_btn_"
    const val DUR_RETRY_CAPTURE_BTN = "dur_retry_capture_btn"
    const val DUR_DISMISS_WITHOUT_ALARM_BTN = "dur_dismiss_without_alarm_btn"
    const val DUR_QUICK_ADD_BTN = "dur_quick_add_btn"
    const val PILL_ZOOM_RESET_BTN = "pill_zoom_reset_btn"

    const val SEARCH_INPUT = "search_input"
    const val SEARCH_RESULT_ADD_PREFIX = "search_result_add_"
    const val SEARCH_CLOSE_BTN = "search_close_btn"

    const val PILL_THUMBNAIL_ZOOM_BTN = "pill_thumbnail_zoom_btn"
    const val PILL_ZOOM_DIALOG = "pill_zoom_dialog"
    const val PILL_ZOOM_CLOSE_BTN = "pill_zoom_close_btn"
}
