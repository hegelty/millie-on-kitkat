# Millie e-ink patches 0.3.0

2026-12-13 재배포판입니다. 이전 0.3.x를 교체했습니다. **2.4.0.0 정식 지원**과 **2.14.3.0 실험 지원**을 ReVanced와 Morphe Desktop에서 제공합니다. 원본 APK와 계정 정보는 포함하지 않습니다.

## 파일 선택

| 가지고 있는 APK | 사용할 파일 이름 | 설명 |
| --- | --- | --- |
| 공식 2.4.0.0 | `millie-eink-patches-0.3.0` | KitKat TLS와 EPUB touch 기본 활성화. Manager 피드도 이 버전을 제공합니다. |
| 공식 2.14.3.0 | `millie-eink-2.14.3-reader-experiment` | 로그인부터 서재·EPUB까지 통합한 실험판입니다. 기존 시험판이 필요 없습니다. |
| 예전 로컬 `columns` 시험판 | `millie-eink-2.14.3-epub-update` | 같은 통합판으로 갱신합니다. 공식 원본에는 사용할 수 없습니다. |

ReVanced CLI 6.0.0은 `.rvp`, Morphe Desktop 2.6.3은 `.mpp` 한 개만 선택하세요. 같은 이름의 예전 파일은 새 `SHA256SUMS-0.3.0.txt`와 대조하세요. 2.14.3 실험 패치는 직접 선택해야 합니다. Morphe에서는 미서명으로 내보낸 뒤 Android SDK로 ZIP 정렬과 v1 서명을 진행하세요. 기존 설치를 갱신하려면 같은 서명 키가 필요합니다.

[원본 확인과 적용 방법](https://github.com/hegelty/millie-on-kitkat/blob/v0.3.0/revanced/experimental/kitkat2143/bundles/README.md) · [2.4 설치 안내](https://github.com/hegelty/millie-on-kitkat/blob/v0.3.0/README.md)

## 2.14.3 실험 범위

- Android 4.4.2 ARMv7용 SQLCipher, Conscrypt, 재서명 호환, VM 안전 모드, AndroidX·Room, 로그인 화면·키 생성, 한글과 표지, EPUB 열람·배치·페이지 전환·파일 캐시 최적화를 포함합니다. 키 실패 진단 화면과 시험 전용 설치 속성은 제외했습니다.
- **키 보호가 약해집니다.** API 19에서 AndroidKeyStore와 RSA 2048을 사용합니다. 원본의 복호화 전용 용도, 다이제스트와 패딩 제한을 시스템에서 동일하게 강제할 수 없으며 같은 UID의 코드가 키로 서명할 수 있습니다. 시험용 계정을 권장합니다. 로그인·구독·도서 이용 권한이 필요합니다.
- 검색 WebView의 쿠키 설정을 생략하므로 검색 기능은 제한될 수 있습니다. 카르타 G 실기기와 모바일 Manager의 2.14.3 동작은 확인하지 않았습니다.

## 검증 결과

- 2.14.3의 두 입력과 두 패처 조합 모두 서명 외 1,363개 항목이 같은 통합 APK와 일치했습니다. API 19 서명과 정렬, 중복 적용 거부를 검사했습니다.
- 이번 통합 APK를 빈 API 19 ARMv7 AVD에 새로 설치해 원래 런처로 시작했습니다. 재실행 후 64초간 로그인 화면을 확인했습니다. 합성 로그인 1회에서 앱의 거절 안내와 앱 UID의 TCP 송신 3,304바이트·수신 6,735바이트 증가를 관찰했습니다.
- 실제 계정 로그인·세션 복원·서재 및 43장 EPUB 열람은 이전 시험판에서 검증했습니다. 카르타 G 사양 AVD의 기존 측정은 서재 탭부터 배치 완료 45.034초, 터치 6회 평균 270.7ms였습니다. 이번 통합 APK에서 실제 계정과 속도는 재검증하지 않았습니다.

[실험 기록](https://github.com/hegelty/millie-on-kitkat/blob/v0.3.0/revanced/experimental/kitkat2143/README.md)
