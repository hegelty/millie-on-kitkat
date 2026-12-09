# KitKat의 Locale 호환 호출 비교

Android 4.4 / API 19 / ARMv7에서 ICU4J 4.8.1.1을 같은 Dalvik 프로세스에 넣고 두 호출을 비교했습니다. 플랫폼의 `java.util.Locale.toLanguageTag()`는 여전히 `NoSuchMethodError`를 냈습니다. `ULocale.forLocale(locale).toLanguageTag()`를 명시적으로 호출하면 다음 다섯 입력의 결과가 JDK의 `Locale.toLanguageTag()` 결과와 일치했습니다.

| 입력 | 결과 |
| --- | --- |
| 한국어, 한국 | `ko-KR` |
| 영어, 미국 | `en-US` |
| 독일어, 독일, 변형 1901 | `de-DE-1901` |
| 이전 언어 코드 iw, 이스라엘 | `he-IL` |
| 루트 로케일 | `und` |

## 실행

API 19 시험 기기, JDK 17 이상, Android SDK Platform 35, Build Tools 35.0.0과 PATH에 있는 `adb`가 필요합니다. `ANDROID_HOME`을 SDK 경로로 설정하고 저장소 루트에서 실행합니다.

```sh
bash revanced/experimental/kitkat2143/locale/run.sh DEVICE_SERIAL
```

실험은 ICU4J의 고정 버전을 Maven Central에서 받아 SHA-256을 검사합니다. 이미 받은 JAR을 사용하려면 `ICU_JAR`에 경로를 지정합니다. 밀리 APK 없이 실행할 수 있습니다. [사용한 ICU4J](https://repo.maven.apache.org/maven2/com/ibm/icu/icu4j/4.8.1.1/)

## 밀리 2.14.3.0에서의 의미

최소 API만 19로 낮춘 2.14.3.0의 시작 화면에서 `AppCompatDelegateImpl.getConfigurationLocales`가 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`를 통해 플랫폼 메서드를 호출해 종료됐습니다. 공식 원본에 표시된 AppCompat 버전은 1.7.1입니다. 원본의 루트 DEX는 `classes.dex` 하나이고, 메서드 참조 1,053개 중 이 플랫폼 메서드의 참조는 0개였습니다. 호출한 AppCompat 클래스의 디스크립터도 이 DEX에서 발견되지 않았습니다.

같은 API 19 에뮬레이터에 같은 키로 서명한 두 시험본을 각기 새로 설치해 비교했습니다. 두 시험본의 비서명 항목 중 차이는 ARMv7 SQLCipher 라이브러리 한 파일이었습니다. 원래 라이브러리는 `sigfillset` 심볼을 찾지 못했고, KitKat용으로 다시 빌드한 라이브러리는 Dalvik의 공유 라이브러리 추가에 성공했습니다. 두 시험본 모두 같은 AppCompat 메서드에서 `NoSuchMethodError`로 종료됐습니다.

공개 AppCompat 1.7.1 소스의 같은 메서드에는 API 21 미만에서 `LocaleListCompat.create(conf.locale)`를 사용하는 경로가 있습니다. 전체 앱 실험은 배포본에서 API 21 경로가 호출됐다는 점을 확인했습니다. 배포 빌드가 해당 경로에 도달한 구체적인 이유는 미확인입니다. 독립 예제에서 성공한 ICU 호출을 전체 앱에서도 사용하려면 해당 호출부에서 대체 경로를 선택해야 합니다. [AppCompat 1.7.1 소스](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.7.1/appcompat-1.7.1-sources.jar)

### 공개 설정과 빌드 최소 API 비교

AppCompat 1.7.1의 `updateAppConfiguration`은 앱 언어를 따로 지정하지 않아도 현재 구성의 `getConfigurationLocales(currentConfiguration)`를 호출합니다(2756행). `android:configChanges` 값은 그 뒤 액티비티를 다시 만들지 결정할 때 사용합니다(2793행). 2.14.3.0 원본 매니페스트에는 `autoStoreLocales`·`android:localeConfig` 선언이 없고, 런처인 `SplashActivity`에도 `configChanges` 선언이 없습니다.

이를 같은 API 19 ARMv7 기기에서 두 시험본으로 대조했습니다. 양쪽 모두 최소 API 19, 동일한 재빌드 SQLCipher와 시험 서명을 사용했습니다. 시험군의 `SplashActivity`에만 `android:configChanges="locale|layoutDirection|uiMode"`(0x2204)를 추가했습니다. AAPT2로 원래 테마와 액티비티 선언이 보존됐는지 확인했고 서명 항목 외에 달라진 ZIP 항목은 매니페스트 하나였습니다. 각각 새로 설치해 실행한 결과, 두 앱 프로세스 모두 SQLCipher를 적재한 다음 같은 `updateAppConfiguration → getConfigurationLocales → Api21Impl.toLanguageTag` 위치에서 `NoSuchMethodError`로 종료됐습니다. 이 매니페스트 설정으로는 KitKat 시작 오류를 해결할 수 없었습니다.

빌드 단계에서 분기가 어떻게 달라질 수 있는지도 독립 Java 예제로 비교했습니다. 같은 입력에서 `SDK_INT >= 21`이면 `Locale.toLanguageTag()`, 그보다 낮으면 `Locale.toString()`을 호출하도록 작성하고 R8 8.13.17로 최적화했습니다. `--min-api 19` 출력 DEX에는 SDK 조회와 두 경로가 모두 남았습니다. `--min-api 23` 출력에서는 SDK 검사와 이전 버전 경로가 제거돼 `toLanguageTag()`만 호출했습니다. 이 비교는 매니페스트 수정 이후 이미 빌드된 DEX에 어떤 제약이 남는지 보여 줍니다. 밀리 배포본의 실제 최적화 옵션은 확인하지 못했습니다.

### Android SDK로 확인한 상위 패치 위치

Android SDK Build Tools의 `dexdump -d`로 밀리 2.14.3.0 원본 APK의 최상위 `classes.dex`를 디스어셈블했습니다. 이 DEX의 SHA-256은 `dea05e2b8877710da960ea17d1298d806d4493b025228595f841c833b27601f9`입니다. 클래스 정의 80개가 출력됐고, 디스어셈블 결과에서 `AppCompatDelegateImpl`, `getConfigurationLocales`, `toLanguageTag`에 해당하는 기호는 찾을 수 없었습니다.

기기 스택을 공개 AppCompat 1.7.1과 대조하면 패치 후보는 `AppCompatDelegateImpl.getConfigurationLocales(Configuration): LocaleListCompat`입니다. 2676행은 API 21~23에서 `conf.locale`을 태그 문자열로 바꾸는 경로입니다. 2678행의 API 19 경로는 원래의 `Locale`을 길이 1인 배열에 넣어 `LocaleListCompat.create(conf.locale)`로 반환합니다. API 24 이상에서는 `Api24Impl.getLocales(conf)`를 사용합니다.

같은 공개 AppCompat 1.7.1 `classes.jar`를 R8 8.13.17 릴리스 모드로 두 번 빌드했습니다. 플랫폼 라이브러리는 Android 35였고 두 빌드 모두 클래스 이름과 메서드를 유지하면서 최적화를 허용했습니다. 최소 API 19에서는 위의 세 경로가 남았습니다. 최소 API 23에서는 API 24 이상 분기와 `Locale.toLanguageTag()` 직접 호출만 남았습니다. 이 결과는 공개 라이브러리로 재현한 빌드 차이입니다. 밀리 배포본의 빌드 옵션과 패키징된 코드의 파일 오프셋은 확인되지 않았습니다.

**순정 Android 4.4.2 ARMv7 기기 시험.** 위 R8 비교와 별도로, 공개 AAR의 D8 최소 API 21 빌드에서 얻은 메서드 본문을 경량 액티비티에서 실행했습니다. 실제 AndroidX Core 1.13.0과 AppCompat의 API별 헬퍼를 사용했고, 입력은 `Locale.KOREA`로 고정했습니다. 첫 APK는 `getConfigurationLocales` 2676행에서 `Api21Impl.toLanguageTag` 3902행을 거쳐 밀리와 같은 예외로 종료됐습니다. 같은 메서드에 최소 API 19 빌드의 분기를 복구한 두 번째 APK는 `ko-KR`을 반환했고 UIAutomator로 화면의 TextView에서도 확인했습니다. 두 APK의 DEX를 baksmali로 비교했을 때 클래스 960개 중 이 메서드 한 곳에서만 차이가 있었습니다. 이 대조 앱은 밀리의 전체 시작 화면 대신 해당 메서드를 독립적으로 호출합니다. [공개 메서드용 Smali 변경분](restore-getConfigurationLocales.patch)

### REA로 원본 APK의 호출부 확인

2.14.3.0 공식 원본을 REA 7.0.0과 JADX headless 0.8.0으로 열었습니다. APK에서 읽은 클래스는 52개, 리소스는 1,362개였습니다. 아래는 같은 파일에서 실행한 정적 조회입니다.

| REA 명령 | 결과 |
| --- | --- |
| `search-android-classes latest.apk AppCompatDelegateImpl` | 클래스 52개를 검색해 일치 0개 |
| `inspect-android-method latest.apk 'androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl' toLanguageTag` | 해당 클래스 정의를 찾을 수 없음 |
| `trace-android-references latest.apk java.util.Locale --method-name toLanguageTag` | 읽은 DEX에 이 클래스 정의나 직접 호출 참조가 없음 |
| `trace-android-references latest.apk java.lang.String --method-name length` | 대조군에서 이 메서드를 직접 참조하는 메서드 140개 확인 |

실행 로그에서는 AppCompat의 호출자가 확인됐습니다. REA가 이 APK에서 정적으로 읽은 코드에서는 수정할 호출 명령의 위치를 얻지 못했습니다.

동적 확인에는 공식 원본의 최소 API를 낮추고 ARMv7 SQLCipher를 교체한 시험본을 썼습니다. 새로 설치하고 실행한 뒤 REA의 `read-adb-logcat`으로 API 19의 `main`과 `system` 버퍼를 읽었습니다. 같은 PID에서 Dalvik의 메서드 탐색 실패와 다음 종료 스택을 얻었습니다.

```text
E/AndroidRuntime( 1106): FATAL EXCEPTION: main
E/AndroidRuntime( 1106): java.lang.NoSuchMethodError: java.util.Locale.toLanguageTag
E/AndroidRuntime( 1106):     at androidx.appcompat.app.AppCompatDelegateImpl$Api21Impl.toLanguageTag(AppCompatDelegateImpl.java:3902)
```

동적 결과의 REA evidence ID는 `ev_3ca3cca9abc9a5b4d5f285e0a6454819e60d8a739d0d91fbdd0d71df9975d0cf`입니다. 행 번호는 APK가 스택에 기록한 소스 행 번호입니다.

같은 실행의 시스템 로그에서 ActivityManager가 `.SplashActivity`를 강제로 종료했고, 이어 예외를 낸 PID 1106의 종료를 기록했습니다. 이 실행에서 로그인 액티비티나 Locale 호출 이후의 앱 코드에 도달한 기록은 없습니다. API 22에서 발생한 SavedState 오류는 Android 5.1의 별도 시험 결과입니다. [버전별 실행 기록](../../../REPORTS-2143.md)

### 공식 배포 구성과 D8 변환 확인

2026-12-07에 밀리의 E-ink 뷰어 탭은 Android 6.0 이상용 2.14.3.0 APK 한 가지를 안내했습니다. 공개 다운로드 URL에 KitKat·한국어와 Android 14·영어를 지정한 두 HEAD 요청 모두 같은 최종 파일로 이동했습니다. 두 응답의 크기는 154,865,462바이트였고 ETag도 같았습니다. 원본 APK의 표준 실행 코드는 `classes.dex` 한 개이며, 내장 APK·JAR·AAR 및 추가 DEX 파일은 없었습니다. `assets/dexopt/baseline.prof`와 `baseline.profm`은 ART 최적화 프로필입니다. 매니페스트는 별도 코드 분할을 요구하지 않았고, 유일한 `uses-library` 항목은 선택 사항인 `org.apache.http.legacy`였습니다. 이 배포 경로에서 교체할 수 있는 AppCompat 모듈은 발견하지 못했습니다. [밀리 공식 다운로드](https://www.millie.co.kr/v3/customer/download#elink)

Android 공식 core library desugaring이 이 호출을 바꾸는지도 독립 클래스에서 비교했습니다. JDK의 `javac --release 8`로 두 메서드를 컴파일한 다음, D8 8.13.17에 `--min-api 19`, Android 35의 `android.jar`, Google Maven의 `desugar_jdk_libs_configuration:2.1.5` 기본 설정을 전달했습니다. `dexdump -d`에서 확인한 출력은 다음과 같습니다. [Android의 지원 API 목록](https://developer.android.com/studio/write/java11-default-support-table) · [시험한 D8 설정](https://dl.google.com/dl/android/maven2/com/android/tools/desugar_jdk_libs_configuration/2.1.5/desugar_jdk_libs_configuration-2.1.5.jar)

| 독립 클래스의 호출 | API 19용 DEX의 호출 대상 |
| --- | --- |
| `LocalDate.now()` | `invoke-static` → `j$.time.LocalDate.now()` |
| `locale.toLanguageTag()` | `invoke-virtual` → `java.util.Locale.toLanguageTag()` |

같은 컴파일에서 날짜 API는 변환됐고 언어 태그 호출은 KitKat에 없는 플랫폼 메서드를 계속 가리켰습니다. 이 설정으로 전체 호출자 소스를 다시 컴파일하더라도, 해당 호출을 지원되는 구현으로 보내려면 별도의 코드 변경이나 구형 OS 분기가 필요합니다.

### 순정 KitKat에서 Kotlin 확장과 AndroidX Core 비교

Android 4.4.2/API 19 ARMv7의 독립 `app_process`에서 제안된 Kotlin 확장 함수와 Google Maven의 `androidx.core:core:1.13.0`을 같은 DEX로 실행했습니다. Kotlin 2.3.10으로 확장 함수를 컴파일하고 D8에 `--min-api 19`를 지정했습니다. 같은 입력을 양쪽 함수에 전달하고 아래 9개 고정 입력의 출력이 예상 문자열과 일치하는지 검사했습니다. 밀리 앱 프로세스에는 이 코드를 적용하지 않았습니다. [시험 소스](KotlinLocaleProbe.kt) · [AndroidX AAR](https://dl.google.com/dl/android/maven2/androidx/core/core/1.13.0/core-1.13.0.aar)

| 입력 (언어, 국가, 변형) | 제안된 `toCompatLanguageTag()` | `LocaleListCompat.create(locale).toLanguageTags()` |
| --- | --- | --- |
| ko, KR | `ko-KR` | `ko-KR` |
| iw, IL | `he-IL` | `iw-IL` |
| ji | `yi` | `ji` |
| in, ID | `id-ID` | `in-ID` |
| de, DE, 1901 | `de-DE-1901` | `de-DE` |
| sl, SI, rozaj_biske | `sl-SI-rozaj_biske` | `sl-SI` |
| no, NO, NY | `no-NO-NY` | `no-NO` |
| `Locale.ROOT` | `und` | 빈 문자열 |
| 언어 없음, US | `und-US` | `-US` |

이 기기의 기본 로케일에서는 두 함수 모두 `en-US`를 반환했습니다. Kotlin 확장은 여러 변형이 든 입력의 밑줄을 보존해 BCP 47 형식과 차이가 났습니다. AndroidX는 KitKat에서 국가까지 반환하고 변형은 생략했습니다.

같은 프로세스에서 `locale.toLanguageTag()`를 직접 실행하면 `NoSuchMethodError`가 발생했습니다. `dexdump -d`로 확인한 독립 검사 메서드의 직접 호출은 `invoke-virtual java.util.Locale.toLanguageTag()`였고, Kotlin 확장을 선택한 호출은 `invoke-static KotlinLocaleProbeKt.toCompatLanguageTag(Locale)`였습니다. AndroidX를 선택한 호출은 `LocaleListCompat.create(...)`에 이어 `LocaleListCompat.toLanguageTags()`를 실행했습니다. 기존 호출부가 앞의 두 호환 함수 중 하나를 명시적으로 선택해야 그 함수가 실행됩니다.
