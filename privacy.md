---
layout: default
title: 개인정보처리방침 · Privacy Policy
permalink: /privacy
---

# 개인정보처리방침 (Privacy Policy)

**ZeroFriends**("운영자")는 모바일 애플리케이션 **약신호등(PillLight)**(`zero.pilllight`, Android · iOS, 이하 "앱")의 이용자 개인정보 보호를 중시하며, 「개인정보 보호법」 및 Apple App Store · Google Play 정책에 따라 아래와 같이 개인정보 처리 현황을 공개합니다.

- **시행일**: 2026년 12월 30일
- **대상 앱**: 약신호등 (PillLight) — Android · iOS (`zero.pilllight`)
- **문의처**: ZeroFriends ([zozero94@gmail.com](mailto:zozero94@gmail.com))
- **공개 URL**: [https://zozero94.github.io/Pill_Light/privacy](https://zozero94.github.io/Pill_Light/privacy)

---

## 1. 회원가입 없음 및 복약·건강정보 기기 내부 보관

1. 앱은 별도의 회원가입·로그인 기능을 제공하지 않으며, 이름·이메일·전화번호·계좌정보 등 이용자를 직접 식별할 수 있는 개인정보를 개발자 서버에 저장하지 않습니다.
2. 이용자가 등록한 약봉투, 복약 기록, 성분 목록, 알람 내역은 **이용자의 기기 내부 로컬 DB(Room)**에만 저장되며, 앱을 삭제하거나 앱 내 전체 데이터 초기화를 실행하면 기기에서 함께 삭제됩니다.
3. 기기 백업으로 인한 민감정보 외부 복제를 막기 위해 Android는 `android:allowBackup="false"`, iOS는 로컬 DB 파일에 `NSURLIsExcludedFromBackupKey` 설정을 적용하고 있습니다.
4. 약 이름·성분·처방 내역·촬영 사진은 `AnalyticsSanitizer` 필터를 거쳐 Firebase Analytics 및 Crashlytics 같은 외부 분석·크래시 서버로 전송되지 않습니다.

## 2. 약봉투 촬영 사진 일시 처리 및 국외 이전

- 이용자가 약봉투를 촬영하거나 사진을 선택하면, 약품 이름·복약 정보 텍스트 추출을 위해 원본 사진이 **Google LLC (Gemini API, 국외 서버 포함)**로 HTTPS 암호화 전송됩니다.
- 전송된 사진은 `store: false` 옵션으로 처리되어 서버에 저장되지 않으며, 텍스트 추출이 끝나는 즉시 폐기됩니다.
- 앱 내 촬영 안내 화면에서 환자 성명·주민등록번호 등 개인정보가 보이지 않도록 약품 목록만 촬영해 달라고 안내합니다.

## 3. 서버리스 API 보안 및 OCR 인식률 개선 (Cloudflare Workers · D1)

앱은 식약처 공공데이터 캐시 조회, 부정 호출 방지, 약봉투 OCR 인식률 개선을 위해 **Cloudflare, Inc. (Cloudflare Workers, D1)**를 이용합니다.

| 처리 항목 | 처리 내용 및 목적 | 보관 기간 |
|---|---|---|
| **비식별 설치 식별자(`X-Device-Id`) 및 IP 해시** | 모든 `/v1/*` API 요청 시 부정 호출 방지 및 일일 무료 스캔 한도 확인 | 처리 목적 달성 시까지(일일 한도·보안 제어) |
| **미매칭·자동·수동 교정 약 이름 문자열** | 개인정보 필터링을 거친 약 이름 후보 문자열만 저장하여 OCR 인식률 및 식약처 품목 매칭 품질 개선 | **최대 90일 보관 후 자동 파기** |
| **식약처 공공데이터 캐시** | 의약품 기본 정보·낱알 식별·병용금기(DUR) 데이터 빠른 응답 제공 | 개인정보 미포함 공공데이터 |

## 4. 기기 권한 사용

- **카메라 권한**: 약봉투·처방전 촬영으로 약품 이름을 인식할 때만 사용합니다.
- **알림 · 정확한 알람 · 잠금화면 알림 권한**: 설정한 복약 시간에 맞춰 알람을 울리고 알림을 표시하기 위해 사용합니다.
- **사진 라이브러리(선택 시)**: 이용자가 갤러리에서 약봉투 사진을 직접 선택할 때만 해당 이미지를 일시 읽어 처리합니다.

## 5. 광고·분석·진단 목적의 제3자 SDK 처리 항목

앱은 무료 서비스 운영과 오류 개선을 위해 아래와 같은 제3자(Google LLC) SDK를 사용합니다. **카메라 촬영 화면, DUR 판정 결과 화면, 전면 알람 화면에는 광고를 게재하지 않습니다.**

| SDK / 서비스 | 처리(수집) 정보 | 이용 목적 | 정책 링크 |
|---|---|---|---|
| **Google AdMob** | Android: 광고 식별자(`AD_ID`), 광고 노출·클릭 상호작용, 진단 정보, IP 기반 대략적 위치<br>iOS: 비추적 문맥 광고(`NSPrivacyTracking = false`, IDFA 추적 미사용) | 앱 내 하단 배너 광고 게재, 성과 측정, 부정 클릭 방지 | [Google 개인정보처리방침](https://policies.google.com/privacy) · [AdMob 데이터 공개](https://support.google.com/admob/answer/6128543) |
| **Firebase Analytics** | 화면 조회(`screen_view`), 약봉투 분석 분류 건수·성공률 등 비식별 앱 상호작용 정보 | 화면 흐름 및 인식 품질 통계 분석 | [Firebase 개인정보 및 보안](https://firebase.google.com/support/privacy) |
| **Firebase Crashlytics** | 비정상 종료 로그, 스택 트레이스, 진단 정보(`scan_stage`, `last_scan_error`), 기기 모델·OS·앱 버전 | 오류 원인 파악 및 앱 안정성 개선 | [Firebase 개인정보 및 보안](https://firebase.google.com/support/privacy) |

- 모든 데이터 전송은 HTTPS(TLS)로 암호화됩니다.
- iOS에서는 IDFA 맞춤형 광고 추적을 사용하지 않으므로 App Tracking Transparency(ATT) 팝업을 요청하지 않습니다. 추후 맞춤형 광고를 도입할 경우 사전 동의(ATT)와 함께 본 방침을 갱신합니다.

## 6. 데이터 출처 및 의학 면책 고지

- 본 앱은 질병의 진단·치료·예방을 위한 의료기기가 아닙니다.
- 의약품 기본 정보·낱알 식별·병용금기(DUR) 데이터는 식품의약품안전처 공공데이터를 기반으로 제공합니다.
- 사진 인식 결과와 복용 알림 추천은 참고용 정보이며 오인식 가능성이 있습니다. 정확한 복용량과 병용 가능 여부는 처방 의사 또는 조제 약사와 반드시 상담하세요.

## 7. 이용자 권리 및 제어 방법

- **복약 데이터 삭제**: 앱 내 `설정`의 전체 데이터 초기화 기능을 실행하거나 앱을 삭제하면 기기 내부 DB의 모든 복약 기록이 즉시 삭제됩니다.
- **광고 식별자 제어 (Android)**: `설정 > Google > 광고`에서 광고 ID를 재설정하거나 삭제할 수 있습니다.
- **iOS 추적 설정**: 현재 버전은 맞춤형 광고 추적을 사용하지 않습니다(`NSPrivacyTracking = false`).

## 8. 개인정보처리방침 변경 및 문의

본 방침이 법령이나 SDK·처리 항목 변경에 따라 수정되는 경우 본 페이지([https://zozero94.github.io/Pill_Light/privacy](https://zozero94.github.io/Pill_Light/privacy))를 통해 공지합니다.

- **운영자 / 개인정보 보호 문의**: ZeroFriends — [zozero94@gmail.com](mailto:zozero94@gmail.com)

---

# Privacy Policy (English)

**ZeroFriends** ("Operator") explains how **PillLight (약신호등)** (`zero.pilllight`, Android & iOS, the "App") handles user data in accordance with the Korean Personal Information Protection Act and Apple App Store / Google Play policies.

- **Effective Date**: December 30, 2026
- **App**: PillLight (약신호등) — Android & iOS (`zero.pilllight`)
- **Contact**: ZeroFriends ([zozero94@gmail.com](mailto:zozero94@gmail.com))
- **Public URL**: [https://zozero94.github.io/Pill_Light/privacy](https://zozero94.github.io/Pill_Light/privacy)

## 1. No Account & Local-Only Medication Data
- The App does not require registration or login and does not store directly identifiable personal data (name, email, phone number) on developer-operated servers.
- Medication bags, dose logs, ingredient lists, and alarm schedules remain **strictly on your device** in a local Room database and are removed when you reset data in Settings or uninstall the App.
- Device backup of sensitive health records is disabled (`android:allowBackup="false"` on Android; `NSURLIsExcludedFromBackupKey` on iOS).
- Drug names, ingredients, prescription details, and photos are never sent to analytics or crash reporting servers (`AnalyticsSanitizer`).

## 2. Temporary Processing & International Transfer of Bag Photos
- When you capture or select a medication bag photo, it is transmitted over HTTPS to **Google LLC (Gemini API, including overseas servers)** solely to extract drug names and dosing text.
- Photos are processed with `store: false`, are not retained on the server, and are discarded immediately after text extraction.
- The capture screen asks users to photograph only the medication list and avoid including personal identifiers such as patient names or national ID numbers.

## 3. Serverless API Security & OCR Improvement (Cloudflare Workers · D1)
- **Cloudflare, Inc. (Cloudflare Workers, D1)** handles public MFDS drug catalog caching, abuse prevention, and OCR matching quality improvement.
- **Anonymous install identifier (`X-Device-Id`) and hashed IP**: Used on `/v1/*` requests to prevent abuse and enforce daily free scan quotas.
- **Filtered unmatched, auto-corrected, and manually corrected drug name strings**: Stored without personal identifiers in Cloudflare D1 for **up to 90 days** to improve OCR recognition accuracy, then purged.

## 4. Device Permissions
- **Camera**: Used solely to capture medication bag photos for text recognition.
- **Notifications, Exact Alarms & Lock-Screen Alerts**: Used solely to deliver scheduled medication reminders.
- **Photo Library (optional)**: Used only when you explicitly pick an existing bag photo for recognition.

## 5. Third-Party SDKs (Ads, Analytics & Crash Diagnostics)
No ads are displayed on the camera capture screen, DUR result screen, or full-screen alarm screen.
- **Google AdMob**: Android uses advertising ID (`AD_ID`), ad interaction, diagnostics, and coarse IP-based location for banner ads and fraud prevention. iOS serves non-tracking contextual ads (`NSPrivacyTracking = false`, no IDFA tracking).
- **Firebase Analytics**: Collects non-identifiable interaction events (such as `screen_view` and scan outcome counts) to improve usability and recognition quality.
- **Firebase Crashlytics**: Collects crash logs, stack traces, diagnostic metadata (`scan_stage`, `last_scan_error`), and device/OS/app version info to fix stability issues.

All network traffic is encrypted via HTTPS (TLS). See [Google Privacy Policy](https://policies.google.com/privacy), [AdMob Data Disclosure](https://support.google.com/admob/answer/6128543), and [Firebase Privacy and Security](https://firebase.google.com/support/privacy).

## 6. Data Source & Medical Disclaimer
- This App is not a medical device for diagnosing, treating, or preventing disease.
- Drug details, pill identification, and DUR interaction checks are based on public data from the Ministry of Food and Drug Safety (MFDS).
- OCR results and alarm suggestions are for reference only; always consult your prescribing doctor or pharmacist for accurate dosing and interaction advice.

## 7. User Controls & Contact
- **Delete medication data**: Use the full data reset option in App Settings or uninstall the App.
- **Android Advertising ID**: Reset or delete it in `Settings > Google > Ads`.
- **iOS Tracking**: Currently unused (`NSPrivacyTracking = false`).
- **Contact**: ZeroFriends — [zozero94@gmail.com](mailto:zozero94@gmail.com)
