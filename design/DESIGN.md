# 약신호등 (PillLight) Design System v1.0

> Stitch Project ID: `18409014980397538922` (`projects/18409014980397538922`)
> Stitch Design System Asset: `assets/17367960725714844189`
> Scope: 1차 출시(MVP) — 약봉투 촬영 DUR 신호등 + 원클릭 복약 알리미 (약사 질문 커뮤니티 2차 분리)

---

## 1. Design Philosophy

- **Toss-style One-Click UX:** 1 screen = 1 primary action. Zero unnecessary form inputs. Use a large sticky bottom CTA (`56px` height, `16px` corner radius) and high-contrast scannable cards (`20px` corner radius, `20px` internal padding) with generous whitespace.
- **Duolingo-style Tactile Motion (Lottie / Compottie KMP):** Reserve a dedicated top-center Hero Motion Slot (`240x110dp` horizontal traffic light ratio) on DUR result and medication-completion screens, plus the horizontal 1-capsule splash (`core/designsystem/src/commonMain/composeResources/files/yak_signal_splash.json`), rendered via pure-Kotlin `Compottie` with zero watermarks.

---

## 2. Color Tokens (Light Mode Primary)

| Role | Token | Hex | Usage | Contrast Rule |
|---|---|---|---|---|
| **Canvas / App Background** | `surface-bg` | `#F7FAF8` | Screen background | Pair with `#111827` dark text |
| **Card / Sheet Surface** | `surface-card` | `#FFFFFF` | Drug cards, bottom sheets, summary containers | Subtle `#E5E7EB` 1px border or soft elevation |
| **Primary / Safe Green** | `primary-green` | `#16A34A` | Primary CTA (`약봉투 찍기`, `복용 완료`), DUR **안전** signal | White text `#FFFFFF` on `#16A34A` |
| **Safe Tint** | `primary-green-soft` | `#DCFCE7` | Safe status banner/chip background | Dark green/charcoal text `#111827` |
| **Secondary / Caution Yellow** | `signal-yellow` | `#FACC15` | DUR **성분중복·주의** signal, next-dose alarm badge | **MANDATORY dark charcoal `#1F2937` text on yellow** (never white text) |
| **Caution Tint** | `signal-yellow-soft` | `#FEF9C3` | Caution card highlight background | Dark charcoal text `#1F2937` |
| **Tertiary / Danger Coral** | `signal-red` | `#EF4444` | DUR **병용금기** alert badge only (sparing use) | White text `#FFFFFF` on `#EF4444` |
| **Danger Tint** | `signal-red-soft` | `#FEE2E2` | Contraindication warning banner background | Dark text `#111827` |
| **Text Primary** | `text-primary` | `#111827` | Headings, drug names, primary body | High readability |
| **Text Secondary** | `text-secondary` | `#4B5563` | Supporting descriptions, dosage metadata | Secondary hierarchy |
| **Text Caption / Disclaimer** | `text-muted` | `#6B7280` | Medical disclaimer footer, timestamps | Low emphasis |
| **Border / Divider** | `border-subtle` | `#E5E7EB` | Card dividers, inactive pill outlines | Subtle separation |

---

## 3. Typography & Shape

- **Headline / Numbers:** `Plus Jakarta Sans` paired with `Pretendard` / `Noto Sans KR` (`24–28px`, Bold `700`, letter-spacing `-0.02em`).
- **Card Title / Drug Name:** `18–20px`, Bold `700`, `#111827` for instant pharmacy-bag verification.
- **Body / Easy 1-Line Efficacy:** `15–16px`, Medium `500`, line-height `1.5`.
- **Caption / Disclaimer:** `12px`, Regular `400`, `#6B7280`.
- **Corner Radius:** Soft tactile rounding (`12px` base / `16px` buttons / `20px` cards / full pill chips). Minimum touch target height `56px` for primary CTAs.

---

## 4. Layout, Ad & Safety Rules (MVP)

- **Navigation:** 3 tabs (`홈·알리미`, `약봉투 찍기`, `내 약봉투`) on main reminder/bag screens; fullscreen capture and DUR result screens omit the bottom bar.
- **Hero Motion Slot:** Top-center `240x110dp` horizontal frame reserved for Lottie (`Compottie`) traffic-light and streak animations (`core/designsystem/src/commonMain/composeResources/files/yak_signal_splash.json` for splash).
- **Banner Ad Placement:** 1.0.0 launches ad-free on Android & iOS. In 1.0.1, introduce native banner ads on Home/Reminder (fixed bottom), My Bags (fixed bottom), and Monthly Calendar (inline bottom). **Strictly omitted** on camera capture, DUR result, and fullscreen alarm screens.
- **Medical Disclaimer Footer:** Persistent subtle footer on DUR result screens:
  > 식약처 공공데이터 기반 참고 정보이며, 정확한 복약 지도는 의사·약사와 상담하세요.
