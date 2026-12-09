# 순정 Android 4.4용 AppCompat 호출 대조 앱

패키지 `me.hegelty.fixtures.appcompatlocale`의 `LocaleActivity`가 AndroidX 메서드를 호출한다. 이 메서드에는 패키지 접근 제한이 있어 작은 브리지를 AndroidX와 같은 자바 패키지에 둔다. 테스트 대상은 Google Maven의 AppCompat 1.7.1 AAR에서 가져오는 실제 `AppCompatDelegateImpl$Api21Impl.toLanguageTag(Locale)`다. 입력은 `Locale.KOREA`다. 호출 직전 `AppCompatControl` 태그에 기록하고, 호출이 반환하면 그 값을 화면과 로그에 표시한다. 기본 APK에는 Activity, 브리지, AndroidX 클래스 하나가 들어 있다.

빌드에는 JDK 11 이상, Android SDK Build Tools 35.0.0, 셸 도구 `unzip`, `zip`, `sha256sum`이 필요하다. SDK Platform 19 r4의 `android.jar`와 Google Maven의 AAR를 별도로 준비한다. 스크립트가 두 파일의 SHA-256을 확인한다. [공식 SDK Platform 19 r4](https://dl.google.com/android/repository/android-19_r04.zip) · [Google Maven AppCompat 1.7.1 AAR](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.7.1/appcompat-1.7.1.aar)

```sh
./build.sh /path/to/appcompat-1.7.1.aar /path/to/android-19/android.jar /path/to/build-tools/35.0.0 /tmp/appcompat-control
```

출력 디렉터리의 `original.unsigned.apk`를 Morphe 입력으로 사용할 수 있다. `original.apk`는 새로 만든 로컬 테스트 키로 서명한 설치용이며, 같은 디렉터리에 키가 있으면 재사용한다. 앱에 권한 요청이 없고 네트워크나 계정 입력도 필요하지 않다.

```sh
adb install /tmp/appcompat-control/original.apk
adb shell am start -n me.hegelty.fixtures.appcompatlocale/.LocaleActivity
adb logcat -d -s AppCompatControl AndroidRuntime
```

### Android 4.4.2 ARMv7에서 확인한 결과

| 시험 입력 | 설치 후 관찰 |
| --- | --- |
| 원본 단일 DEX | 공개 AndroidX 메서드에서 `java.util.Locale.toLanguageTag()`를 호출할 때 `NoSuchMethodError`가 발생했다. |
| Morphe 2.6.3 출력 그대로 서명한 3개 DEX | Dalvik이 `AppCompatDelegateImpl$Api21Impl`을 찾지 못해 `NoClassDefFoundError`가 발생했다. |
| 같은 Morphe 출력의 DEX를 D8으로 합친 단일 DEX | Activity의 화면에 `ko-KR`이 표시되고 로그에서도 `AppCompatControl: tag=ko-KR`을 확인했다. |

세 입력 모두 동일한 제어 앱의 패키지와 로컬 서명 키로 시험했다. 이 결과는 공개 AndroidX 메서드에 패치를 적용한 대조 앱에서 관찰한 것이다.
