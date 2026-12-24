# 2.14.3.0 개발판의 Android 4.4.2 호환성 검사

## 0.3.9에서 확인한 3,296개 호출 지점

0.3.8과 0.3.9의 DEX 이름, 호출 메서드, 명령 위치와 참조 대상 3,296쌍이 일치한다. 원본 DEX에 남은 명령도 분류에 포함했다. 이번 검사에서 분류하지 못한 후보는 0개다. 실제 기기에서 모든 명령을 실행했다는 의미는 아니다.

| 지점 수 | TSV 판정 | 근거 |
| ---: | --- | --- |
| 2,190 | `no-static-path` | 버전 분기와 호환 구현을 모두 풀어도 앱 진입점에서 정적 경로를 찾지 못했다. |
| 548 | `caller-branch` | 호출자 쪽 SDK 조건을 풀어야 경로가 생긴다. |
| 97 | `local-branch` | 같은 메서드 안의 SDK 비교 등으로 명령을 건너뛴다. |
| 182 | `caller-replaced` | 앞에서 실행되는 메서드가 호환 구현으로 교체된다. |
| 118 | `replacement` | 참조가 들어 있는 메서드 자체가 교체된다. |
| 4 | `class-replaced` | 원본 대신 미리 로드한 어댑터 클래스가 쓰인다. |
| 36 | `present-boot` | API 19 시스템 이미지에 호출자의 접근이 가능한 구현이 있다. |
| 13 | `newer-callback` | KitKat WebView가 호출하지 않는 새 콜백 서명이다. |
| 108 | `conditional` | 객체 상태, 런타임 구현 선택, 실제 리소스와 호출 인수를 따로 검토했다. |

[조건별 목록](conditions.tsv)은 명령 위치와 참조를 고정한다. [분류기](reachability.py)의 `CONDITIONS`가 각각의 근거다. 가령 Retrofit은 Dalvik에서 기본 Reflection과 BuiltInFactories를 선택하고, 접근성 속성은 객체에 저장한 최소 SDK를 검사한다. Glide의 동영상 디코더는 KitKat에서 ByteBuffer 입력을 받지 않는다. 나머지 파일 디스크립터와 이미지 디코더는 유지했다.

리소스에서 발견한 생성자도 보수적으로 포함했다. Material 시간 선택기 XML의 생성자 여섯 개를 진입점에서 제외하면 Chip 관련 11곳의 경로가 사라지며 앱에서 시간 선택기를 여는 경로는 발견되지 않았다. 배포 레이아웃에는 ConstraintSet, layoutDescription, MotionLayout 설정이 없고 앱에서 직접 ConstraintSet을 할당하지 않는다. 라이브러리 예제나 새 레이아웃에서 다른 인수를 넣으면 다시 검토해야 한다.

### 기기 검증

- 이전 패치에서 언어 태그, 글꼴 굵기, 텍스트 측정, 드롭다운 테마, 리소스 구성, ABI, APK 경로, 파일 되감기, 테마 이미지 호출이 실패했다. OkHttp의 평문 전송 정책 조회도 별도 검사에서 실패했다. 0.3.9는 정책을 확인할 수 없는 API 19의 OkHttp 평문 HTTP 요청을 거절한다. 오류 진단용 네트워크 상태는 연결이 없으면 offline, 검증 상태를 알 수 없으면 unknown으로 표시한다.
- 비로그인 ARMv7 AVD의 계측 결과는 성공 로그 61건, 실패 0건이다. 파일을 다시 읽은 뒤에도 호출자가 보유한 파일 디스크립터가 유효한지, Flow의 표시 여부가 자식에 전달되는지, Retrofit 및 Kotlin의 런타임 선택과 접근성 속성까지 확인했다.
- 기존 로그인 AVD에 서명을 유지해 덮어 설치했다. 다운로드에 있는 EPUB을 열고 `EPubViewActivity`에서 본문 표시와 12 → 13 → 12쪽 전환을 확인했다. 12쪽으로 돌아왔을 때 본문 영역의 어두운 픽셀 수가 처음과 같았다. 본문과 계정 정보는 보고서에 남기지 않았다.
- 보기 설정 글자 중앙을 누르면 설정 패널이 열렸다. 서재 복귀, 책장 목록과 상세, 다운로드, 전체도서, 검색 입력란, 설정, 오픈소스 안내와 서재 복귀까지 같은 앱 프로세스가 유지됐다. 검색어 전송과 새 책 다운로드는 시험하지 않았다.
- 당시 ReVanced CLI와 Morphe Desktop으로 만든 결과 및 AVD 설치본의 서명 외 ZIP 항목 1,363개가 일치했다. 모바일 매니저의 최종 서명과 카르타 실기기의 제조사별 차이는 별도 확인 대상이다.

### 호출 경로 검사 재현

ReVanced CLI 6.0.0에 들어 있는 dexlib2로 검사기 두 개를 컴파일한다. API 19 시스템의 ODEX에서 헤더에 기재된 DEX 구간만 읽는다. 2026-12-22에 시스템 클래스 13,232개와 합성 클래스 2개로 호출 경로 검사기를 실행해 도달 가능한 참조 9개, 분기로 건너뛴 참조 2개, 미해결 0개를 확인했다. 위 3,296개 참조는 0.3.8과 0.3.9를 대상으로 조사한 결과다.

저장소 루트에서 공통 도구를 준비한 뒤 아래 검사 명령은 `audit` 디렉터리에서 실행한다. `REVANCED_CLI_JAR`에는 ReVanced CLI 6.0.0 JAR 파일의 절대 경로를 지정한다.

```sh
python3 revanced/build.py
REVANCED_CLI_JAR="$PWD/work/revanced/tools/revanced-cli-6.0.0-all.jar"
cd revanced/experimental/kitkat2143/audit
```

아래 정적 검사 절에서 생성한 7개 DEX와 참조 TSV를 사용한다. `BOOT_ODEX_DIR`에는 같은 API 19 ARMv7 시스템 이미지의 framework 디렉터리에서 가져온 core, conscrypt, okhttp, core-junit, bouncycastle, ext, framework, framework2, telephony-common, voip-common, mms-common, android.policy, services, apache-xml, webviewchromium의 ODEX 파일을 둔다. `PATCHED_APK`는 최종 패치 결과다.

```sh
javac --release 11 -cp "$REVANCED_CLI_JAR" -d "$WORK" Api19Audit.java Api19Graph.java
java -Xmx5g -cp "$WORK:$REVANCED_CLI_JAR" Api19Graph "$BOOT_ODEX_DIR" \
  "$DEX_DIR"/*-nested.dex "$WORK/launcher.dex" "$WORK/wrapper.dex" "$WORK/adapters.dex" > "$WORK/index.tsv"
python3 reachability.py "$WORK/index.tsv" "$PATCHED_APK" "$WORK/api19-references.tsv" "$WORK/api19-paths.tsv" --check
python3 test_reachability.py
```

이번 입력에서 최적화로 이름이 사라진 287,154개 명령의 대상을 복원했다. Dalvik 시스템 및 앱 클래스의 상속 관계, 앱 진입점, XML 생성자, 사용되는 수신 객체의 오버라이드와 콜백, 정적 초기화, 직접 확인할 수 있는 리플렉션 이름을 연결한다. SDK 상수를 복사해 사용하는 라이브러리의 분기까지 추적한다. `path`에는 발견한 대표 경로 하나를 기록한다.

검사기는 명령 복원 실패, 3,296개 지점의 식별자 변경, 새 후보와 오래된 조건 판정을 오류로 처리한다. JNI, 동적 문자열로 구성한 리플렉션, 추가로 내려받은 코드, 실제 기기의 시스템 구현 차이는 정적 분석만으로 배제할 수 없다. 278개의 테이블 전용 참조는 직접 호출 수에서 제외했다.

## 0.3.8 로그인한 AVD에서 재현한 증상

Android 4.4.2 ARMv7, 1072×1448, 320dpi의 기존 AVD에서 앱 데이터와 서명을 유지하고 업데이트했다. 0.3.7에서는 책장 글자 중앙을 눌러도 전체도서 여섯 권이 그대로 남았다. 글자 아래 6px를 누르면 책장 다섯 개가 표시됐다. 책장 행에서도 이름을 누르면 이동하지 않고 아이콘을 누르면 상세 화면이 열렸다.

0.3.8은 자체 클릭 리스너가 없는 탭과 책장 이름·권수의 텍스트가 상위 뷰의 터치를 가로채지 않도록 한다. 책장 상세 화면도 서재와 같은 높이 계산을 적용한다. 로그인된 AVD에서 중앙 터치로 책장 목록과 상세 화면을 열고 다운로드, 전체도서, 검색, 설정, 오픈소스 안내, 서재 복귀를 확인했다. 검색은 WebView 표시까지 확인했다. 계정 변경, 도서 추가·삭제, 서버 응답의 내용은 검사하지 않는다.

## 0.3.8의 API 검사

비로그인 AVD에 계측 APK를 설치해 처음 9개 경로에서 오류를 재현했다. 다음 두 차례에 각각 5개를 더 재현했다. 아래는 각 경로에서 처음 확인한 오류다. 한 기기에서 모두 사용자에게 노출되는 상황을 의미하지 않는다.

| 분류 | 재현한 호출과 타입 | KitKat 처리 |
| --- | --- | --- |
| 화면 전환과 크기 | `Activity.getReferrer`, `ActivityOptions.makeBasic`, `Display.getSupportedModes`, `WindowInsets` | Core의 구버전 전환과 기본 디스플레이 모드를 사용한다. 인셋 빌더는 초기화 시점부터 플랫폼 객체가 필요 없는 구현을 사용한다. |
| 스크롤과 진행 표시 | `View.setNestedScrollingEnabled`, `ViewParent.onStartNestedScroll`, `LayerDrawable.getLayerGravity` | AndroidX 인터페이스를 사용하고 API 23의 레이어 속성 복사를 생략한다. |
| 언어와 시스템 서비스 | `Locale.forLanguageTag`, `addLikelySubtags(Locale)`, `AppOpsManager.permissionToOp`, `Environment.getExternalStorageState(File)`, `SubscriptionManager` | 언어 태그와 지역 일치 여부는 구버전 처리로 돌린다. 서비스 목록도 KitKat에 있는 타입만 사용한다. |
| 알림 | `Notification.getGroup`, `AudioAttributes.Builder`, `NotificationManager.getActiveNotifications` | 그룹·정렬 키를 extras에서 읽고, URI와 스트림을 직접 설정한다. 활성 알림 조회는 빈 목록을 반환한다. |
| 접근성 | `AccessibilityWindowInfo`, `CollectionInfo.getSelectionMode`, `CollectionItemInfo.isSelected`, `AccessibilityAction` | 플랫폼에 없는 메타데이터와 사용자 지정 동작은 미지원으로 처리한다. 정수형 클릭과 포커스 동작은 유지한다. |

Core 1.13.0의 메서드 목록 하나로 런타임 등록 코드와 R8 보존 규칙을 만든다. R8은 API 19에서만 로드하는 어댑터 DEX에 한해 SDK 값을 19로 고정한다. `SavedStateRegistry.SavedStateProvider`는 컴파일 중에만 선언해 상태 저장 콜백을 보존한다. 최종 DEX에는 앱에서 제공하는 인터페이스를 중복으로 넣지 않는다.

0.3.8 계측은 재현한 19개 경로와 상태 저장, 자동 글자 크기 측정, 플랫폼 기본값 등에서 실패 0건으로 완료했다. 당시 ReVanced CLI와 Morphe Desktop으로 패치한 APK 및 두 AVD에서 사용한 APK의 서명 외 ZIP 항목 1,363개가 일치했다. 각 AVD에는 기존 설치를 업데이트할 수 있는 시험 키로 서명했다.

## 0.3.7에서 확인한 증상

Android 4.4.2 ARMv7 에뮬레이터에서 0.3.6의 `MyBookShelfAdapter.onCreateViewHolder`를 호출했다. 목록을 처음 표시할 때 `MyBookShelfViewHolder` 생성자에서 `AppCompatRadioButton`을 만들다가 `CompoundButtonCompat.getButtonDrawable`이 API 23 메서드를 호출해 `NoSuchMethodError`가 발생했다. 같은 예외가 환경 설정 대화상자에서도 발생했다.

| 검사 | 재현한 문제 | 적용한 변경 |
| --- | --- | --- |
| 책장 셀, 환경 설정 | 버튼 그림 조회 | 같은 버전의 AndroidX Core 1.13.0에서 SDK별 구현을 선택하는 메서드를 별도 이름으로 컴파일 |
| 다운로드 화면과 행, 글꼴 파일 선택 화면 | 프레임워크에서 벡터 XML 로드 실패 | 다운로드, 접힌 모서리, 닫기 아이콘에 도형 XML 사용 |
| 오픈소스 안내 머리말과 항목 | Material 버튼의 배경색 처리, 카드 테마의 색상 참조 | 해당 레이아웃에서 필요한 Button 및 FrameLayout 기반 호환 클래스 제공 |
| 스크롤 끝, 팝업, 체크 표시, 전환 그룹, 글리프 검사, 애니메이션 보간 | API 21~23 메서드 및 타입 참조 | 해당 Core 메서드의 KitKat 분기 복원 |
| 접근성 | API 21 동작 목록과 부가 정보 | KitKat에서 Core가 반환하는 기본값 사용, 정수형 클릭·포커스·스크롤 동작 유지 |
| 뷰어 오류 표시 | 인증서 오류 원인 분류에 API 24 타입 사용 | 표시용 분류에만 기존 메시지 판정 경로 사용. 인증서 검증과 원래 오류는 그대로 유지 |

## 기본 정적 검사와 0.3.8 기록

`Api19Audit.java`는 SDK 35의 `data/api-versions.xml`과 각 DEX의 타입·필드·메서드 테이블 및 명령어를 대조한다. SDK 상속 관계는 API 19 시점에 맞추고 앱에 정의된 멤버를 구분한다. 로컬 DEX와 앞서 준비한 ReVanced CLI JAR 파일을 사용한다. `ANDROID_PLATFORM`은 SDK의 `platforms/android-35` 디렉터리다.

```sh
javac --release 11 -cp "$REVANCED_CLI_JAR" -d "$WORK" Api19Audit.java
java -cp "$REVANCED_CLI_JAR:$WORK" Api19Audit "$ANDROID_PLATFORM/data/api-versions.xml" \
  "$DEX_DIR"/*-nested.dex "$WORK/launcher.dex" "$WORK/wrapper.dex" "$WORK/adapters.dex" > "$WORK/api19-references.tsv"
```

입력은 런타임의 앱·라이브러리 DEX 4개와 최종 APK의 `classes.dex`, `classes2.dex`, `assets/kitkat-androidx.dex`다. 런타임의 별도 `classes2.zip`은 플랫폼 타입 19개가 있는 것을 기기에서 목록으로만 확인했다. 앱의 전체 클래스 수와 각 파일의 클래스 수는 별개다.

0.3.8의 7개 DEX에서 API 20 이상 직접 참조 명령 3,296개를 집계했다. 앱과 내장 라이브러리에서 3,239개, 런처에서 19개, 래퍼 안의 Conscrypt에서 38개다. 자체 호환 어댑터는 0.3.7의 21개 참조와 9개 명령에서 모두 0개로 줄었다. 원본은 실행 시 호환 메서드로 연결하므로 대체한 메서드도 원본 DEX에는 남는다.

`local_path`는 같은 메서드 안에서만 판단한다. `branch-skipped` 76곳은 정수 상수와 SDK 비교 등으로 API 19에서 분기를 건너뛴다. `review` 3,220곳에는 호출자에서 버전 검사를 하는 경우, API별 콜백, 런타임 대체 대상, 사용하지 않는 라이브러리도 포함된다. `table-only` 278건은 명령과 연결할 수 없는 타입·필드·메서드 항목이다. 최적화로 대상 이름이 사라진 명령어, 네이티브 코드, 리플렉션, 동적으로 받는 코드의 동작은 이 검사로 확정할 수 없다.

SDK의 `data/api-versions.xml`이 있으면 뷰어 빌드가 어댑터 DEX를 별도로 검사한다. 분기 뒤에 남은 참조와 타입 테이블 항목도 한 건 이상이면 실패한다. Android 빌드 도구가 PATH에 있는 환경에서 다음 명령으로 재검사할 수 있다. `test_audit.sh`의 두 번째 인자는 ReVanced CLI JAR 파일 경로다.

```sh
java -cp "$REVANCED_CLI_JAR:$WORK" Api19Audit --require-19 "$ANDROID_PLATFORM/data/api-versions.xml" "$WORK/adapters.dex"
bash test_audit.sh "$ANDROID_PLATFORM" "$REVANCED_CLI_JAR"
```

앱 패키지 `kr.co.millie`의 71곳은 다음과 같이 분류했다.

| 개수 | 경로 | API 19 처리 |
| ---: | --- | --- |
| 35 | 컴파일러가 여러 호출부에서 공유하는 헬퍼 | 창 크기·전체 화면·알림 채널은 SDK 분기, 확대경은 SDK 및 객체 존재 여부로 보호된다. 네트워크 감시에는 기존 호환 구현을 쓰고 인증서 오류 분류를 보완했다. |
| 17 | 네트워크 연결 확인과 연결 변경 감시 | 기존 KitKatTransport와 KitKatNetworkWatcher 사용 |
| 13 | WebView의 권한 요청, 요청 객체, 오류 객체 콜백 | KitKat WebView가 해당 최신 콜백을 호출하지 않는다. |
| 4 | 오류 진단용 네트워크 상태 조회 | 실패를 잡아 `unknown`으로 처리하는 기존 동작을 유지한다. KitKat에서는 네트워크 검증 상태를 알 수 없다. |
| 2 | 검색 WebView의 쿠키 처리 | 기존 API 19 전용 처리 사용 |

## 별도 비로그인 기기의 회귀 시험

계정과 책 데이터가 없는 전용 1072×1448, 320dpi 에뮬레이터에서 실행한다. 시험 앱과 같은 로컬 시험 키로 별도 계측 APK를 서명한다. Android 빌드 도구를 PATH에 두고 이 디렉터리에서 실행한다.

```sh
bash build_probe.sh "$ANDROID_PLATFORM/android.jar" "$TEST_KEYSTORE" "$PASSWORD_FILE" "$WORK/probe.apk"
adb install -r --no-streaming "$WORK/probe.apk"
adb shell am instrument -w me.hegelty.layouttest/.Probe
adb logcat -d -s ShelfTest:I AndroidRuntime:E
```

`Probe`는 상태 저장, 스크롤, 언어, 알림, 접근성 등의 호환 호출을 확인하고 로그인 화면의 AppCompat 컨텍스트에 실제 서재 바인딩을 표시한다. 네 탭의 편집 전환, 책장 어댑터의 행 생성·연결과 선택, 56개 레이아웃 생성·측정, 표지 여섯 개의 중심과 글자 영역을 검사한다. 화면 예시는 테스트가 만든 가상 목록과 도형이다. 성공 시 `failures=0`과 `INSTRUMENTATION_CODE: -1`이 출력된다. 실제 계정 로그인, 서버 응답, 다운로드와 모든 사용자 조작을 검증하는 시험은 아니다.
