# 밀리 e-ink 2.3.0.0의 KitKat TLS 시험

공식 2.3.0.0 APK(코드 213)만 받는 로컬 ReVanced 실험이다. 공식 APK 전체의 SHA-256은 `7661f8e7d3c42e60f9d0581dafafb86906f0ce23921fd20453bf2eec74ca8baa`다. Android 4.4 ARMv7에서 앱 프로세스가 공식 Conscrypt 2.5.2를 선택하는지, 이후 기존 로그인 화면을 정상 사용할 수 있는지 확인하기 위한 시험이다.

원래 매니페스트에 앱 내부에서만 접근할 수 있는 ContentProvider 하나를 선언하고 `lib/armeabi-v7a/libconscrypt_jni.so`를 추가한다. 이 Provider와 공식 Conscrypt Java 클래스 309개는 적용할 때 원래 primary DEX의 클래스 62개와 합친다. KitKat에서 시작 Provider가 보조 DEX에 있으면 클래스를 찾지 못했다. `PrimaryDex.java`가 이름 충돌을 거부하고, 병합 후 기존 62개 클래스만 다시 직렬화해 같은 dexlib2로 직렬화한 입력과 비교한다.

공급자는 API 19에서 `Security.insertProviderAt`을 호출해 앱 프로세스에 등록된다. 실제 공급자 선택은 `MillieTls23` 로그의 `first`와 `tls`에 기록한다. 앱의 기본 인증서 신뢰 및 HTTPS 호스트 이름 검증이 적용된다.

## 빌드와 검증

저장소 루트에서 JDK 17 이상 런타임, javac 11, Android SDK Platform 19 r4와 Build Tools 35.0.0으로 다음 명령을 실행한다. 빌더는 저장소의 SHA 고정 도구와 공식 Conscrypt AAR를 사용한다. 번들에는 Conscrypt의 라이선스와 고지 파일이 포함된다.

```sh
python3 revanced/experimental/tls23/build.py "$ANDROID_HOME/platforms/android-19/android.jar" "$ANDROID_HOME/build-tools/35.0.0"
java -jar work/revanced/tools/revanced-cli-6.0.0-all.jar patch \
  --exclusive -p work/revanced/millie-eink-2.3-kitkat-tls-experiment.1.rvp -b \
  -e 'Millie e-ink 2.3 KitKat TLS experiment' \
  -o /tmp/millie-tls23-cli.apk /path/to/millie-app-2.3.0.0.apk
python3 revanced/experimental/tls23/verify.py /path/to/millie-app-2.3.0.0.apk /tmp/millie-tls23-cli.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --min-sdk-version 19 --verbose /tmp/millie-tls23-cli.apk
```

`provider.delta`는 원본 공개 매니페스트에서 내부 Provider를 선언한 매니페스트로 바꾸는 copy/literal 차이 파일이다. 재생성하려면 공식 APK에서 AndroidManifest.xml을 로컬에 추출한 후 저장소 루트에서 `python3 revanced/build.py`로 [ARSCLib 1.4.0](https://central.sonatype.com/artifact/io.github.reandroid/ARSCLib/1.4.0)을 준비한다. `revanced/experimental/tls23`에서 실행한다.

```sh
ARSC_JAR=../../../work/revanced/tools/ARSCLib-1.4.0.jar
javac --release 11 -cp "$ARSC_JAR" -d /tmp/tls23-classes Declare.java
java -cp "$ARSC_JAR:/tmp/tls23-classes" Declare original.xml declared.xml
python3 make_manifest_delta.py original.xml declared.xml /tmp/provider.delta
cmp /tmp/provider.delta provider.delta
```

## 순정 Android 4.4.2 ARMv7 시험 결과

공식 원본은 로그인 폼을 표시했고 가상 계정 제출 때 네트워크 오류를 표시했다. 보조 DEX에 Provider를 둔 첫 실험은 Provider 클래스를 찾지 못했다. 단일 DEX 실험에서는 두 에뮬레이터 모두 앱 프로세스에서 `insert=1 first=Conscrypt tls=Conscrypt`를 확인했다.

| 입력 | 기기에서 관찰한 동작 |
| --- | --- |
| 단일 DEX 시험 APK | 정상 런처로 시작한 뒤 프로세스가 SIGSEGV로 종료됐다. 폼에서 요청을 제출할 수 없었다. |
| ReVanced CLI 결과 | 시스템이 LoginActivity 표시를 기록했고 약 4초 후 같은 프로세스가 SIGSEGV로 종료됐다. 로그인 요청은 제출되지 않았다. |

두 단일 DEX APK의 서명 인증서와 서명 전용 파일을 제외한 1,146개 항목 내용은 일치했다. TLS 공급자 등록은 확인됐고 로그인 네트워크 오류의 해결 여부는 검증할 수 없었다. 이 실험은 정식 지원 대상에서 제외한다.
