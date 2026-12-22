# Android 4.4.2 성능 검증

대상은 2.14.3.0 실험판이다. [43장 EPUB 기준과 측정법](epub-latency.md)을 유지한다. 앱 재시작은 ActivityManager의 SplashActivity 시작 요청부터 스플래시와 서재 각각의 첫 표시까지 잰다. 설치 직후와 프로세스를 강제 종료한 뒤의 재시작을 따로 기록한다.

## 리소스와 내부 HTTP

* [시작 시 리소스 조회](wrapper/membership/ViewerCompatProvider.java)는 API 19에서만 기존 부모에게 클래스 조회를 맡긴다. APK 항목을 찾고 여는 데 같은 JAR 캐시를 쓴다. Kotlin 기본 리소스가 원래 보이면 교체하지 않는다. 설치 전후에 다시 열어 보고 실패하면 기존 부모를 복구한다. 준비 조건이 맞지 않으면 공용 설치기를 사용한다.
* [내부 HTTP 응답](wrapper/membership/KitKatTransport.java)은 뷰어의 루프백 소켓에서 작은 쓰기를 즉시 보낸다. 서버가 압축하려는 응답 중 루프백 요청이 통상적인 gzip 또는 gzip과 deflate 목록을 보낸 경우에만 압축을 생략한다. 가중치나 와일드카드를 지정한 요청은 기존 협상을 따른다. 인증, 자원 선택 및 내용 처리는 앱에서 수행한다.

## 도서 파일 수신

[파일 리스너](wrapper/membership/FileReadWindow.java)는 읽기 제한이 5분이고 인터셉터가 없는 전용 HTTP/1.1 클라이언트에서 기존 리스너가 NONE일 때만 동작한다. 응답 본문을 읽기 시작할 때 만료 시 동작이 없는 타이머 하나를 등록한다. 이후 같은 제한의 짧은 읽기마다 Okio 감시 스레드를 깨우는 횟수가 줄어든다. 더 이른 만료 시각과 네트워크 자체의 읽기 제한은 그대로다. 본문 종료, 취소, 오류, 호출 종료 시 등록을 해제한다. 5분이 지나면 스스로 만료되며 갱신하지 않는다. 이 큐는 같은 프로세스의 다른 Okio 호출과 공유한다.

한 코어 ARMv7 API 19 AVD에서 같은 공개 파일의 앞 16MiB를 한 요청씩 받아 비교했다. 순서를 바꿔 세 번씩 측정했다. 계측판에서 응답 헤더 확인 후 저장과 진행 보고까지의 시간 중앙값은 4,729ms에서 4,083ms로 줄었다. 회차별 HttpsURLConnection 읽기 대비 처리량의 중앙값은 74.23%에서 88.12%로 바뀌었다. 세 회 중 한 회가 90% 이상이었다. 이 실험에는 도서 요청, DB 갱신과 서재 UI가 포함되지 않았다. 실제 도서 속도는 [다운로드 계측기](measure_download.py)로 별도 확인해야 한다.

## EPUB 스크립트 첫 로드

43장 도서의 갱신된 뷰어는 라이브러리를 HTML 안에서 실행한다. [빌더](wrapper/PrecompileViewer.java)가 기존 638,808바이트 스크립트를 보존하고 여기에 포함된 동일한 브리지를 225,525바이트의 별도 파일로 만든다. 앱의 로컬 경로와 [인라인 문서 구조](wrapper/membership/EpubLayoutBatch.java)를 확인한 경우에만 이 파일을 쓴다. 내장 라이브러리를 실행하는 문서와 구조가 다른 문서는 전체 스크립트를 사용한다. APK에 추가되는 압축 데이터는 73,697바이트다. 네 가지 패치에는 각각 동일한 142바이트 델타가 들어갔다.

API 19 ARMv7 소프트웨어 AVD의 단일 WebView에서 스크립트 태그 직전과 외부 파일의 첫 문장에 시각을 표시하고 본문 실행 전에 반환했다. 두 종류를 두 번씩 예열한 뒤 순서를 바꿔 가며 12쌍을 비교했다. 매회 별도 로컬 파일명으로 읽으면 전체 파일 782ms, 작은 파일 282ms가 중앙값이었다. 12쌍 모두 작은 파일이 빨랐다. 같은 두 경로를 반복해 읽으면 양쪽 모두 2.5ms였다. 이 실험은 스크립트 진입까지 걸린 시간만 측정했다.

실제 책에서는 계측 위치와 경로가 같은 두 APK로 비교했다. 문서 탐색 시작부터 외부 스크립트 진입까지 설치 직후 각 2회 중앙값은 2.745초에서 2.261초, 같은 프로세스 재열기 각 3회 중앙값은 1.342초에서 1.167초로 줄었다. 프로세스 재시작 각 1회에서는 2.791초에서 2.909초로 늘었다. 재열기에서 표지 입력부터 43장 전체 배치까지는 41.974초와 42.054초였다. 전체 배치 시간에는 일관된 개선이 확인되지 않았다.

## 뷰어 종료와 재열기

Android 4.4.2에서 같은 43장 책을 닫았다가 다시 열 때 정상 종료로 이미 제거한 WebView를 `EPubView.finalize()`가 한 번 더 파괴하려 했다. 두 번째 호출은 FinalizerDaemon에서 실행돼 `WebView.checkThread()` 예외가 발생했다.

[종료 처리](wrapper/membership/EpubCleanup.java)는 일반적인 `closeEPub()` 호출은 그대로 두고 API 19에서 해당 뷰어의 정리 메서드만 처리한다. 메인 스레드에서 부모가 같은 자식 뷰를 여전히 보유하는지 확인한다. 이미 분리한 WebView에는 접근하지 않는다. 남은 자식이 있을 때는 종료된 화면으로 완료 알림이 가지 않도록 한 뒤 원래 정리 메서드를 호출한다. [Android의 UI 스레드 규칙](https://developer.android.com/guide/components/processes-and-threads#Threads)과 [WebView.destroy 사용 조건](https://developer.android.com/reference/android/webkit/WebView#destroy())을 따른다.

## 도서 다운로드 후 네트워크 전환

Android 4.4.2에서 43장 도서의 다운로드를 마친 직후 데이터 연결을 끊으면 서재가 종료됐다. 기본 연결 변경을 받은 메인 스레드가 `renewAll()`에서 OkHttp 유휴 소켓을 닫으면서 `NetworkOnMainThreadException`을 일으켰다.

[연결 감시기](wrapper/membership/KitKatNetworkWatcher.java)는 연결 종류와 추가 정보가 바뀔 때의 리스너 목록을 보존한다. 첫 변경이 생기면 작업 스레드 하나가 등록 순서대로 갱신한다. 작업을 마치거나 제출에 실패하면 [비동기 브로드캐스트](https://developer.android.com/reference/android/content/BroadcastReceiver#goAsync())를 종료한다. 15초 동안 추가 작업이 없으면 스레드를 해제한다.

같은 AVD에서 수정판을 덮어 설치한 뒤 데이터 연결을 세 번 끊고 두 번 복구했다. 한 프로세스가 서재를 유지하면서 변경마다 리스너 하나를 한 번씩 갱신했다. 이 검사는 연결 변경 중의 다운로드 재개나 전송 속도를 측정하지 않는다.

## 회귀 검사

* [연결 갱신](wrapper/test_kitkat_network_watcher.py)은 중복 알림, 접속 정보 변경, 작업 중 리스너 추가, 갱신 실패와 작업 제출 거부를 검사한다. `wrapper`에서 `python3 -B -m unittest test_kitkat_network_watcher`로 실행한다.

* [리소스](wrapper/ViewerResourcesTest.java)는 부모 우선순위, 서비스 열거, 한글 URL, 누락, 네 스레드의 동시 열기를 검사한다.
* [뷰어 종료](wrapper/test_epub_cleanup.py)는 정리 요청 전후에 자식이 제거된 경우, 자식이 남아 있거나 교체된 경우, 중복 요청과 메인 큐 종료를 검사한다. `wrapper`에서 `python3 -B -m unittest test_epub_cleanup`으로 실행한다.
* [전송](wrapper/KitKatTransportTest.java)은 루프백 판정과 압축 조건, 파일 클라이언트 정책을 검사한다. [리스너](wrapper/FileReadWindowTest.java)는 별도 호출의 격리, 타임아웃 순서, 취소와 종료 처리를 검사한다. 호스트에서는 OkHttp 4.12.0, Okio JVM 3.6.0, Kotlin 표준 라이브러리 1.9.10을 클래스 경로에 둔다. 빌드에 쓰는 compileonly/fileclient 선언은 APK와 시험 런타임에서 제외한다.
* [화면 버퍼 검사](wrapper/device-tests/FrameCheck.java)는 네이티브 라이브러리를 불러온 경우와 마스크를 사용한 경우를 별도 프로세스에서 확인한다. 두 실행에서 모두 `PASS 3150`을 확인한다. Linux x86-64에서 NDK r25c 경로를 `ANDROID_NDK_HOME`에 지정한다. Android 빌드 도구와 adb가 실행 경로에 있고 `ANDROID_JAR`, `ANDROID_SERIAL`이 각각 플랫폼 JAR과 API 19 ARMv7 시험 기기를 가리킬 때 이 문서의 폴더에서 실행한다.

```bash
out=$(mktemp -d)
mkdir "$out/classes"
javac --release 8 -cp "$ANDROID_JAR" -d "$out/classes" \
  wrapper/membership/FrameOpacity.java wrapper/device-tests/FrameCheck.java
jar cf "$out/tests.jar" -C "$out/classes" .
d8 --min-api 19 --lib "$ANDROID_JAR" --output "$out/frames.jar" "$out/tests.jar"
bash wrapper/build_frame_opacity.sh "$out/libframeopacity.so"
device=/data/local/tmp/$(basename "$out")
adb shell "mkdir '$device'"
adb push "$out/frames.jar" "$out/libframeopacity.so" "$device/"
adb shell "CLASSPATH=$device/frames.jar app_process /system/bin me.hegelty.kitkatwrapper.FrameCheck mask"
adb shell "CLASSPATH=$device/frames.jar app_process -Djava.library.path=$device:/system/lib /system/bin me.hegelty.kitkatwrapper.FrameCheck native"
```
