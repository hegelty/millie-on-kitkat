# 밀리 e-ink 2.14.3.0의 Android 4.4·5.1 실행 시험

2026-12-07에 Android API 19·22에서 ARMv7 실행을 시험하고, 공식 최소 사양인 API 23에서 원본의 실행 결과를 비교했습니다. **최소 API만 19로 낮추면 설치까지 가능했지만 두 환경 모두 로그인 화면 전에 종료됐습니다.** 2.14.3.0을 구형 기기 지원 버전으로 판정하기에는 Android 런타임과 네이티브 라이브러리 호환성 작업이 더 필요합니다.

공식 원본은 패키지 `kr.co.millie.eink`, 버전 코드 232, 최소 API 23, 대상 API 31이며 ARMv7 라이브러리를 포함합니다. 원본 APK의 SHA-256은 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`입니다. [공식 APK](https://apis.millie.co.kr/v1/download/apk/millie-app-2.14.3.0.apk)

| 환경 | 원본 설치 | 최소 API를 19로 낮춘 시험본 |
| --- | --- | --- |
| Android 4.4 / API 19 / ARMv7 | `INSTALL_FAILED_OLDER_SDK` | 설치 성공. 시작 중 `libsqlcipher.so`가 `sigfillset` 심볼을 찾지 못해 로드에 실패했습니다. 이어 같은 프로세스의 메인 스레드에서 `java.util.Locale.toLanguageTag` 호출이 `NoSuchMethodError`로 끝났으며 시스템에 앱 종료 대화상자가 나타났습니다. |
| Android 5.1 / API 22 / ARMv7 | `INSTALL_FAILED_OLDER_SDK` | 설치 성공. `SplashActivity` 생성 중 `androidx.lifecycle.SavedStateHandleSupport.createSavedStateHandle`에 필요한 `SAVED_STATE_REGISTRY_OWNER_KEY`가 없어 `IllegalArgumentException`이 발생했습니다. Hilt의 ViewModel 생성 호출이 기록됐고 앱 프로세스가 종료됐습니다. |
| Android 6.0 / API 23 | 설치 성공. 원본을 두 번 실행해 매회 65초 관찰했습니다. 두 번 모두 전면 액티비티가 `.user.LoginActivity`이고 화면에 로그인 문구가 표시됐습니다. | 시험 대상은 공식 원본이었습니다. |

시험에는 계정이 없는 에뮬레이터를 사용했습니다. 원본과 시험본을 항목별로 비교해 서명 파일 외에는 매니페스트의 최소 API 정수 한 바이트만 달라졌음을 확인했습니다. 시험본은 임시 키로 서명했고 v1·v2·v3 서명을 검증했습니다. 앱 DEX, 리소스, 네이티브 라이브러리와 보호 기능은 원본 상태에서 실행했습니다.

API 19에서 관찰한 네이티브 로드 실패와 Java의 치명적 예외는 별도 사건입니다. API 22 결과는 이 시험본이 처음 중단된 위치를 보여 줍니다. API 23에서 확인한 범위는 로그인 화면까지입니다. 계정 로그인·도서 다운로드·독서는 시험하지 않았습니다.
