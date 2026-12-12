# 2.14.3.0 전용 로컬 패치

ReVanced CLI 6.0.0과 Morphe Desktop 2.6.3에서 각각 시험했다. 대상은 `kr.co.millie.eink` 2.14.3.0이다. 공식 지원판 0.2.7, Manager 배포 피드와 분리한다. 두 종류의 패치는 입력이 다르므로 이어서 적용하지 않는다.

| 입력 | 패치 이름 | 범위 |
| --- | --- | --- |
| 공식 원본 2.14.3.0 | `Millie KitKat reader experiment` | 최소 API 19, VM 안전 모드, ARMv7 SQLCipher, Conscrypt, Dexposed 기반 UI·AndroidX·Room·한글·표지·EPUB 호환 코드, 뷰어와 드로어블 |
| 로컬 카르타 G `columns` 시험판 | `Millie KitKat EPUB update` | 서재에서 JSON 형식과 뷰어에서 글꼴을 준비하는 `types` 시험판으로 갱신. 보조 DEX와 외부 EPUB 스크립트만 변경 |

**공식 원본용 패치는 API 19에서 로그인 전에 종료된다.** 원래 런처, 기본 DEX, 보호 자산, 인증·DRM과 키 정책을 보존한다. API 19에 없는 키 생성 API를 대체하지 않는다. 키 요청·키 실패 진단, 로그인 양식·세션 쿠키 훅도 포함하지 않는다. 기존 시험판용 업데이트는 그 시험판의 환경과 제약을 그대로 물려받는다. 어느 번들로도 공식 원본에서 기존 계정 시험판을 만들 수 없다.

### 적용 전 확인

* ReVanced CLI에서는 `.rvp`, Morphe Desktop에서는 `.mpp` 파일 하나를 고른다. 동일 버전 번호만으로 입력을 구별할 수 없다. 아래 표는 빌더에서 확인한 입력 파일 전체의 SHA-256이다. 패치 실행 때에는 기본 DEX와 각 변경 대상의 원본도 검사한다.

| 이름 끝부분 | 빌드에 쓴 입력 APK | SHA-256 |
| --- | --- | --- |
| `reader-experiment` | 공식 2.14.3.0 | `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6` |
| `epub-update` | 기존 `columns` 시험판 | `bd7eb54d8563eea3460aba4fa4289d40d5f9e3f9c27f972c630b697b1e3809f0` |

* 기존 설치의 데이터를 유지하려면 해당 설치와 동일한 키로 결과 APK를 서명해야 한다. 아래 CLI 예시처럼 새 키를 만들면 기존 서명과 맞지 않을 수 있다. 계정 시험판의 API 19 키 정책 차이는 상위 실험 기록에 설명했다.

## 빌드와 검증

저장소 루트에서 JDK 17 이상과 Python 3.11 이상을 사용한다. 아래 시험은 JDK 21, Android SDK Build Tools 35.0.0과 [Morphe Desktop 2.6.3 전체 JAR](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.6.3)로 실행했다. 공통 빌더가 [고정한 컴파일러와 패처](../../../tools.lock.json)를 확인한다. 앱 파일, 계정 정보, 서명 키, 생성된 번들을 저장소에 넣지 않는다.

공식 원본용은 [기존 네이티브 시험 번들](../README.md) `work/revanced/millie-eink-2.14.3-kitkat-experiment.1.rvp`의 라이선스와 [UI 전용 빌드](../wrapper/build.sh) `--dexposed-viewer`의 결과가 필요하다. 빌더가 원본 APK의 SHA-256과 [변경 대상 11개 각각의 SHA-256](stock.py)을 확인한다. ZIP 시각이나 정렬이 달라도 비서명 내용이 같으면 통과한다. 기존 파일 중 7개만 교체하고 4개를 추가한다. 매니페스트와 뷰어 스크립트는 원본에서 복사할 구간과 새 바이트의 차이로 기록한다.

```bash
set -eu
umask 077
dir=revanced/experimental/kitkat2143
desktop=/path/to/morphe-desktop.jar
tools="$ANDROID_HOME/build-tools/35.0.0"
original=/path/to/official-2.14.3.0.apk
```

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
columns=work/revanced/millie-2.14.3.0-carta-g-columns.apk
types=work/revanced/millie-2.14.3.0-carta-g-types.apk
python3 "$dir/bundles/build_bundles.py" "$columns" "$types" \
  --morphe "$desktop" --android-tools "$tools"
```

출력은 `work/revanced/epub-bundle/`이다. `--morphe`를 생략하면 RVP만 생성한다. `--test`는 CLI 적용, 비서명 항목 전체 대조, 재적용 거부를 시험한다. `--android-tools`는 이 시험에 API 19 서명과 ZIP 정렬 검사를 추가한다. 임시 APK와 임시 키는 시험 후 삭제한다. 빌드 결과 목록은 요청한 시험이 모두 통과한 뒤 출력한다.

## 만든 번들 적용

패치 종류에 맞게 아래 네 변수를 지정한다. 검증용 `expected`는 빌드 단계에서 쓴 목표 APK다.

```bash
out=work/revanced/epub-bundle
name='Millie KitKat reader experiment'
stem=millie-eink-2.14.3-reader-experiment
input="$original"
expected="$viewer"
# 기존 시험판용은 위 네 줄 대신 아래를 사용한다.
# name='Millie KitKat EPUB update'
# stem=millie-eink-2.14.3-epub-update
# input="$columns"
# expected="$types"
```

두 CLI에서 패치는 기본 비활성이며 다른 패치와 함께 사용하지 않는다. ReVanced CLI 6은 원시 DEX를 그대로 써도 컴퓨터의 코어 수에 따라 중복 DEX를 생성할 수 있다. [ReVanced 어댑터](ReVanced.kt)는 원본·보조 DEX를 준비한 뒤 다시 컴파일할 중복 클래스 목록을 비운다. CLI의 `-b`는 RVP의 배포자 서명과 빌드 출처 검증을 생략하므로 여기서 직접 빌드한 로컬 번들에만 사용한다. CLI가 패치 실패 후에도 APK를 저장할 수 있으므로 성공 로그와 전체 내용 비교를 모두 확인한다.

```bash
java -jar work/revanced/tools/revanced-cli-6.0.0-all.jar patch \
  -p "$out/$stem.rvp" -b --exclusive -e "$name" --purge \
  --keystore "$out/local-test.keystore" -o "$out/$stem-rvp.apk" "$input"
python3 "$dir/compare_signing_payload.py" "$expected" "$out/$stem-rvp.apk"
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
python3 "$dir/compare_signing_payload.py" "$expected" "$out/$stem-mpp.apk"
"$tools/zipalign" -c 4 "$out/$stem-mpp.apk"
"$tools/apksigner" verify --min-sdk-version 19 "$out/$stem-mpp.apk"
```

## 확인한 범위

* [이번 `types` 빌드](../README.md#2026-12-13-첫-epub-화면용-json-변환-준비)는 직접 빌드한 계정 시험판에서 기동과 열람을 시험했다. 업데이트용 번들의 입력은 계속 `columns`다. 이전 `fonts` 버전에 덧씌우지 않는다. 두 CLI 적용 결과 모두 새 시험판과 비서명 내용이 일치했다.

* 이전 `fonts` 빌드의 [기존 계정 시험판 AVD 설치 결과](../README.md#2026-12-13-최신-revanced와-morphe-업데이트-설치-시험)에서 두 `epub-update` 적용본의 세션 복원, 서재 진입, 같은 EPUB 43장 배치와 페이지 왕복을 확인했다. `reader-experiment`로 공식 원본을 패치하면 API 19에서 로그인 전에 멈춘다. 실기기와 모바일 Manager는 시험하지 않았다.

* 두 입력과 두 형식의 네 조합에서 서명 항목을 제외한 1,363개 파일이 각 목표 APK와 일치했다. API 19 서명, 4바이트 ZIP 정렬, 같은 패치의 재적용 거부를 검사했다. 패키징 시험에는 AVD, 실제 계정이나 도서가 필요하지 않다. 기기 실행, 로그인, 열람 성능이나 모바일 Manager 적용은 이 시험에서 측정하지 않았다.
* 패치 실행 시 기본 DEX의 SHA-256을 공식 원본에 고정한다. [변경분 판독기](Delta.kt)는 원본과 결과의 길이 및 SHA-256을 모두 확인한다. 출력 APK의 전체 항목은 [독립 비교기](../compare_signing_payload.py)로 다시 검사한다.
* 다음 EPUB 시험판으로 갱신할 때는 검토한 두 APK의 SHA-256을 [빌더](build_bundles.py)의 `COLUMNS`와 `TARGET`에 순서대로 고정하고, 새 두 경로 및 별도 `--out`으로 다시 실행한다. 두 허용 파일 중 하나만 바뀐 경우도 지원한다. 공식 원본용은 새 UI 전용 빌드의 변경 항목을 검토하고 [목표 해시](stock.py)의 해당 항목만 갱신한다.

### 글꼴과 JSON 형식 준비를 포함한 로컬 산출물

| 파일 | SHA-256 |
| --- | --- |
| `millie-eink-2.14.3-reader-experiment.rvp` | `ad9f2e49abd34f7f353ddd7d64043e485997b56fdd4ac9b13f1b27bd723435e9` |
| `millie-eink-2.14.3-reader-experiment.mpp` | `9f5a7cb89a652e065a3d0845ac78277d70c4448fcbcaad2b821e0b85f95f8794` |
| `millie-eink-2.14.3-epub-update.rvp` | `f8c9515700e2c7e6522a7cb7d43cc0ed9a8876f0db11b3806b102d5342598e03` |
| `millie-eink-2.14.3-epub-update.mpp` | `9f1482a1931e3bc31a18d589934092beb7866c1135d485cd9b7435b074cd8827` |
