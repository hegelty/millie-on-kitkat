# Morphe의 AppCompat 언어 태그 호출 교체 실험

공개 AndroidX AppCompat 1.7.1의 실제 클래스가 일반 DEX에 있으면 Morphe Desktop이 KitKat에서 실패하는 명령을 교체합니다. **밀리 E-ink 2.14.3.0 공식본에서는 대상 클래스가 없어 교체 0건으로 종료됩니다.** 원본에 적용해 얻은 KitKat용 밀리 APK는 없습니다.

| Morphe Desktop에 전달한 입력 | 결과 |
| --- | --- |
| AppCompat 1.7.1 AAR의 클래스를 DEX로 빌드한 대조 APK (410개 클래스) | 1건 교체, 종료 코드 0 |
| 같은 AAR의 실제 대상 클래스·브리지·Activity만 있는 대조 APK (3개 클래스) | 1건 교체, 종료 코드 0 |
| 두 번째 대조 앱의 교체 완료본 | 원래 호출이 0건이어서 종료 코드 1 |
| 공식 밀리 2.14.3.0 (Morphe에서 80개 클래스 색인) | 대상 클래스 없음, 종료 코드 1. 결과 JSON은 `success: false`, 출력 APK 없음 |

패치는 정확한 클래스 `Landroidx/appcompat/app/AppCompatDelegateImpl$Api21Impl;`의 정적 메서드 `toLanguageTag(Ljava/util/Locale;)Ljava/lang/String;`만 선택합니다. 본문에 인수 하나를 받는 일반 `invoke-virtual` 형식의 `java.util.Locale.toLanguageTag()` 호출이 한 개 있어야 합니다. 패치는 수신 객체가 들어 있던 레지스터를 그대로 전달하면서 그 명령을 `invoke-static LanguageTags.toCompatLanguageTag(Locale)`로 교체합니다. 이 Kotlin 함수는 API 21 이상에서 플랫폼 메서드를 사용하고, KitKat에서는 사용자가 제안한 대로 언어·국가·변형을 조합합니다. 예를 들어 `rozaj_biske`의 밑줄은 그대로 남습니다. [패치 소스](LocaleCallPatch.kt) · [Kotlin 확장](LanguageTags.kt) · [KitKat의 고정 입력별 변환 결과](../locale/README.md)

## 번들 빌드 및 실행

저장소 루트에서 JDK 17 이상과 Android SDK Platform 35를 사용합니다. `desktop`은 공식 Morphe Desktop 2.6.3 전체 JAR의 경로이고, `fixture`는 아래 대조 앱 빌드의 출력 디렉터리입니다. 빌더는 Desktop JAR의 SHA-256을 확인하고 저장소에 고정된 Kotlin 컴파일러와 D8을 사용합니다. [Morphe Desktop 2.6.3](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.6.3) · [대조 앱 빌드](control/README.md)

```bash
desktop=/path/to/morphe-desktop.jar
fixture=/tmp/appcompat-control
platform="$ANDROID_HOME/platforms/android-35/android.jar"
bundle="$PWD/work/revanced/appcompat-locale-kitkat-experiment.1.mpp"
python3 revanced/experimental/kitkat2143/morphe/build_bundle.py "$desktop" "$platform" "$bundle"
java -jar "$desktop" list-patches --patches="$bundle" -u
java -jar "$desktop" patch --patches="$bundle" --exclusive --enable='Backport AppCompat Locale call' \
  --unsigned --result-file="$fixture/result.json" --out="$fixture/patched-raw.unsigned.apk" \
  "$fixture/original.apk"
```

같은 소스로 두 번 빌드한 MPP는 바이트 단위로 일치했습니다. SHA-256은 `018bcb5b5490774df8e08aea87ba2f9714e61066af974e6150715d7137783ae8`입니다. 공식 원본을 검사할 때에는 별도 출력 경로·결과 JSON을 지정하고 입력 APK를 바꿉니다. 시험 원본의 SHA-256은 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`입니다.

## 대조 앱을 순정 KitKat에서 실행

Morphe Desktop 2.6.3의 대조 앱 출력에는 원래 클래스들, 새 호환 클래스, 수정한 클래스가 `classes.dex`·`classes2.dex`·`classes3.dex`에 나뉘어 있습니다. 이 작은 대조 앱은 별도의 multidex 초기화 코드가 없어, API 19 시험에서는 D8으로 세 DEX를 하나로 병합한 후 정렬하고 같은 로컬 키로 서명합니다. 실제 순정 API 19 ARMv7에서 3-DEX 출력은 대상 클래스에 대해 `NoClassDefFoundError`를 냈고, 단일 DEX 출력은 로그에 `tag=ko-KR`를 남기고 화면에 `ko-KR`를 표시했습니다. 다음 명령은 위 패치가 성공한 대조 APK에 사용합니다.

```bash
set -e
sdktools="$ANDROID_HOME/build-tools/35.0.0"
r8="$PWD/work/revanced/tools/r8-8.13.17.jar"
stage=$(mktemp -d)
mkdir "$stage/input" "$stage/output"
unzip -q "$fixture/patched-raw.unsigned.apk" 'classes*.dex' -d "$stage/input"
java -cp "$r8" com.android.tools.r8.D8 --min-api 19 --lib "$platform" \
  --output "$stage/output" "$stage/input/"*.dex
test "$(ls "$stage/output")" = classes.dex
cp "$fixture/patched-raw.unsigned.apk" "$stage/single.apk"
zip -dq "$stage/single.apk" 'classes*.dex'
(cd "$stage/output" && zip -q "$stage/single.apk" classes.dex)
"$sdktools/zipalign" -f 4 "$stage/single.apk" "$stage/aligned.apk"
"$sdktools/apksigner" sign --ks "$fixture/control.p12" --ks-pass pass:android \
  --v4-signing-enabled false --out "$fixture/patched-single.apk" "$stage/aligned.apk"
"$sdktools/apksigner" verify --min-sdk-version 19 "$fixture/patched-single.apk"
```

## 상위 호출자의 API 19 분기 복구

`Restore KitKat configuration locales`는 일반 DEX에서 `AppCompatDelegateImpl.getConfigurationLocales(Configuration)`의 시작 부분을 수정합니다. API 19~20에서는 `LocaleListCompat.create(conf.locale)`를 반환합니다. API 21 이상은 원래 메서드의 첫 명령으로 분기합니다. 별도 Kotlin 함수나 확장 DEX를 추가하지 않습니다. 실행 시 AndroidX Core의 `LocaleListCompat.create(Locale...)`가 필요합니다. [패치 소스](ConfigurationLocalesPatch.kt)

원래 메서드에서 API 21 브리지 호출 또는 인라인된 플랫폼 직접 호출, 그리고 `LocaleListCompat.forLanguageTags(String)` 참조를 확인합니다. 입력에 대상 클래스·메서드가 없거나 이미 단일 로케일 생성 분기가 있는 경우에는 중단합니다. 확인된 두 형태 모두 인수 레지스터 앞에 지역 레지스터가 두 개 이상 있습니다.

```sh
caller="$PWD/work/revanced/appcompat-configuration-locales-kitkat.mpp"
python3 revanced/experimental/kitkat2143/morphe/build_bundle.py --caller "$desktop" "$platform" "$caller"
java -jar "$desktop" patch --patches="$caller" --exclusive --enable='Restore KitKat configuration locales' \
  --unsigned --result-file="$fixture/caller-result.json" --out="$fixture/caller-raw.unsigned.apk" "$input"
```

같은 소스로 두 번 빌드한 번들의 SHA-256은 `74af5290c495613dee81f36714c75a47a68424a1f84466f29fcfd663c87a4f22`였습니다. 위의 기본 빌드는 기존 하위 브리지 전용 번들을 생성합니다.

| 입력 | 결과 |
|---|---|
| 공개 AppCompat 1.7.1 메서드와 AndroidX Core 1.13.0을 포함한 D8 대조 앱 | 패치 전에는 순정 API 19 ARMv7에서 `NoSuchMethodError`로 종료됐습니다. 패치 출력의 두 DEX를 단일 DEX로 병합·서명한 뒤 같은 환경에서 앱 전면 화면의 TextView와 앱 로그에서 모두 `ko-KR`를 확인했습니다. 수정 APK SHA-256은 `b8001d908f0c108f6e94c91b6a1b755b668c2275b3304c10792ffa706411a40e`입니다. |
| 같은 공개 AppCompat 전체 AAR을 R8 8.13.17, 최소 API 23으로 최적화한 DEX | 패치 성공. 디스어셈블 결과 API 21 이상 분기는 원래의 첫 명령에 연결됐습니다. API 19 경로는 인라인된 플랫폼 호출에 도달하기 전에 반환합니다. |
| 이미 패치한 D8 대조 앱 | 기존 `LocaleListCompat.create`를 감지해 재적용 중단 |
| 공식 밀리 2.14.3.0 원본 | 일반 DEX에서 대상 클래스 `AppCompatDelegateImpl`을 찾지 못해 중단. 출력 APK가 생성되지 않았습니다. |

공개 AppCompat를 기본 DEX에 넣은 밀리 시험 APK에도 새 패치를 적용했습니다. 원래 런처와 ARMv7 SQLCipher를 보존하고 같은 키로 서명했습니다. 이전 시험 APK와 비교해 서명 정보를 제외하고 달라진 파일은 `classes.dex` 하나였습니다. 최종 DEX의 `getConfigurationLocales()`에서 API 19 경로가 `LocaleListCompat.create()`를 호출하고 즉시 반환하는 것을 확인했습니다. 시험 APK의 SHA-256은 `85973bc36f06b10a862a83798b5e04c1a5f3735b95cd18378a425f2b4f9698c6`입니다.

순정 Android 4.4.2 ARMv7에 이 APK 하나를 새로 설치했습니다. 원래 시작 화면(PID 1265)과 원래 로그인 화면 직접 실행(PID 1446) 모두 SQLCipher를 로드한 뒤 `Locale.toLanguageTag()`에서 종료됐습니다. 두 실행의 실패 참조 번호는 59,928이었고 수정한 기본 DEX의 메서드 ID는 총 7,653개였습니다. 실제 화면이 실행한 호출은 이 기본 DEX 밖에 있습니다. 로그인 양식에 도달한 횟수는 0/2입니다.
