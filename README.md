# 사주 오행 퍼즐 · 호쿠 (`com.openhandworld.sajuohaeng`)

사주 오행 퍼즐 · 호쿠 v4.1 · Android WebView 앱 + AdMob 배너·전면·보상형 광고 + GitHub Actions 자동 `.aab` 빌드

| 항목 | 값 |
| --- | --- |
| 패키지 | `com.openhandworld.sajuohaeng` |
| 앱 이름 | 사주 오행 퍼즐 · 호쿠 |
| 버전 | 1.0.0 (versionCode 1) |
| minSdk / targetSdk | 24 / 36 |
| 광고 | Google Mobile Ads 25.6.0 — 하단 배너 · 전면(운세 카드 확인 후 ‘다음 스테이지’ 클릭 시점, 120초 쿨다운·세션당 2회) · 보상형(오행 2배·스페셜 카드·이동 +5 이어하기) |
| 화면 | `app/src/main/assets/index.html` (단일 파일, 오프라인 동작 · v4.1) |
| 개인정보처리방침 | https://hwangwooil1026.github.io/saju-ohaeng-puzzle-android/ (`docs/index.html`, GitHub Pages) |

## 폴더 구조

```
SajuOhaengApp/
├─ .github/workflows/build-aab.yml   # push/수동 실행 시 .aab 생성
├─ app/
│  ├─ build.gradle.kts               # 앱 설정·서명·의존성
│  ├─ proguard-rules.pro
│  └─ src/main/
│     ├─ AndroidManifest.xml
│     ├─ assets/index.html           # 사주 오행 퍼즐 · 호쿠 v4.1 (게임·사주 HTML과 동일)
│     ├─ java/com/openhandworld/sajuohaeng/MainActivity.kt
│     └─ res/ (layout·values·mipmap·drawable)
├─ docs/index.html                   # 개인정보처리방침 (한국어/English, GitHub Pages)
├─ store-assets/                     # 아이콘 512·1080, 피처 그래픽 1024×500
├─ build.gradle.kts
├─ settings.gradle.kts
├─ gradle.properties
└─ gradle/wrapper/gradle-wrapper.properties
```

## 1) `.aab` 자동 빌드

- `main`에 push → 워크플로가 자동 실행됩니다.
- 수동 실행: 저장소 → **Actions** → **Build AAB** → **Run workflow** → `release` 선택.
- 끝나면 실행 화면 아래 **Artifacts**에서 `SajuOhaengApp-aab-<번호>.zip`을 내려받고, 압축을 풀면 `app-release.aab`가 나옵니다.
- GitHub Secrets(`KEYSTORE_BASE64`·`KEYSTORE_PASSWORD`·`KEY_ALIAS`·`KEY_PASSWORD`)가 없으면 디버그 키로 빌드됩니다 → 업로드 전 공용 업로드 키(`openhandworld-upload.jks`, alias `upload`)로 `jarsigner` 재서명합니다.

## 2) AdMob ID (2026-12-26 발급·반영 완료)

AdMob 계정 `hwangwooil203@gmail.com` · 게시자 ID `pub-2976640665747851` · 앱 `사주 오행 퍼즐 · 호쿠`(Android, 스토어 미등록)

| 용도 | 광고 단위 이름 | ID |
| --- | --- | --- |
| 앱 ID | — | `ca-app-pub-2976640665747851~1076185894` |
| 하단 배너 | `saju_ohaeng_bottom_banner` | `ca-app-pub-2976640665747851/1044075504` |
| 전면 | `saju_ohaeng_next_stage_interstitial` | `ca-app-pub-2976640665747851/4408605446` |
| 보상형 | `saju_ohaeng_reward_ohang_double` (리워드: 기운 포인트 ×1) | `ca-app-pub-2976640665747851/7389992003` |

값은 `app/src/main/res/values/strings.xml`의 `admob_app_id`·`banner_ad_unit_id`·`interstitial_ad_unit_id`·`rewarded_ad_unit_id`에 들어 있습니다.
테스트 기기에서 실제 ID로 광고를 클릭하면 무효 트래픽으로 계정이 정지될 수 있으니, 동작 테스트는 Google 테스트 ID(`ca-app-pub-3940256099942544~3347511713` 등)로만 하세요.

## 3) 게임 HTML ↔ Android 브리지 (`window.AndroidBridge`)

`MainActivity.kt`의 `GameBridge`가 페이지의 `Ads` 객체와 아래 이름으로 연결됩니다.

| JS 호출 | 네이티브 동작 |
| --- | --- |
| `AndroidBridge.showBanner()` | 하단 `AdView` 로드 (앱 시작 시 1회, 로비 진입 시 JS가 호출) |
| `AndroidBridge.showInterstitial()` | 준비된 전면 광고 표시 (JS: 120초 쿨다운·세션 2회, 네이티브: 최소 60초 간격) |
| `AndroidBridge.showRewarded(reason)` | 보상형 광고 표시 → 끝까지 보면 `window.onAdReward(reason)`, 취소·실패 시 `window.onAdDismissed()` 호출 |
| `AndroidBridge.openExternal(url)` | 개인정보처리방침 등 외부 링크를 기본 브라우저로 열기 |
| `AndroidBridge.exitApp()` | 로비 루트에서 뒤로가기 → `finish()` |

`reason` 값: `double`(오행 2배) · `specialCard`(스페셜 운세 카드) · `moves5`(이동 +5 이어하기).
뒤로가기: WebView `goBack()` → 페이지 `popstate` 핸들러가 오버레이 닫기 → 로비 이동 → 맨 끝에서 `exitApp()` 순으로 처리합니다.

## 4) 개인정보처리방침 (GitHub Pages)

`docs/index.html`을 GitHub Pages(`main` / `docs`)로 공개하면 https://hwangwooil1026.github.io/saju-ohaeng-puzzle-android/ 에 게시됩니다.
게임 로비 하단의 **개인정보처리방침** 링크(`data-ext-url`)가 이 주소를 가리킵니다.

## 5) 빌드 기록

- 2026-12-26 GitHub Actions **Build AAB** run #1(`51811917328`) 성공 — 아티팩트 `SajuOhaengApp-aab-1`(app-release.aab 6.8MB, 디버그 서명)
- 공용 업로드 키(`openhandworld-upload.jks`, alias `upload`)로 재서명한 Play 업로드용 번들: `SajuOhaengApp-v1.0.0-signed.aab` (6.7MB, `bundletool validate` 통과, 서명자 SHA-256 `13:A7:A9:2D:…:04:21:79`)
