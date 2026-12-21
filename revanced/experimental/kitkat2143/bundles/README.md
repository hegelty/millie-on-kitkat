# 밀리 e-ink 2.14.3.0 KitKat 실험 패치

**공식 원본에는 `reader-experiment` 한 개만 적용한다.** ReVanced CLI 6.0.0과 Morphe Desktop 2.6.3에서 검증했다. 두 입력에서 같은 APK 내용이 만들어진다. 패치를 이어서 적용하지 않는다.

| 입력 | 패치 이름 | 범위 |
| --- | --- | --- |
| 공식 원본 2.14.3.0 | `Millie KitKat reader experiment` | 최소 API 19, VM 안전 모드, ARMv7 SQLCipher, Conscrypt, 재서명 호환, AndroidX·Room, 키 생성, 로그인 화면, 서재 한글·표지, 검색 페이지, EPUB 열람·배치·터치·파일 캐시 |
| 로컬 카르타 G `columns` 시험판 | `Millie KitKat EPUB update` | 매니페스트·보조 DEX·위젯·아이콘·로그인 화면·검색·EPUB 스크립트 갱신. 기존 진단 액티비티와 시험 전용 설치 속성 제거 |

**키 보호 차이**  API 19에서만 기존 AndroidKeyStore에 RSA 2048 키를 만들도록 요청을 변환한다. 원본의 복호화 전용 용도, 다이제스트와 패딩 제한을 시스템에서 강제할 수 없다. 같은 UID의 코드가 키를 서명에도 이용할 수 있다. 시험용 계정을 권장한다. 인증·구독·도서 권한은 그대로 필요하다. 검색 WebView의 쿠키 설정은 생략하므로 검색 기능에는 제한이 있을 수 있다.

### 개발판의 초기화와 검색

호환 어댑터는 초기화 중 같은 컨텍스트와 클래스 로더에서 한 번만 연다. 등록을 마치거나 로더가 바뀌면 임시 DEX와 최적화 파일을 정리한다. 책장 행의 제목과 권수 ID는 레이아웃 콜백 한 번에 두 개만 조회한다.

검색어나 정렬이 바뀌면 첫 페이지를 요청하고 이전 요청의 늦은 응답을 무시한다. 검색을 지우면 진행 중인 응답도 무효화한다. [검색 패치](../wrapper/search_compat.py)는 원본과 결과 스크립트의 해시를 검사하며 두 패처에 변경분만 포함한다.

저장소 루트에서 아래 명령으로 실제 2.14.3.0 스크립트를 가상 응답으로 시험할 수 있다. Node와 acorn이 필요하다. 원본 파일은 로컬 임시 디렉터리에만 둔다.

```sh
(
  set -eu
  work=$(mktemp -d)
  trap 'rm -f "$work/index-legacy.js" && rmdir "$work"' EXIT
  unzip -p "$MILLIE_2143_ORIGINAL_APK" assets/searchPage/live/assets/index-legacy.js > "$work/index-legacy.js"
  MILLIE_SEARCH_ASSET="$work/index-legacy.js" node --test revanced/experimental/kitkat2143/wrapper/search-compat.test.cjs
)
```

### 개발판의 EPUB 스크립트

앱이 갱신한 EPUB 라이브러리를 HTML에 넣어 보낸 경우, [변환기](../wrapper/membership/EpubLayoutBatch.java)가 로컬 뷰어 경로와 문서 구조를 확인한 뒤 작은 `app_eink_inline.js`를 선택한다. 내장 라이브러리용 표식이 있거나 문서를 판별할 수 없으면 기존 `app_eink.js`를 유지한다. 두 패처 모두 먼저 원래 두 스크립트로 전체 뷰어를 만든다. 이 결과에 같은 [추가 델타](Delta.kt)를 적용해 작은 파일을 구성한다.

### 0.3.9 EPUB 메뉴와 KitKat 호환성

EPUB 뷰어에서 아이콘과 글자 모두 해당 메뉴를 연다. 앱이 사용하는 글꼴, 이미지 디코더, 파일 위치 재설정과 화면 배치에 KitKat용 처리를 추가했다. 시스템의 평문 전송 정책을 조회할 수 없는 API 19에서 OkHttp는 평문 HTTP를 거절한다. HTTPS 인증서 검증은 그대로다. [3,296개 참조의 분류와 로그인된 AVD 검증 결과](../audit/README.md)를 참고한다.

### 0.3.8 Android 4.4.2 화면 전환과 API 호환성

서재 탭과 책장 이름을 누르면 상위 행의 클릭 동작이 실행된다. 책장 상세 화면에서 표지와 글자 영역을 분리했다. 화면 전환, 인셋, 스크롤, 알림, 언어 처리, 접근성 등에서 API 19용 구현을 사용한다. 호환 어댑터의 정적 검사 결과와 전체 앱의 남은 참조는 [API 검사 보고서](../audit/README.md)에서 확인할 수 있다.

### 0.3.7 책장과 KitKat 위젯

책장 행과 설정 대화상자에서 라디오 버튼을 만들 때 Android 4.4.2에 없는 `CompoundButton.getButtonDrawable()`을 호출하던 문제를 수정했다. Core 1.13.0의 플랫폼 버전 분기를 복원하고 다운로드·글꼴 화면의 벡터 리소스 세 개를 KitKat용 도형으로 교체했다. 서재는 상단 도구와 하단 페이지 버튼 사이의 높이를 두 행에 나누고 표지와 다운로드 버튼의 중심을 맞춘다.

[API 검사 및 기기 시험](../audit/README.md)에 검사 범위와 재현 방법을 정리했다. 아래 네 개의 단독 번들은 원본과 기존 `columns` 시험판에서 같은 결과물을 생성한다.

### 0.3.6 상위 창의 좌우 여백

서재와 EPUB 뷰어에서 Android의 콘텐츠 영역을 감싸는 상위 뷰까지 확인한다. 양쪽에 공통으로 들어간 여백을 제거하고 상하 여백과 한쪽에만 있는 시스템 바 공간은 유지한다. 화면 밀도와 책 본문 여백 설정은 바꾸지 않는다.

Android 4.4.2 ARMv7 에뮬레이터(1072×1448, 320dpi)에서 로그인 없이 서재 XML을 불러와 시험했다. 상위 뷰에 좌우 84px씩 패딩을 준 조건에서 구분선과 도서 목록 너비가 0.3.5의 904px에서 0.3.6의 1072px로 늘었다. 패딩이 없는 조건에서는 두 버전 모두 1072px였다. 기본 상태창 표시 여부를 전환하고 첫 그리기 직전에도 좌우 패딩을 넣었다. 네 조건에서 모두 서재 상단 바, 목록, 하단 바 너비는 1072px였고 상단 바의 시작점은 상태창 표시 시 y=50, 숨김 시 y=0이었다. 84px은 사진을 참고한 시험값이다. 카르타 펌웨어가 앱에 할당한 창 크기는 별도 확인이 필요하다.

### 12월 17일 화면 폭 조정

개발판 0.3.5는 KitKat에서 서재 탭 네 개와 하단 페이지 버튼이 남은 가로 폭을 나눠 쓰고 EPUB 동작 메뉴를 같은 폭의 두 열로 표시한다. 책 본문 글꼴과 기기 밀도는 유지한다. [ReVanced 개발판](https://millie.hegelty.me/dev/patches.json)과 [Morphe 개발판](https://millie.hegelty.me/dev/patches-bundle.json)에서 같은 패치를 선택할 수 있다. [모바일 서명 안내](../../../README.md#kitkat-모바일-서명)를 참고한다.

### 12월 17일 로그인 입력 수정

로그인 화면이 만들어질 때 두 입력란의 터치 포커스와 커서 표시가 켜진다. 로고와 입력란이 상단 가까이에 표시된다. Morphe 개발판은 [패치 소스](https://millie.hegelty.me/dev/patches-bundle.json)를 새로고침하고 0.3.4 이상에서 공식 원본을 다시 패치한다. 아래 체크섬은 이 커밋에서 만든 개별 시험 번들에 해당한다.

### 12월 14일 EPUB 진행 표시 시험판

책을 열면 준비 상태를 표시한다. 뷰어가 첫 장을 표시하기 시작하면 아래쪽에 배치 안내가 나오고, 처리한 장 수를 아는 경우에만 비율을 표시한다. 이 비율은 남은 시간이나 독서 진도와 다르다. 마지막 장을 처리하면 마무리 안내를 표시하고 실제 배치가 끝나면 완료 안내를 2초간 표시한다.

[기존 0.3.0 배포 파일의 체크섬과 적용 안내](https://github.com/hegelty/millie-on-kitkat/blob/0a42f3e/revanced/experimental/kitkat2143/bundles/README.md)는 별도로 확인할 수 있다.

단면 EPUB에서 글꼴과 장 너비가 달라져도 저장한 글자를 기준으로 위치를 다시 계산한다. 사용자가 이동하면 이전 위치로 되돌리지 않는다. 장 끝에 내용이 있는지 확인하는 작업과 화면 끝의 글자를 찾는 작업을 줄였다. 서재에서는 KitKat의 행·열 접근성 정보를 사용한다. 터치로 입력란을 선택하면 화면 키보드가 열린다. 입력란 위 여백을 줄이고 한글 안내와 로그인 버튼에 앱의 글꼴을 적용했다. 기존 0.3.0 배포본과 파일 이름이 같으므로 아래 SHA-256으로 구분한다. 공식 2.14.3.0 APK를 다시 패치하고, 이전 설치와 같은 서명 키로 서명한 후 덮어 설치한다. 이미 패치된 APK에는 재적용하지 않는다.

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

아래 명령은 [ZIP 검사기](package_bundles.py)가 있는 체크아웃에서 실행한다. `revision`은 ZIP을 만들 때 지정한 커밋의 SHA다. ZIP 안의 안내에는 이 값이 직접 들어 있다. 실행 전에 신뢰하는 저장소와 대조한다. 다른 커밋을 체크아웃했다면 그 안의 안내에서 기본값을 그대로 쓰지 말고 배포 시 명시한 SHA를 넣는다. 해당 커밋이 로컬 Git 이력에 있어야 한다.

```bash
archive=/path/to/millie-eink-2.14.3-kitkat-patches.zip
revision=$(git rev-parse HEAD)
out="$(mktemp -d)/bundles"
python3 "$dir/bundles/package_bundles.py" verify "$archive" --commit "$revision" --extract "$out"
(cd "$out" && sha256sum -c SHA256SUMS)
```

검사기는 지정한 커밋의 README에 기록된 네 해시와 대조하고, README의 커밋 링크, 체크섬 목록, ZIP 전체 바이트를 확인한 뒤 새 디렉터리에만 압축을 푼다. `--extract`를 빼면 검사만 한다. ReVanced CLI가 없으면 저장소 루트에서 `PYTHONPATH=revanced python3 -c 'from build import download_tools; download_tools()'`로 준비한다. 직접 빌드하는 절차를 건너뛰고 아래 **만든 번들 적용**으로 이동한다. 입력 APK 한 개만 준비하면 되며 목표 APK는 필요하지 않다.

## 직접 빌드와 검증

[기존 네이티브 시험 번들](../README.md) `work/revanced/millie-eink-2.14.3-kitkat-experiment.1.rvp`의 라이선스와 [통합 빌드](../wrapper/build.sh)가 필요하다. 빌더는 원본 APK와 [변경·추가 항목 20개](stock.py)의 SHA-256을 대조한다. 매니페스트·뷰어·재서명 호환 자산은 차분으로 기록한다.

통합 뷰어 빌드는 Linux x86-64용 Android NDK r25c를 사용한다. `ANDROID_NDK_HOME`에 NDK 경로를 지정한다. [빌드 스크립트](../wrapper/build_frame_opacity.sh)가 API 19용 ARMv7 [화면 불투명도 검사](../wrapper/frame_opacity.c)를 컴파일한다. 두 패처의 공식 원본용 번들과 `columns` 업데이트 번들에 같은 라이브러리가 포함된다.

[네이티브 시험 APK 준비 방법](../README.md#실험-패치-적용-및-검증)에 따라 서명한 `input_apk`와 [뷰어용 Node 의존성](../wrapper/epub-es5.cjs)이 있는 `NODE_PATH`를 준비한다. 뷰어 변환에 사용한 버전은 상위 README의 `@babel/core@7.28.5` 설치 예에 있다. 아래 `dexposed`, `core`, `savedstate`는 각각 Dexposed 0.1.1, AndroidX Core 1.13.0, lifecycle-viewmodel-savedstate 2.8.1 AAR 파일 경로이다. 새로 만든 중간 APK는 서명하지 않는다.

```bash
work=$(mktemp -d)
viewer="$work/base.apk"
MILLIE_2143_ORIGINAL_APK="$original" \
MILLIE_CONSCRYPT_AAR=work/revanced/tools/conscrypt-android-2.5.2.aar \
bash "$dir/wrapper/build.sh" "$input_apk" "$ANDROID_HOME/platforms/android-35/android.jar" \
  "$tools" "$desktop" "$work" "$viewer" --dexposed-viewer "$dexposed" "$core" "$savedstate"
python3 "$dir/wrapper/m7a_compat.py" "$viewer" "$work/reader.apk"
python3 "$dir/bundles/build_bundles.py" --stock "$original" "$work/reader.apk" \
  --morphe "$desktop" --android-tools "$tools"
```

기존 시험판용은 위 결과와 `columns` APK가 있을 때만 빌드한다.

```bash
python3 "$dir/bundles/build_bundles.py" "$columns" "$work/reader.apk" --morphe "$desktop" --android-tools "$tools"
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

Morphe Desktop 2.6.3의 기본 서명 결과에서 API 19 검증이 `Missing META-INF/MANIFEST.MF`로 실패했다. 아래처럼 미서명 APK를 정렬하고 Android SDK로 v1 서명한다. `ks`에는 본인의 로컬 시험용 서명 키 저장소를 지정한다. [Morphe 어댑터](Morphe.kt)는 두 패치 모두에서 Desktop 내부 설정의 원본 APK를 읽는다. 원시 모드에서 매니페스트와 드로어블을 디코딩하지 않고 정확한 바이너리로 다루기 위한 방법이다. 다른 패처 버전에서의 동작은 확인하지 않았다.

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

[결과 검사기](verify_output.py)는 입력 APK 전체의 SHA-256으로 종류를 구분한다. 변경·추가 파일은 고정된 해시와 대조하고 나머지는 입력과 대조한다. 현재 소스에서는 두 입력 모두 서명을 제외한 1,365개 항목을 검사한다. 공식 원본에서는 14개를 변경하고 6개를 추가한다. 기존 `columns` 시험판에서는 10개를 변경하고 인라인 뷰어와 화면 불투명도 검사 라이브러리를 추가한다.

### 설치

서명과 검사에 통과한 결과 APK 하나만 설치한다. 기존 설치를 갱신하려면 같은 서명 키를 사용한다. 서명 오류가 나면 앱 삭제 시 로컬 데이터가 사라질 수 있으므로 기존 키부터 확인한다.

```bash
adb install -r "$out/$stem-rvp.apk"
# Morphe 결과를 선택했다면 위 명령 대신 다음을 사용한다.
# adb install -r "$out/$stem-mpp.apk"
```

## 확인한 범위

2026-12-18 개발판 0.3.9에서는 두 입력과 두 패처의 네 조합 모두 서명 외 1,364개 항목이 당시 통합 빌드와 일치했다. 두 패처 모두 재적용을 거부했다. API 19 서명과 ZIP 정렬 검사도 통과했다. [기기 검증과 제한](../RELEASE-0.3.0.md), [기존 EPUB 실험 기록](../README.md)을 참고한다.

### 2026-12-18 개발판 0.3.9 단독 번들 SHA-256

| 파일 | SHA-256 |
| --- | --- |
| `millie-eink-2.14.3-epub-update.mpp` | `fa179959d843832d52160d23538bd99d64f5fcf5e67e0ddc9477fda12062db95` |
| `millie-eink-2.14.3-epub-update.rvp` | `94e7c71ebf7d0059fe2cb95d46247cf0280de6d6b45810df46cf99a6560a578d` |
| `millie-eink-2.14.3-reader-experiment.mpp` | `d013e7872ff833a50552ca4d4073fc36b63ed95fa8106f802e54c1fa42ceeae1` |
| `millie-eink-2.14.3-reader-experiment.rvp` | `083082c2f55f6935198ca1cbc1b2f0b807d6013a33491d5296c82c4b37f7248b` |
