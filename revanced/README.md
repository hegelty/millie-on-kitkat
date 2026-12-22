# 패치 소스 빌드 및 검증

휴대폰에서 설치하려면 [설치 안내](../README.md)를 참고하세요. 이 문서는 `.rvp` 번들을 빌드하거나 패치 결과를 검증할 때 사용합니다.

## 환경별 호환성 검사

[GitHub Actions](../.github/workflows/compatibility.yml)는 현재 공개된 정식 번들과 해당 커밋의 개발판을 각각 공식 밀리 e-ink **2.14.3.0** 원본에 적용합니다. 패치 이름은 `Millie KitKat reader experiment`입니다. 기본 선택 상태와 무관하게 해당 패치만 명시적으로 켭니다.

[Android 4.4.2 ARMv7 테스트](ci/run_arm.sh)는 버전 코드 232, 두 번의 프로세스 시작, TLS 초기화와 로그인 양식 표시를 확인합니다. 이어 60초간 로그인 화면이 유지되는지 관찰하고 두 입력란을 두 번씩 누릅니다. 설정 화면에서 돌아온 뒤에도 같은 프로세스에서 포커스와 키보드를 다시 확인합니다. 계정을 사용하거나 로그인 정보를 제출하지 않습니다. 이 리더의 [초기화 코드](experimental/kitkat2143/wrapper/membership/LocaleProvider.java)는 API 19에서 동작합니다.

## KitKat 모바일 서명

Android 4.4.2는 APK의 v1 서명을 검사합니다. [ReVanced Manager 2.6.0](https://github.com/ReVanced/revanced-manager/blob/v2.6.0/app/src/main/java/app/revanced/manager/domain/manager/KeystoreManager.kt#L42-L44)은 APK의 최소 SDK를 따르는 서명기를 사용합니다. 덮어 설치하려면 기존 설치본과 같은 서명 키를 사용하세요. 키가 다르면 v1 서명이 유효해도 업데이트할 수 없습니다. 앱 삭제 시 로컬 데이터가 사라질 수 있습니다.

## 빌드

Python 3.11 이상과 JDK 17 이상이 필요합니다. `java`를 PATH에 등록하거나 `MILLIE_JAVA`에 Java 실행 파일 경로를 지정하세요. 외부 도구는 공개 배포 URL에서 내려받고 [tools.lock.json](tools.lock.json)의 SHA-256으로 확인합니다.

저장소 루트에서 실행합니다.

```bash
python3 revanced/build.py
```

출력은 [`dist/millie-eink-patches-0.3.11.rvp`](dist/millie-eink-patches-0.3.11.rvp)와 [`dist/SHA256SUMS`](dist/SHA256SUMS)입니다. `.rvp`에는 JVM 클래스, Android DEX, 차이 데이터, Conscrypt ARMv7 라이브러리 및 라이선스 고지가 들어갑니다. 의존성 캐시와 중간 결과는 Git에서 제외한 `work/revanced/`에 생성됩니다.

번들 전체의 SHA-256을 재현하려면 [검증에 사용한 압축 환경](VERIFICATION.md)도 확인하세요.

빌드는 [2.14.3.0용 데이터](payloads/2.14.3.0/reader.zip)에서 `epub2143/`와 `META-INF/licenses/` 아래의 차이 데이터, 라이브러리와 고지만 읽습니다. 파일명과 내용의 SHA-256을 `READER_DIGEST`와 대조합니다. 패치의 JVM 클래스와 Android DEX는 소스에서 다시 컴파일합니다. `dist/`가 비어 있어도 빌드할 수 있습니다.

2.14.3.0을 갱신할 때는 [원본용 번들](experimental/kitkat2143/bundles/README.md)을 먼저 검증하세요. 데이터가 바뀌면 `build.py`의 `READER_DIGEST`를 갱신하고 다음 명령으로 데이터와 통합 번들을 함께 만듭니다. 기존 시험판용 `epub-update`에는 원본용 파일이 모두 들어 있지 않습니다.

```sh
python3 revanced/build.py --reader-bundle work/revanced/epub-bundle/millie-eink-2.14.3-reader-experiment.rvp
```

이미 포함된 차이 데이터로 번들을 빌드할 때는 APK가 필요하지 않습니다. 정당한 권한으로 획득한 공식 2.14.3.0 원본이 있으면 다음과 같이 패치 적용과 재적용 거부를 검사할 수 있습니다.

```bash
python3 revanced/build.py --test-apk /path/to/millie-app-2.14.3.0.apk
python3 -m unittest discover -s revanced/ci
python3 -m unittest discover -s revanced/experimental/kitkat2143/bundles
```

## APK 내용 검증

[적용 스크립트](ci/reader.py)는 [원본 SHA-256](compatibility.json)과 CLI의 성공 메시지를 확인합니다. [결과 검사](experimental/kitkat2143/bundles/verify_output.py)는 중복·누락·추가 파일을 확인하고 서명을 제외한 모든 항목을 원본 및 [기대값](experimental/kitkat2143/bundles/stock.py)과 비교합니다. 이전 정식판은 해당 태그의 SHA-256으로 검증한 번들에서 결과 해시를 읽습니다.

직접 만든 개발판 APK는 다음과 같이 검사합니다. Android SDK Build Tools 35.0.0의 `apksigner`와 `zipalign`을 사용합니다.

```bash
python3 revanced/experimental/kitkat2143/bundles/verify_output.py original.apk patched.apk
apksigner verify --verbose --min-sdk-version 19 --max-sdk-version 19 patched.apk
zipalign -c 4 patched.apk
```

원본과 패치된 APK, 서명 키, 테스트 기기의 데이터는 커밋하거나 배포하지 마세요. 패치의 진입점은 [ReVanced.kt](experimental/kitkat2143/bundles/ReVanced.kt)이며 배포용 데이터 생성 방법과 제한은 [리더 빌드 문서](experimental/kitkat2143/bundles/README.md)에 정리했습니다.

## 원격 패치 소스 배포

기본 브랜치는 `main`이며 [개발 및 병합 절차](../CONTRIBUTING.md)에 따라 작업을 `dev`에 병합합니다. [Pages 배포 작업](../.github/workflows/pages.yml)은 `main`의 `docs/`를 복사하고 [배포 스크립트](ci/publish_feeds.py)로 피드를 다시 생성합니다. 도메인은 `millie.hegelty.me`입니다.

ReVanced Manager에서 정식판은 `/patches.json`, 개발판은 `/dev/patches.json`을 사용합니다. 정식판은 GitHub의 `releases/latest`가 반환한 태그에서 버전과 체크섬을 읽고 그 릴리즈에 첨부된 `.rvp`를 가리킵니다. 개발판은 `origin/dev`의 버전과 번들을 사용합니다. 개발판은 2.14.3.0 전용입니다.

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

### 다음 정식 릴리즈의 사이트 전환

현재 정식 게시기는 개발판의 체크섬 두 개를 요구하므로 과거 0.3.9 파일과 해당 체크섬을 그대로 보관합니다. 새 번들은 ReVanced로만 빌드합니다. 다음 정식 릴리즈에서 다음 순서로 게시기를 전환합니다.

1. 검증한 `dev`를 정식 릴리즈 PR로 `main`에 병합합니다. 새 게시기는 이전 정식 태그와 이행용 체크섬을 읽고 ReVanced 피드만 게시합니다.
2. 릴리즈에는 검증한 `.rvp`만 첨부합니다. 정식·개발판 주소에서 각각 버전과 다운로드를 확인하고 기존 `/patches-bundle.json`과 `/dev/patches-bundle.json`이 모두 404인지 확인합니다.
3. 새 게시기가 동작한 뒤 보관 파일과 이행용 메타데이터를 `dev`에서 제거합니다. 이미 공개한 정식 태그와 첨부 파일은 유지합니다.

## 참고 자료와 라이선스

- [ReVanced Manager 2.6.0](https://github.com/ReVanced/revanced-manager/releases/tag/v2.6.0)
- [ReVanced Patcher 22.0.0 API](https://github.com/ReVanced/revanced-patcher/blob/v22.0.0/patcher/src/commonMain/kotlin/app/revanced/patcher/patch/Patch.kt)
- [ReVanced Library 4.0.1 패키징 구현](https://github.com/ReVanced/revanced-library/blob/v4.0.1/library/src/commonMain/kotlin/app/revanced/library/ApkUtils.kt)
- [Conscrypt 라이선스](licenses/Conscrypt-LICENSE) 및 [고지](licenses/Conscrypt-NOTICE)

사용 조건과 면책조항은 [README](../README.md)에 있습니다.
