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
