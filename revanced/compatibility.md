# 공식 원본 APK와 기기 조건 확인

2.1.0.0부터 2.14.3.0 사이에서 확인한 공식 배포 파일 15종을 SHA-256으로 식별합니다. 설치 전에 파일명이 바뀌었거나 같은 버전 이름을 쓰는 다른 빌드를 구별할 수 있습니다. 기기의 Android API와 지원 ABI를 함께 지정하면 원본의 최소 API를 만족하는지, APK에 해당 ABI의 네이티브 라이브러리가 있는지도 확인합니다.

```bash
python3 revanced/compatibility.py millie-app-2.2.0.0.apk --expect-release 2.2.0.0
python3 revanced/compatibility.py millie-app-2.2.0.0.apk --api 22 --abi armeabi-v7a
```

APK는 밀리 공식 배포 주소에서 내려받습니다. 예를 들어 2.2 원본은 다음과 같이 받을 수 있습니다.

```bash
curl --fail --location --output millie-app-2.2.0.0.apk \
  https://apis.millie.co.kr/v1/download/apk/millie-app-2.2.0.0.apk
```

결과의 `release`는 공식 다운로드 파일명에 붙은 버전이고, `version_name`과 `version_code`는 APK 매니페스트의 값입니다. `bundle_0_2_7_input`은 해당 원본에 배포 번들 0.2.7를 적용할 수 있는지 표시합니다. 배포 파일 2.5.0.0의 매니페스트는 2.4.0.0·214라서 버전 이름만 보고 2.4용 패치를 선택하면 잘못된 입력을 고르게 됩니다.

| 공식 배포 파일 | 내부 버전 | 최소 API | 0.2.7 패치 입력 |
|---|---|---:|---|
| 2.1.0.0 | 2.1.0.0 | 19 | 아니요 (마지막 지원 번들 0.2.6) |
| 2.2.0.0 | 2.2.0.0 | 19 | 아니요 |
| 2.3.0.0 | 2.3.0.0 | 19 | 아니요 |
| 2.4.0.0 | 2.4.0.0 | 19 | 예 |
| 2.5.0.0 | 2.4.0.0 | 19 | 아니요 |
| 2.6.0.0 | 2.6.0.0 | 23 | 아니요 |
| 2.7.0.0 | 2.7.0.0 | 23 | 아니요 |
| 2.8.0.0 | 2.8.0.0 | 23 | 아니요 |
| 2.9.0.0 | 2.8.0.0 | 23 | 아니요 |
| 2.10.0.0 | 2.10.0.0 | 23 | 아니요 |
| 2.12.0.0 | 2.12.0.0 | 23 | 아니요 |
| 2.13.0.0 | 2.13.0.0 | 23 | 아니요 |
| 2.14.0.0 | 2.14.0.0 | 23 | 아니요 |
| 2.14.2.0 | 2.14.2.0 | 23 | 아니요 |
| 2.14.3.0 | 2.14.3.0 | 23 | 아니요 |

2026-12-07에 동일한 공식 URL 형식으로 요청한 2.11.0.0과 2.14.1.0은 HTTP 403을 반환해 파일을 검사하지 못했습니다.

종료 코드 0은 원본이 일치하고 지정한 API·ABI 조건을 만족한다는 뜻입니다. 1은 기기 조건 불일치, 2는 원본 미등록·예상 배포 버전 불일치 또는 입력 오류입니다. `--abi`는 기기가 지원하는 순서대로 반복할 수 있습니다. 앱 실행·TLS·로그인·독서는 별도의 기기 검사가 필요합니다.

**2.2 원본의 Android 4.4.2 실측** (2026-12-07). Google 기본 API 19 ARMv7 시스템 이미지 r05에서 공식 2.2.0.0은 설치에 성공했습니다. [기기 진단](device_smoke.py)으로 첫 실행과 강제 종료 후 재실행을 각각 45초 이상 관찰했습니다. 두 프로세스 모두 로그인 화면 전에 `SplashActivity`에서 종료됐고, 각 프로세스의 AndroidRuntime 로그에 같은 `java.lang.VerifyError: kotlinx/coroutines/CoroutineId$$ExternalSyntheticBackport0`가 기록됐습니다. 이 조합은 최소 API·ABI 조건을 만족해도 원본 앱을 실행할 수 없었습니다.

공식 2.2 원본을 Android 5.1.1/API 22 ARMv7에서도 두 번 새로 실행해 각 70초 동안 관찰했습니다. 두 번 모두 `SplashActivity`에서 `LoginActivity`로 전환했고 로그인 문구가 표시됐습니다. 동일한 원본의 API 19·22 시작 결과가 다릅니다.

**2.14.3 원본의 KitKat 설치 경계** (2026-12-07). 공식 2.14.3.0(code 232)은 154,865,462바이트이며 SHA-256은 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`입니다. 최소 Android는 6.0(API 23)이고, Android 4.4.2/API 19 ARMv7에서 직접 설치하면 `INSTALL_FAILED_OLDER_SDK`가 발생했습니다. ARMv7용 `libsqlcipher.so`의 ELF 동적 심볼 테이블에는 `sigfillset@LIBC`와 `mmap64@LIBC` 두 외부 참조가 있습니다. 같은 KitKat 시스템 이미지의 `/system/lib/libc.so`는 두 심볼을 모두 내보내지 않습니다. 따라서 KitKat 이식에는 매니페스트 외에도 네이티브 라이브러리 호환성 작업이 필요합니다. [밀리 공식 2.14.3 다운로드](https://apis.millie.co.kr/v1/download/apk/millie-app-2.14.3.0.apk)

최신 원본과 최소 API만 바꾼 시험본의 기기별 설치·시작 결과는 [2.14.3 ARMv7 검증](REPORTS-2143.md)을 참고하세요.

## 측정 방법

2026-12-07에 밀리 공식 URL에서 받은 원본으로 [식별 목록](compatibility.json)을 작성했습니다. REA 7.0.0의 Android 패키지 검사에서 패키지명, 내부 버전, 최소·대상 SDK를 읽었습니다. JADX 공급자는 REA가 지정한 `jadx-headless-mcp-0.8.0-all.jar`이며 SHA-256은 `4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372`입니다. 서명 검사에서는 파일 해시, 선언된 서명 방식과 서명자 인증서 지문을 읽고, ZIP의 `lib/<ABI>/*.so` 경로에서 ABI를 집계했습니다. 15개 파일 모두 대상 API 31이며 arm64-v8a, armeabi-v7a, x86, x86_64 라이브러리를 포함합니다. 상위 9종(2.7.0.0~2.14.3.0)은 Android Build Tools 35.0.0의 `aapt2 dump badging`, `apksigner verify --verbose --print-certs`로도 대조했습니다.

```bash
REA_JADX_MCP_JAR=/path/to/jadx-headless-mcp-0.8.0-all.jar \
  npx --yes rea-agents@7.0.0 inspect-android-package millie-app-2.2.0.0.apk --json
npx --yes rea-agents@7.0.0 inspect-apk-signature millie-app-2.2.0.0.apk --json
```

## 2.2용 Dalvik 실험 패치

Android 4.4의 Dalvik은 코루틴 보조 클래스를 검증할 때 Android 30에서 추가된 인터페이스 정적 메서드 호출을 처리하지 못했습니다. REA로 식별한 해당 메서드의 반환값(64 KiB)을 같은 값의 상수로 표현하는 별도 번들을 추가했습니다. 패치는 원본 매니페스트와 DEX의 SHA-256을 확인합니다. CLI 출력 APK에서 서명 항목을 제외하면 변경된 파일은 `classes4.dex` 한 개입니다. [패치 소스](experimental/dalvik22/Millie22DalvikPatch.kt) · [Android의 해당 메서드](https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-31/+/refs/heads/main/android/os/IBinder.java)

저장소 루트에서 아래 명령으로 시험용 번들을 빌드할 수 있습니다. 출력은 `work/revanced/millie-eink-dalvik-2.2-preview.1.rvp`입니다. 정식 배포 번들과는 별도로 Manager에서 가져온 후 공식 2.2 원본에 **Millie e-ink 2.2 Dalvik**을 선택합니다.

```sh
python3 revanced/experimental/dalvik22/build_preview.py
```

API 19 ARMv7에서 수정된 실제 DEX를 로드하고 상수 반환, long·boolean 해시, 원자적 참조 갱신을 검사했습니다. [Dalvik 런타임 테스트](src/test/java/Dalvik22RuntimeTest.java)

실험 패치를 적용한 2.2 APK를 API 19 ARMv7에 설치해 두 번 실행했습니다. 보조 클래스의 기존 VerifyError는 재관찰되지 않았고 두 번째 실행에서 로그인 UI가 관찰됐습니다. 로그인 액티비티와 프로세스 종료도 관찰되어 로그인 유지나 독서가 가능한 버전으로 확인하지 못했습니다.
