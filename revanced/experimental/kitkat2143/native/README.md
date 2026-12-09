# 2.14.3.0의 ARMv7 SQLCipher를 KitKat에서 실행하기

밀리 2.14.3.0 원본의 `libsqlcipher.so`는 SQLCipher 4.6.1과 OpenSSL 1.1.1w를 담고 있습니다. ARMv7 파일이 참조하는 `sigfillset`과 `mmap64`가 Android 4.4.2의 시스템 libc에 없어 적재에 실패했습니다. 이 실험은 같은 두 공개 소스를 API 19 NDK 헤더·라이브러리로 다시 빌드합니다. 전체 앱에는 별도의 Java API 호환성 문제가 남습니다.

## 빌드와 재현

Linux x86_64에서 Android NDK r25c (25.2.9519653), C 컴파일러, GNU Make, Perl, Tcl, curl, tar가 필요합니다. 스크립트는 SQLCipher와 OpenSSL 원본 아카이브의 SHA-256을 확인하고, 결과 디렉터리에 ARMv7 공유 라이브러리, DB 검사 도구, 두 프로젝트의 라이선스와 원본 아카이브를 남깁니다. [Android NDK r25c 다운로드 및 체크섬](https://github.com/android/ndk/wiki/Unsupported-Downloads#r25c) · [SQLCipher v4.6.1](https://github.com/sqlcipher/sqlcipher/tree/v4.6.1) · [OpenSSL 1.1.1w 릴리스와 체크섬](https://mta.openssl.org/pipermail/openssl-announce/2023-September/000274.html)

```sh
export ANDROID_NDK_HOME=/path/to/android-ndk-r25c
native=revanced/experimental/kitkat2143/native
bash "$native/build.sh" work/sqlcipher19
```

2026-12-07에 깨끗한 작업 디렉터리 두 곳에서 동일한 결과를 얻었습니다.

| ARMv7 공유 라이브러리 | SHA-256 |
|---|---|
| 밀리 2.14.3.0 공식 원본 | `b0406beaa5cbe907368716099c804af3ee9a746a798199684f4ed42a3bc45e30` |
| API 19 재빌드 | `76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f` |

## ABI와 데이터베이스 검증

원본은 `JNI_OnLoad`나 `Java_*` 심볼이 없는 C 라이브러리입니다. `readelf --dyn-syms --wide`로 비교한 결과, 원본과 재빌드는 `sqlite3_*` 함수 277개와 `sqlcipher_*` 함수 15개를 동일하게 내보냅니다. APK의 직접 호출자가 참조하는 함수 16개가 모두 포함됩니다. 재빌드에서 OpenSSL은 내부 정적 의존성으로 링크됩니다. 구형 Android용 공개 AAR인 `android-database-sqlcipher:4.5.3`은 Java용 JNI 초기화를 포함하고 원본의 공개 SQLite 심볼 5개가 없어 대체 파일로 선택하지 않았습니다.

공식 APK, API 19 및 API 23 ARMv7 시험 기기를 준비한 뒤 아래처럼 검사합니다. 양쪽에 앱을 설치할 필요는 없습니다. `ADB` 환경 변수로 Android SDK의 adb 경로를 지정할 수 있습니다.

```sh
bash "$native/test.sh" /path/to/millie-app-2.14.3.0.apk work/sqlcipher19 \
    emulator-5584 emulator-5590
```

테스트는 공개된 시험 키로 새 DB에 한 행을 쓰고 닫은 뒤, 각 DB 파일을 다른 기기로 복사합니다. Android 4.4.2의 재빌드와 Android 6.0의 원본 라이브러리로 다음 네 경우가 통과했습니다.

| 생성기 | 읽기 검사 |
|---|---|
| API 19 재빌드 | API 19 재빌드 및 API 23 원본 |
| API 23 원본 | API 23 원본 및 API 19 재빌드 |

매번 정상 키로 데이터와 무결성을 확인하고, 잘못된 키로 조회하면 `SQLITE_NOTADB`를 받는지 검사했습니다. DB 헤더, 4,096바이트 페이지, PBKDF2-HMAC-SHA512 256,000회 및 HMAC-SHA512 설정도 확인했습니다. 시험에 사용한 DB와 라이브러리 사본은 기기의 전용 임시 폴더에서 정리합니다.

## 2.10.0.0 원본과의 대조

공식 2.10.0.0 APK(SHA-256 `bb39e9cc9f2d025fe469609194eeee45da585346fb0cb94d25c2815ff028235c`)에서 추출한 ARMv7 SQLCipher의 SHA-256은 `e7a2d56fbfffc330ec5c170bf18d0eb7dc2cc580f705255b448d66c3c6457636`입니다. 이 파일에서 SQLCipher 4.6.1, SQLite 3.46.1, OpenSSL 1.1.1w 버전 문자열을 확인했습니다. 위 빌드 스크립트로 소스 아카이브부터 다시 빌드한 ARMv7 파일의 SHA-256은 `76899bc06cbc4e57b282cf3ade340b9f6fa6809db6e97312992711518db3954f`였습니다. 원본과 재빌드의 공개 `sqlite3_*`·`sqlcipher_*` 심볼 292개가 일치했고 APK의 다른 ARMv7 라이브러리가 참조하는 함수 16개가 모두 해석됐습니다.

2026-12-09에 재빌드(API 19)와 원본(API 24)에서 합성 DB 생성·재열기 각각 1회, 서로 생성한 DB 읽기 각각 1회로 총 4개 검사를 통과했습니다. 각 검사에서 틀린 키로 읽으면 `SQLITE_NOTADB`가 발생했습니다. API 24 링커는 시험 실행 파일의 `DT_FLAGS_1` 경고를 출력했고 종료 결과는 성공이었습니다.

```sh
bash "$native/build.sh" work/sqlcipher210
bash "$native/test.sh" /path/to/millie-app-2.10.0.0.apk work/sqlcipher210 \
    "$api19_serial" "$api24_serial"
```

### 2.10.0.0의 검사된 문자열 복사

2.10.0.0의 원본 `libNCG2_JNI.so`에는 `libsqlcipher.so`가 직접 의존성으로 선언돼 있습니다. `--fortify-210`을 지정하면 API 19 SQLCipher 빌드가 다섯 인수의 Bionic 함수 `__strncpy_chk2`를 추가로 제공합니다. 요청 길이가 목적지 크기를 넘으면 종료하고, 원본 크기 내에서 NUL을 찾거나 복사 길이에 도달한 경우에만 복사합니다. NUL 뒤에는 남은 길이만큼 0을 채웁니다. 두 빌드의 ELF 공개 심볼 집합 차이는 이 함수 하나였습니다. [구현](strncpy_chk2.c) · [Bionic의 함수 규약](https://android.googlesource.com/platform/bionic/+/741541d307f2b48c5c87fb7f38e6618d3175dbd0/libc/bionic/fortify.cpp)

```sh
bash "$native/build.sh" work/sqlcipher210-fortify --fortify-210
```

순정 API 19 ARMv7에서 함께 빌드한 `fortify_fixture`를 이 공유 라이브러리에 연결해 실행했습니다. 길이 0, 조기 NUL과 패딩, NUL 없이 지정한 길이만 복사하는 경우가 통과했습니다. 읽기·쓰기 한계를 각각 넘겨 호출한 자식 프로세스는 둘 다 `SIGABRT`로 종료됐습니다. 같은 라이브러리로 합성 암호화 DB 생성·재열기와 잘못된 키 거절도 통과했습니다. 재빌드한 라이브러리 SHA-256은 `09f9a7925c1b515b701b6a2e02d0574171a2e4a426c709c7d05573c89fb2536d`입니다. [ARMv7 대조 코드](fortify_fixture.c)

### 2.10.0.0의 rand와 srand

2.10의 ARMv7 호출자는 `rand`와 `srand`를 동적 심볼로 참조합니다. KitKat NDK 헤더의 인라인 구현은 `lrand48` 계열을 쓰지만, API 24 Bionic이 내보내는 두 함수는 `random`과 `srandom`을 사용합니다. `--libc-210`은 앞 절의 문자열 검사와 함께 두 함수를 제공합니다. 시스템에 `random`과 `srandom`이 있으면 해당 상태를 공유하고, API 19에서는 API 24의 기본 31워드 상태와 시드 초기화를 재현합니다. [호환 구현](rand_compat.c) · [Bionic의 rand 변경 이력](https://android.googlesource.com/platform/bionic/+/99ae0983c0fd22e34e4d2aa61942b04e347447ee) · [API 24의 상태 및 시드 처리](https://github.com/aosp-mirror/platform_bionic/blob/android-7.0.0_r1/libc/upstream-netbsd/common/lib/libc/stdlib/random.c)

```sh
bash "$native/build.sh" work/sqlcipher210-libc --libc-210
```

[독립 대조 프로그램](rand_fixture.c)은 지정한 공유 라이브러리에서 두 함수를 이름으로 찾아 호출합니다. 순정 ARMv7 API 24에서 `rand_fixture libc.so`를 기준으로 실행하고, API 19와 API 24에서 각각 같은 프로그램에 재빌드한 라이브러리의 절대 경로를 전달했습니다. 초기 상태, 시드 0·1·0x01020304·0x7fffffff·0x80000000·0xffffffff, 다시 시드 0 순으로 각 256개씩 뽑았습니다. 세 실행의 값 2,048개가 순서대로 일치했습니다. LF 줄끝으로 정규화한 출력의 SHA-256은 `a45ef88e0fa539b68a26ebbe1bd6a2c66528c286c83800c2575a22b2420dd13f`입니다.

재빌드한 라이브러리의 SHA-256은 `3015da4cff7e0075096ed86ce09b11143a66c17f41b19a352de558ab9ea51c93`입니다. API 19 문자열 경계 대조, API 19 재빌드와 API 24 원본 간 합성 암호화 DB 검사 4건도 통과했습니다.

### 2.10.0.0의 ARMv7 시작 심볼

`--startup-210`은 앞선 `--libc-210` 빌드에 원본 NCG JNI의 적재에 필요한 Bionic 함수를 추가합니다. 시그널 등록은 `sigaction`과 `SA_RESTART`를 사용하고, `__read_chk`는 버퍼 크기와 부호 있는 반환 길이의 상한을 검사합니다. 로캘, 멀티바이트 문자열, 숫자 변환에는 고정된 NDK r25c의 ARMv7 오브젝트를 사용합니다. `android_set_abort_message`는 첫 진단 문자열을 프로세스 메모리에 보관합니다. KitKat 시스템의 tombstone에 이 문자열을 전달하는 기능은 검증하지 않았습니다. 이 빌드는 2.10.0.0 ARMv7 실험용입니다.

```sh
bash "$native/build.sh" work/sqlcipher210-startup --startup-210
bash "$native/test.sh" "$original210" work/sqlcipher210-startup "$api19_serial" "$api24_serial"
```

빌드 결과 라이브러리의 SHA-256은 `0a17acdbf85c6814d66b1029eb2c387415020235dfcd679d21c6269a3d91fdfa`입니다. API 19와 API 24 원본 간 합성 암호화 DB 생성과 교차 읽기 네 건이 통과했습니다. 각 검사에서 잘못된 키는 거절됐습니다.

같은 ARMv7 `startup_fixture` 실행 파일을 각 기기에 복사해 API 19에서는 인수로 재빌드한 라이브러리의 절대 경로, API 24에서는 `libc.so`를 전달했습니다. 양쪽에서 시그널 전달과 핸들러 복원, 마스크 삭제와 오류 반환, 파이프 단축 읽기와 EOF, 스레드 로캘 전환, 한글 UTF-8 왕복과 잘못된 입력 거절, 단정도 반올림과 숫자 파싱 종료 위치를 확인했습니다. [대조 코드](startup_fixture.c)
