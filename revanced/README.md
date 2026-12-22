# 패치 소스 빌드 및 검증

휴대폰에서 설치하려면 [설치 안내](../README.md)를 참고하세요. 이 문서는 `.rvp` 번들을 빌드하거나 패치 결과를 검증할 때 사용합니다.

## 환경별 호환성 검사

[GitHub Actions](../.github/workflows/compatibility.yml)는 공개 Manager 피드에서 받은 **현재 정식 번들**을 공식 지원 원본인 밀리 2.4.0.0에 기본 설정으로 적용합니다. 서명과 APK 내용을 검사하고 검사를 통과한 APK를 새 ARMv7 에뮬레이터에 설치해 패키지명과 앱 버전을 확인합니다. Android 4.4·5.1·6.0·7.0(API 19·22·23·24)에서 앱을 두 번 시작해 각 프로세스의 TLS 공급자 초기화와 로그인 양식 표시를 확인합니다. 이어 가상 식별자(`example.invalid`)로 한 번 제출하고, 독립 UI 테스트 앱이 실제 로그인 버튼을 눌렀는지, 밀리 앱 UID의 TCP 송수신이 증가했는지, 계정 거절 응답이 표시됐는지 확인합니다. 실제 계정은 필요하지 않습니다. 서버에 연결되지 않거나 응답을 관찰하지 못하면 검사가 실패합니다.

릴리스 APK는 runner에서만 생성하고 검사 후 삭제합니다. 최신 원본 호환성 조사는 [로컬 검사기](compatibility.md), 기기 신고 재현은 [ADB 진단](REPORTS.md)에 정리했습니다.

2.2 원본의 기동 오류를 조사하려면 [2.2용 Dalvik 실험 패치](compatibility.md#22용-dalvik-실험-패치)를 참고하세요.

## KitKat 모바일 서명

Android 4.4.2는 APK의 v1 서명을 검사합니다. [ReVanced Manager 2.6.0](https://github.com/ReVanced/revanced-manager/blob/v2.6.0/app/src/main/java/app/revanced/manager/domain/manager/KeystoreManager.kt#L42-L44)은 APK의 최소 SDK를 따르는 서명기를 사용합니다. 덮어 설치하려면 기존 설치본과 같은 서명 키를 사용하세요. 키가 다르면 v1 서명이 유효해도 업데이트할 수 없습니다. 앱 삭제 시 로컬 데이터가 사라질 수 있습니다.

## 빌드

Python 3와 JDK 17 이상이 필요합니다. `java`를 PATH에 등록하거나 `MILLIE_JAVA`에 Java 실행 파일 경로를 지정하세요. 외부 도구는 공개 배포 URL에서 내려받고 [tools.lock.json](tools.lock.json)의 SHA-256으로 확인합니다.

저장소 루트에서 실행합니다.

```bash
python3 revanced/build.py
```

출력은 [`dist/millie-eink-patches-0.3.10.rvp`](dist/millie-eink-patches-0.3.10.rvp)와 [`dist/SHA256SUMS`](dist/SHA256SUMS)입니다. `.rvp`에는 JVM 클래스, Android DEX, 차이 데이터, Conscrypt ARMv7 라이브러리 및 라이선스 고지가 들어갑니다. 의존성 캐시와 중간 결과는 Git에서 제외한 `work/revanced/`에 생성됩니다.

번들 전체의 SHA-256을 재현하려면 [검증에 사용한 압축 환경](VERIFICATION.md)도 확인하세요.

빌드는 [2.14.3.0용 데이터](payloads/2.14.3.0/reader.zip)에서 `epub2143/`와 `META-INF/licenses/` 아래의 차이 데이터, 라이브러리와 고지만 읽습니다. 파일명과 내용의 SHA-256을 `READER_DIGEST`와 대조합니다. 패치의 JVM 클래스와 Android DEX는 소스에서 다시 컴파일합니다. `dist/`가 비어 있어도 빌드할 수 있습니다.

2.14.3.0을 갱신할 때는 [원본용 번들](experimental/kitkat2143/bundles/README.md)을 먼저 검증하세요. 데이터가 바뀌면 `build.py`의 `READER_DIGEST`를 갱신하고 다음 명령으로 데이터와 통합 번들을 함께 만듭니다. 기존 시험판용 `epub-update`에는 원본용 파일이 모두 들어 있지 않습니다.

```sh
python3 revanced/build.py --reader-bundle work/revanced/epub-bundle/millie-eink-2.14.3-reader-experiment.rvp
```

이미 포함된 차이 데이터로 번들을 빌드할 때는 APK가 필요하지 않습니다. 패치 적용 검증에는 정당한 권한으로 획득한 원본 APK가 필요합니다.

```bash
python3 revanced/build.py \
  --test-apk /path/to/millie-app-2.4.0.0.apk \
  --reject-apk /path/to/millie-app-2.1.0.0.apk \
  --reject-apk /path/to/millie-app-2.5.0.0.apk
```

`--test-apk`로 지원 원본을, `--reject-apk`로 거부할 원본을 지정합니다. 거부할 입력은 여러 번 지정할 수 있습니다. 이 검사는 2.4의 기준 결과와 2.1 입력 거부, 2.4의 암호화된 내부 DEX, 입력 변조, 재패치, 추가 DEX, 손상된 차이 데이터 및 암호화 자산을 확인합니다. 내부 버전이 2.4로 표시되는 2.5 파일도 거부해야 합니다. APK는 빌드나 테스트 결과물로 배포하지 않습니다.

## APK 내용 검증

Manager에서 직접 생성한 APK를 PC로 옮긴 뒤 실행합니다. Python 3와 OpenSSL이 필요합니다.

```bash
python3 revanced/verify_apk.py /path/to/original.apk /path/to/patched.apk
```

위 명령은 2.4에서 KitKat TLS만 적용한 APK를 검사합니다. 2.4에서 0.3.0 기본 선택을 사용했다면 EPUB touch도 적용되므로 아래처럼 `--touch`를 추가하세요.

```bash
python3 revanced/verify_apk.py /path/to/original.apk /path/to/patched.apk --touch
```

지원 원본의 해시, ZIP CRC, DEX 헤더·체크섬과 기준 결과, 변경 파일 범위, 네이티브 수정 및 암호화 자산 내부의 무결성 기록을 검사합니다. 2.4에서는 `classes3.jet` 내부의 단일 DEX와 업데이트 안내 분기의 수정 범위도 검사합니다. APK 서명 검증은 Android SDK의 `apksigner`로 별도 수행합니다.

```bash
apksigner verify --verbose /path/to/patched.apk
```

검증 실패 시 해당 APK를 설치하거나 배포하지 마세요. CLI 6.0.0은 패치가 예외로 실패한 뒤에도 APK를 생성할 수 있으므로, 출력 파일이 생겼다는 사실만으로 성공을 판단하면 안 됩니다. 패치 성공 로그와 최종 내용 검증을 함께 확인하세요.

## 소스와 차이 데이터

| 파일 | 역할 |
|---|---|
| [MilliePatch.kt](src/main/kotlin/me/crema/patches/MilliePatch.kt) | ReVanced 연결 및 원시 리소스 입출력 |
| [MillieCore.kt](src/main/kotlin/me/crema/patches/MillieCore.kt) | 입력 검사, DEX 차이 적용, 자산 갱신 |
| [TlsInstaller.java](runtime/TlsInstaller.java) | 앱에 추가하는 TLS 초기화 코드 |
| [ApkResourceInstaller.java](runtime/ApkResourceInstaller.java) | 2.4의 KitKat 클래스 로더에서 APK 리소스 검색 보완 |
| [ContentEventMapper.java](runtime/ContentEventMapper.java) | 2.4 EPUB 터치 좌표용 JSON 변환기 재사용 |
| [EpubTouchCompat.java](runtime/EpubTouchCompat.java) | API 19에서 뷰어의 임시 입력창 포커스 처리 생략 |
| `payloads/**/*.delta.gz` | 원본 DEX에 적용할 copy/literal 차이 데이터 |
| [2.1 입력](payloads/inputs.properties) · [2.4 입력](payloads/2.4.0.0/inputs.properties) | 버전별로 지원하는 입력 파일의 SHA-256 |
| [SelfTest.kt](src/test/kotlin/me/crema/patches/SelfTest.kt) | 적용 결과와 잘못된 입력에 대한 검사 |

0.3.0의 Manager 번들은 2.4용 차이 데이터만 포함합니다. 다음 2.1 설명은 0.2.6까지의 구현 기록입니다. 2.1용 차이 데이터는 `payloads/`에 있습니다. `classes.dex`에는 MultiDex 설치 후 TLS 초기화를 추가하고, `classes5.dex`에는 업데이트 안내 분기 수정과 Conscrypt 2.5.2의 308개 클래스를 병합했습니다.

2.4용 차이 데이터는 `payloads/2.4.0.0/`에 있습니다. 외부 `classes.dex`에는 `ApplicationMain.multiDex()` 직후의 TLS 초기화와 Conscrypt를 추가했습니다. 0.2.1부터는 KitKat에서 포장된 DEX를 읽는 클래스 로더에 APK 리소스 검색 경로도 연결합니다. 뷰어 초기화 시 Kotlin 메타데이터를 찾지 못해 발생하는 `Built-in class kotlin.Any is not found` 오류를 보완합니다. `classes3.dex.delta.gz`는 `assets/classes3.jet`을 복호화하고 ZIP에서 추출한 내부 DEX에 적용합니다. 수정한 DEX를 다시 ZIP과 기존 AES 컨테이너로 포장합니다. 전체 DEX나 APK는 번들에 포함하지 않습니다.

0.2.2는 `assets/classes.jet` 내부 DEX에도 `classes1.dex.delta.gz`를 적용합니다. `ContentEvent(String)`의 JSON 변환기 생성 호출 한 곳을 `ContentEventMapper.get()`으로 바꿉니다. 보조 클래스는 같은 내부 DEX에 병합합니다. 원본 내부 DEX의 메서드 참조가 65,535개이므로, 사용하지 않는 보조 클래스의 비공개 생성자를 제거한 뒤 65,536개 참조로 조립합니다. 컴파일용 Jackson 스텁은 병합하지 않습니다.

0.2.3은 `classes3.dex.delta.gz`에 `EpubTouchCompat`와 `EPubWebView.loadWebViewBasePage`의 호출 한 곳을 추가합니다. 기본·다운로드 라이브러리를 읽은 후 같은 변환을 적용합니다. 코드는 API 19와 확인한 함수 본문에 한정하며, 진단 코드나 전체 뷰어 JavaScript는 번들에 추가하지 않습니다.

0.2.4부터는 패치를 두 항목으로 분리했습니다. KitKat TLS는 기존 호환성 수정을 담당하며 `classes3.dex.delta.gz`에는 업데이트 안내 분기 수정만 포함합니다. 선택 항목인 EPUB touch는 KitKat TLS에 의존하며, `classes1.dex.delta.gz`와 `classes3-touch.dex.delta.gz`를 적용합니다. 후자는 원본 DEX가 아니라 호환성 패치가 수정한 DEX를 입력으로 검증합니다. 두 결과를 모두 계산한 뒤 기록하므로 잘못된 입력에서 한 자산만 덮어쓰지 않습니다. 0.2.6부터 2.4에서는 두 항목이 기본 선택되며, EPUB touch를 해제하면 KitKat TLS만 적용됩니다.

DEX 변환에는 smali/baksmali 2.5.2와 API 19 설정을 사용했습니다. JVM과 Android의 ZIP 구현에 따라 포장 바이트는 달라질 수 있으므로, 내부 DEX는 별도의 SHA-256으로 검증합니다.

초기화 Java 파일은 변경 내용을 설명하는 소스이며, 현재 `build.py`는 이를 다시 컴파일하거나 차이 데이터를 재생성하지 않습니다. DEX 수정을 바꾸려면 별도로 원본과 수정 DEX를 준비한 뒤 차이 데이터를 다시 생성해야 합니다.

```bash
python3 revanced/make_delta.py original.dex modified.dex output.delta.gz
```

구현 근거는 [수정 원리](../docs/PATCH-DESIGN.md), 결과 해시는 [검증 기록](VERIFICATION.md)을 참고하세요. Manager 버전을 변경하거나 차이 데이터를 갱신하면 Android 4.4 실행과 최종 APK 검증을 다시 수행해야 합니다.

## 원격 패치 소스 배포

기본 브랜치는 `main`이며 [개발 및 병합 절차](../CONTRIBUTING.md)에 따라 작업을 `dev`에 병합합니다. [Pages 배포 작업](../.github/workflows/pages.yml)은 `main`의 `docs/`를 복사하고 [배포 스크립트](ci/publish_feeds.py)로 피드를 다시 생성합니다. 도메인은 `millie.hegelty.me`입니다.

ReVanced Manager에서 정식판은 `/patches.json`, 개발판은 `/dev/patches.json`을 사용합니다. 정식판은 GitHub의 `releases/latest`가 반환한 태그에서 버전과 체크섬을 읽고 그 릴리즈에 첨부된 `.rvp`를 가리킵니다. 개발판은 `origin/dev`의 버전과 번들을 사용합니다. 정식 0.3.8부터 2.4.0.0 패치와 2.14.3.0 실험 패치가 같은 번들에 들어 있습니다.

[ReVanced Manager의 변경 이력 구현](https://github.com/ReVanced/revanced-manager/blob/v2.6.0/app/src/main/java/app/revanced/manager/domain/repository/ChangelogsRepository.kt)은 도메인에서 `/v5/patches/history`를 읽습니다. 두 소스는 이 경로를 공유합니다. Android에서는 번들 안에 `classes.dex`가 필요합니다.

루트의 `patches.json`은 기존 GitHub Raw 주소와 빌드 메타데이터용입니다. [generate_site.py](generate_site.py)는 개발판 피드와 변경 이력을 갱신합니다. 정식판은 사이트 배포 시에만 선택하므로 로컬 개발 빌드는 공개 버전을 바꾸지 않습니다.

```bash
python3 revanced/generate_site.py
python3 revanced/generate_site.py --check
python3 -m unittest discover -s revanced/ci -p test_feeds.py
git fetch origin --tags
gh api repos/hegelty/millie-on-kitkat/releases/latest | python3 revanced/ci/publish_feeds.py work/site
```

번들을 갱신할 때 버전을 올리고 `CHANGELOG.md`, 루트 `patches.json`, `.rvp`와 `SHA256SUMS`도 함께 갱신하세요. 날짜는 시간대 접미사가 없는 ISO 8601 형식입니다. 릴리즈에는 검증한 파일을 그대로 첨부합니다. 소스 변경과 릴리즈 이벤트에 맞춰 배포하며 하루에 한 번 재확인합니다. 필요하면 GitHub Actions의 **Publish Manager feeds**에서 수동으로 실행할 수 있습니다.

## 참고 자료와 라이선스

- [ReVanced Manager 2.6.0](https://github.com/ReVanced/revanced-manager/releases/tag/v2.6.0)
- [ReVanced Patcher 22.0.0 API](https://github.com/ReVanced/revanced-patcher/blob/v22.0.0/patcher/src/commonMain/kotlin/app/revanced/patcher/patch/Patch.kt)
- [ReVanced Library 4.0.1 패키징 구현](https://github.com/ReVanced/revanced-library/blob/v4.0.1/library/src/commonMain/kotlin/app/revanced/library/ApkUtils.kt)
- [Conscrypt 라이선스](licenses/Conscrypt-LICENSE) 및 [고지](licenses/Conscrypt-NOTICE)

사용 조건과 면책조항은 [README](../README.md)에 있습니다.
