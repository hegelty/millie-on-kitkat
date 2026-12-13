# 2.14.3.0 전용 로컬 패치

ReVanced CLI 6.0.0과 Morphe Desktop 2.6.3에서 각각 시험했다. 대상은 `kr.co.millie.eink` 2.14.3.0이다. 공식 지원판 0.2.7, Manager 배포 피드와 분리한다. 두 종류의 패치는 입력이 다르므로 이어서 적용하지 않는다.

| 입력 | 패치 이름 | 범위 |
| --- | --- | --- |
| 공식 원본 2.14.3.0 | `Millie KitKat reader experiment` | 최소 API 19, VM 안전 모드, ARMv7 SQLCipher, Conscrypt, Dexposed 기반 UI·AndroidX·Room·한글·표지·EPUB 호환 코드, 뷰어와 드로어블 |
| 로컬 카르타 G `columns` 시험판 | `Millie KitKat EPUB update` | 파일 캐시 읽기를 공유 잠금과 한 번의 정확한 배열 할당으로 바꾼 `filecache` 시험판으로 갱신. 이전 `writer`의 읽기 위치 변환기 참조 해제, 서재 복귀 시 JSON 변환기 준비, 글꼴 준비, 문서별 내장 JSON 변환, 경로 조합과 목차 검색, CSS 규칙 순회와 선택자 읽기, 서체와 문서 요소 목록 복사, 첫 페이지 위치 갱신 최적화 포함. 보조 DEX와 외부 EPUB 스크립트만 변경 |

**공식 원본용 패치는 API 19에서 로그인 전에 종료된다.** 원래 런처, 기본 DEX, 보호 자산, 인증·DRM과 키 정책을 보존한다. API 19에 없는 키 생성 API를 대체하지 않는다. 키 요청·키 실패 진단, 로그인 양식·세션 쿠키 훅도 포함하지 않는다. 기존 시험판용 업데이트는 그 시험판의 환경과 제약을 그대로 물려받는다. 어느 번들로도 공식 원본에서 기존 계정 시험판을 만들 수 없다.

### 적용 전 확인

* ReVanced CLI에서는 `.rvp`, Morphe Desktop에서는 `.mpp` 파일 하나를 고른다. 동일 버전 번호만으로 입력을 구별할 수 없다. 아래 표는 빌더에서 확인한 입력 파일 전체의 SHA-256이다. 패치 실행 때에는 기본 DEX와 각 변경 대상의 원본도 검사한다.

| 이름 끝부분 | 빌드에 쓴 입력 APK | SHA-256 |
| --- | --- | --- |
| `reader-experiment` | 공식 2.14.3.0 | `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6` |
| `epub-update` | 기존 `columns` 시험판 | `bd7eb54d8563eea3460aba4fa4289d40d5f9e3f9c27f972c630b697b1e3809f0` |

* 기존 설치의 데이터를 유지하려면 **해당 설치에 사용한 키**로 결과 APK를 서명해야 한다. 아래 ReVanced 예시의 `local-test.keystore`를 새로 만들면 기존 설치를 갱신할 수 없다. 계정 시험판의 API 19 키 정책 차이는 상위 실험 기록에 설명했다.

## 준비

저장소 루트에서 JDK 17 이상과 Python 3.11 이상을 사용한다. 아래 시험은 JDK 21, Android SDK Build Tools 35.0.0과 [Morphe Desktop 2.6.3 전체 JAR](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.6.3)로 실행했다. 공통 빌더가 [고정한 컴파일러와 패처](../../../tools.lock.json)를 확인한다. 앱 파일, 계정 정보, 서명 키, 생성된 번들을 저장소에 넣지 않는다.

```bash
set -eu
umask 077
dir=revanced/experimental/kitkat2143
desktop=/path/to/morphe-desktop.jar
tools="$ANDROID_HOME/build-tools/35.0.0"
original=/path/to/official-2.14.3.0.apk
columns=work/revanced/millie-2.14.3.0-carta-g-columns.apk
```

### 이미 만든 ZIP 사용

아래 명령은 [ZIP 검사기](package_bundles.py)가 있는 체크아웃에서 실행한다. `revision`은 ZIP을 만들 때 지정한 커밋의 SHA다. ZIP 안의 안내에는 이 값이 직접 들어 있다. 실행 전에 신뢰하는 저장소와 대조한다. 다른 커밋을 체크아웃했다면 그 안의 안내에서 기본값을 그대로 쓰지 말고 배포 시 명시한 SHA를 넣는다. 기존 `f1370fb` ZIP은 현재 검사기와 `revision=f1370fb`를 사용한다. 해당 커밋이 로컬 Git 이력에 있어야 한다.

```bash
archive=/path/to/millie-eink-2.14.3-kitkat-patches.zip
revision=$(git rev-parse HEAD)
out="$(mktemp -d)/bundles"
python3 "$dir/bundles/package_bundles.py" verify "$archive" --commit "$revision" --extract "$out"
(cd "$out" && sha256sum -c SHA256SUMS)
```

검사기는 지정한 커밋의 README에 기록된 네 해시와 대조하고, README의 커밋 링크, 체크섬 목록, ZIP 전체 바이트를 확인한 뒤 새 디렉터리에만 압축을 푼다. `--extract`를 빼면 검사만 한다. ReVanced CLI가 없으면 저장소 루트에서 `PYTHONPATH=revanced python3 -c 'from build import download_tools; download_tools()'`로 준비한다. 직접 빌드하는 절차를 건너뛰고 아래 **만든 번들 적용**으로 이동한다. 입력 APK 한 개만 준비하면 되며 목표 APK는 필요하지 않다.

## 직접 빌드와 검증

공식 원본용은 [기존 네이티브 시험 번들](../README.md) `work/revanced/millie-eink-2.14.3-kitkat-experiment.1.rvp`의 라이선스와 [UI 전용 빌드](../wrapper/build.sh) `--dexposed-viewer`의 결과가 필요하다. 빌더가 원본 APK의 SHA-256과 [변경 대상 11개 각각의 SHA-256](stock.py)을 확인한다. ZIP 시각이나 정렬이 달라도 비서명 내용이 같으면 통과한다. 기존 파일 중 7개만 교체하고 4개를 추가한다. 매니페스트와 뷰어 스크립트는 원본에서 복사할 구간과 새 바이트의 차이로 기록한다.

[네이티브 시험 APK 준비 방법](../README.md#실험-패치-적용-및-검증)에 따라 서명한 `input_apk`와 [뷰어용 Node 의존성](../wrapper/epub-es5.cjs)이 있는 `NODE_PATH`를 준비한다. 뷰어 변환에 사용한 버전은 상위 README의 `@babel/core@7.28.5` 설치 예에 있다. 아래 `dexposed`, `core`, `savedstate`는 각각 Dexposed 0.1.1, AndroidX Core 1.13.0, lifecycle-viewmodel-savedstate 2.8.1 AAR 파일 경로이다. 새로 만든 중간 APK는 서명하지 않는다.

```bash
work=$(mktemp -d)
viewer="$work/base.apk"
MILLIE_2143_ORIGINAL_APK="$original" \
MILLIE_CONSCRYPT_AAR=work/revanced/tools/conscrypt-android-2.5.2.aar \
bash "$dir/wrapper/build.sh" "$input_apk" "$ANDROID_HOME/platforms/android-35/android.jar" \
  "$tools" "$desktop" "$work" "$viewer" --dexposed-viewer "$dexposed" "$core" "$savedstate"
python3 "$dir/bundles/build_bundles.py" --stock "$original" "$viewer" \
  --morphe "$desktop" --android-tools "$tools"
```

기존 시험판용은 아래 두 로컬 APK가 모두 있을 때만 빌드한다. `classes2.dex`와 `assets/epubViewer/dist/app_eink.js`의 변경분만 포함한다. 보조 DEX 전체를 번들에 복사하지 않는다.

```bash
writer=work/revanced/millie-2.14.3.0-carta-g-writer.apk
python3 "$dir/bundles/build_bundles.py" "$columns" "$writer" \
  --morphe "$desktop" --android-tools "$tools"
```

출력은 `work/revanced/epub-bundle/`이다. `--morphe`를 생략하면 RVP만 생성한다. `--test`는 CLI 적용, 비서명 항목 전체 대조, 재적용 거부를 시험한다. `--android-tools`는 이 시험에 API 19 서명과 ZIP 정렬 검사를 추가한다. 임시 APK와 임시 키는 시험 후 삭제한다. 빌드 결과 목록은 요청한 시험이 모두 통과한 뒤 출력한다.

### ZIP 재생성

네 파일의 해시가 아래 표와 같은 커밋을 선택한다. `--bundles`는 빌드 결과 디렉터리를 가리키며 생략하면 기본 경로를 쓴다. 도구가 커밋에 저장된 README의 상대 링크를 해당 SHA의 GitHub 링크로 바꾸고, 파일 순서와 시각을 고정해 번들 네 개, README와 `SHA256SUMS`만 담는다. 기존 ZIP은 덮어쓰지 않는다.

```bash
out=work/revanced/epub-bundle
revision=$(git rev-parse HEAD)
archive="$(mktemp -d)/millie-eink-2.14.3-kitkat-patches.zip"
python3 "$dir/bundles/package_bundles.py" build "$archive" --commit "$revision" --bundles "$out"
python3 "$dir/bundles/package_bundles.py" verify "$archive" --commit "$revision"
```

## 만든 번들 적용

ZIP 검사기의 `--commit`은 결과 APK 검사기에 전달되지 않는다. [결과 검사기](verify_output.py)는 현재 체크아웃의 해시를 사용한다. ZIP을 만들 때의 커밋에서 아래 절차를 실행한다. 다른 버전의 작업 트리를 유지하려면 `git worktree add --detach /path/to/verification "$revision"`으로 별도 체크아웃을 준비할 수 있다.

ZIP을 풀었으면 위에서 지정한 `out`을 유지한다. 직접 빌드했다면 빌드 결과 디렉터리를 쓴다. 패치 종류에 맞게 이름과 입력을 지정한다.

```bash
out=${out:-work/revanced/epub-bundle}
name='Millie KitKat reader experiment'
stem=millie-eink-2.14.3-reader-experiment
input="$original"
# 기존 시험판용은 위 세 줄 대신 아래를 사용한다.
# name='Millie KitKat EPUB update'
# stem=millie-eink-2.14.3-epub-update
# input="$columns"
```

두 CLI에서 패치는 기본 비활성이며 다른 패치와 함께 사용하지 않는다. ReVanced CLI 6은 원시 DEX를 그대로 써도 컴퓨터의 코어 수에 따라 중복 DEX를 생성할 수 있다. [ReVanced 어댑터](ReVanced.kt)는 원본·보조 DEX를 준비한 뒤 다시 컴파일할 중복 클래스 목록을 비운다. CLI의 `-b`는 RVP의 배포자 서명과 빌드 출처 검증을 생략하므로 직접 빌드했거나 신뢰하는 커밋의 해시와 대조한 로컬 번들에만 사용한다. CLI가 패치 실패 후에도 APK를 저장할 수 있으므로 성공 로그와 전체 내용 비교를 모두 확인한다.

```bash
java -jar work/revanced/tools/revanced-cli-6.0.0-all.jar patch \
  -p "$out/$stem.rvp" -b --exclusive -e "$name" --purge \
  --keystore "$out/local-test.keystore" -o "$out/$stem-rvp.apk" "$input"
python3 "$dir/bundles/verify_output.py" "$input" "$out/$stem-rvp.apk"
"$tools/zipalign" -c 4 "$out/$stem-rvp.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$out/$stem-rvp.apk"
```

Morphe Desktop 2.6.3의 기본 서명 결과에서 API 19 검증이 `Missing META-INF/MANIFEST.MF`로 실패했다. 아래처럼 미서명 APK를 정렬하고 Android SDK로 v1 서명한다. `ks`에는 본인의 로컬 시험용 서명 키 저장소를 지정한다. [Morphe 어댑터](Morphe.kt)는 공식 원본용 패치에서만 Desktop 내부 설정의 원본 APK를 읽는다. 원시 모드에서 매니페스트와 드로어블을 디코딩하지 않고 정확한 바이너리로 다루기 위한 방법이다. 다른 패처 버전에서의 동작은 확인하지 않았다.

```bash
ks=/path/to/local-test.p12
java -jar "$desktop" patch -p "$out/$stem.mpp" --exclusive -e "$name" \
  --unsigned --save-original=OFF -o "$out/$stem-raw.apk" "$input"
"$tools/zipalign" -f 4 "$out/$stem-raw.apk" "$out/$stem-aligned.apk"
"$tools/apksigner" sign --ks "$ks" --min-sdk-version 19 \
  --v1-signing-enabled true --v4-signing-enabled false \
  --out "$out/$stem-mpp.apk" "$out/$stem-aligned.apk"
python3 "$dir/bundles/verify_output.py" "$input" "$out/$stem-mpp.apk"
"$tools/zipalign" -c 4 "$out/$stem-mpp.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$out/$stem-mpp.apk"
```

[결과 검사기](verify_output.py)는 입력 APK 전체의 SHA-256으로 종류를 구분한다. 서명 항목을 제외하고, 변경·추가 파일은 고정된 해시와 대조하고 나머지는 입력과 대조한다. 공식 원본용은 7개 변경과 4개 추가, 기존 시험판용은 2개 변경을 포함해 각각 총 1,363개를 검사한다. 출력 APK의 서명과 정렬은 위 SDK 명령으로 따로 확인한다.

### 기존 시험판에 업데이트 설치

`columns`와 `writer`는 `android:testOnly=true`다. 위 검사에 통과하고 기존 설치와 서명 키가 같은 `epub-update` 결과 하나를 선택한다. 아래 예시는 연결된 시험 기기가 한 대일 때 기존 데이터를 유지하며 설치한다. 서명 불일치 오류가 나면 기존 앱을 삭제하지 말고 서명 키를 확인한다.

```bash
adb install -r -t "$out/$stem-rvp.apk"
# Morphe 결과를 골랐다면 위 명령 대신 실행한다.
# adb install -r -t "$out/$stem-mpp.apk"
```

## 확인한 범위

* [이번 `filecache` 빌드](../README.md#2026-12-13-epub-파일-캐시-읽기의-전역-잠금과-이중-복사-줄이기)는 앱 개인 파일 캐시에서 한 항목을 읽는 동안 클래스 전체의 단조 잠금을 잡지 않는다. 여러 읽기는 공유 잠금에서 진행하고 쓰기·삭제는 배타 잠금을 사용한다. 파일을 정확한 길이의 배열로 한 번만 읽어 기존 `ByteArrayOutputStream`과 `toByteArray()`의 두 번째 대형 복사를 없앤다. 두 CLI 모두 `columns`에 `epub-update`를 적용했고, 목표 APK와 서명 외 1,363개 항목이 일치했다.
* [이전 `writer` 빌드](../README.md#2026-12-13-epub-페이지-전환과-읽기-위치-변환기의-수명)는 서재에서 미리 준비한 `PageLocation.getToJson` 변환기를 처음 사용할 때 캐시에서 변환기와 읽기·쓰기 설정에 대한 참조를 지운다. 읽기 위치는 그대로 변환하며, 다음 호출에서는 기존 팩토리가 만든 변환기를 다시 캐시할 수 있다.
* [직전 `selector` 빌드](../README.md#2026-12-13-epub-서재-탭부터-배치-완료와-연속-터치까지)는 확인한 `lineSpacing` 콜백에서 CSS 규칙의 `selectorText`를 한 번만 읽는다. 줄 높이 계산과 스타일 적용은 그대로 두고, 같은 규칙을 다시 처리할 때는 선택자를 새로 읽는다.
* [이전 `lookup` 빌드](../README.md#2026-12-13-epub-목차의-장-검색과-터치-평균-측정)는 배치 중 목차에서 장을 찾을 때 각 항목의 `href`가 그대로면 `/`로 나눈 두 번째 부분을 재사용한다. 매번 원래 순서로 검색해 처음 일치하는 장을 반환한다. 장 목록이 교체되거나 별도 `find`를 쓰면 기존 검색 함수를 호출한다.
* [이전 `nodes` 빌드](../README.md#2026-12-13-epub-장별-노드-목록-복사와-문서-전달-전-cpu-시간)는 장을 열 때 이미지, 스크립트, 스타일, 대화상자와 링크를 찾는 `querySelectorAll` 결과를 `scope.nodes`로 복사한다. 원래 순서대로 새 배열을 만들고, 각 요소의 처리와 이미지 대기는 유지한다. 변환 함수를 쓸 수 없거나 `NodeList`에 별도 반복자가 있으면 기존 `Array.from`을 사용한다.
* [이전 `settle` 빌드](../README.md#2026-12-13-epub-글꼴-전송과-첫-페이지-위치-갱신)는 저장 폭과 고정 행 검사를 통과하고 전체 실측을 마친 뒤 대기 중인 요청이 없을 때만 마지막 일반 위치 갱신 타이머의 대기를 250ms에서 0ms로 바꾼다. 스크롤 대기 시간은 유지한다.
* [이전 `shelf` 빌드](../README.md#2026-12-13-epub-서재-복귀와-재열기-준비)는 첫 준비 시점을 서재의 `onResume`으로 유지했다. 이전 뷰어의 창이 닫히는 중에도 서재에서 JSON 읽기 네 곳과 쓰기 두 곳에 쓸 변환기를 다시 준비한다.
* ZIP을 만들거나 검증할 때 같은 입력용 ReVanced·Morphe 번들의 `epub2143/` 파일과 `META-INF/licenses/` 고지도 서로 대조한다. 한쪽에서 파일이 다르거나 빠진 경우, 같은 경로가 중복되거나 뷰어 차분이 없으면 거부한다. 공식 원본용은 패치 데이터 12개와 고지 5개, 기존 시험판용은 패치 데이터 2개가 두 형식에서 모두 일치했다.
* [이전 `families` 빌드](../README.md#2026-12-13-epub-서체-목록-복사와-할당-비용)는 두 CLI에서 각각 `columns`에 `epub-update`를 적용하고 서명해 API 19 AVD에 차례로 설치했다. 원래 런처에서 서재와 같은 책의 43장 배치, 첫 탭과 페이지 왕복, 설치본과 서명본의 바이트 일치를 확인했다.
* [이전 `scope` 빌드](../README.md#2026-12-13-epub-스타일-적용-전-규칙-복사)는 직접 빌드한 시험판과 두 CLI의 `epub-update` 적용본을 API 19에 차례로 설치했다. 기존 세션 복원, 서재 진입, 43장 배치와 페이지 왕복을 확인했다. 두 적용본은 직접 빌드한 APK와 서명 외 내용이 같다. 패처에 넣는 APK는 `columns`다.
* [이전 `path` 빌드](../README.md#2026-12-13-epub-경로-조합의-배열-복사-줄이기)는 직접 빌드한 계정 시험판과 두 CLI의 `epub-update` 적용본에서 기동과 열람을 시험했다. 같은 서명 키로 차례로 설치해 기존 세션 복원, 서재 진입, 같은 EPUB의 43장 배치와 페이지 왕복을 확인했다. 패처에 넣을 APK는 계속 `columns`다. 이전 `fonts`, `types`, `frame`, `path`, `sheet` 또는 `scope` APK를 패처의 입력으로 사용하지 않는다.
* 공식 원본용 `reader-experiment`는 API 19에서 로그인 전에 멈춘다. 실기기와 모바일 Manager는 시험하지 않았다.
* 두 입력과 두 형식의 네 조합에서 서명 항목을 제외한 1,363개 파일이 각 목표 APK와 일치했다. API 19 서명, 4바이트 ZIP 정렬, 같은 패치의 재적용 거부를 검사했다. 패키징 시험에는 AVD, 실제 계정이나 도서가 필요하지 않다.
* 패치 실행 시 기본 DEX의 SHA-256을 공식 원본에 고정한다. [변경분 판독기](Delta.kt)는 원본과 결과의 길이 및 SHA-256을 모두 확인한다. 출력 APK의 전체 항목은 [독립 비교기](../compare_signing_payload.py)로 다시 검사한다.
* 다음 EPUB 시험판으로 갱신할 때는 검토한 두 APK의 SHA-256을 [빌더](build_bundles.py)의 `COLUMNS`와 `TARGET`에 순서대로 고정하고, 새 두 경로 및 별도 `--out`으로 다시 실행한다. 두 허용 파일 중 하나만 바뀐 경우도 지원한다. 공식 원본용은 새 UI 전용 빌드의 변경 항목을 검토하고 [목표 해시](stock.py)의 해당 항목만 갱신한다. 두 판의 JS 해시는 공유한다. 기존 시험판 보조 DEX가 바뀔 때만 [결과 검사기](verify_output.py)의 해당 해시를 함께 갱신한다.

### 파일 캐시 읽기 잠금을 조정한 로컬 산출물

| 파일 | SHA-256 |
| --- | --- |
| `millie-eink-2.14.3-reader-experiment.rvp` | `cc305f26887d3feed97c856c6b6376b13b60d6cb95d1dc19e8487e81dd0cb307` |
| `millie-eink-2.14.3-reader-experiment.mpp` | `0e756e4caf9aa737adb4e57ef2f0e979bcdf21f437708e2d48d7a78bcf5af4a7` |
| `millie-eink-2.14.3-epub-update.rvp` | `427bdc4c0f4657611e73bf755359acaf0b74f19227663ba8a548b40ffb928fc7` |
| `millie-eink-2.14.3-epub-update.mpp` | `8cbed75df6b343a64fbbfbf81715e6ecf4ad45400847edf7a25d34f1379011e7` |
