# Android 4.4.2 성능 검증

대상은 2.14.3.0 실험판이다. [43장 EPUB 기준과 측정법](epub-latency.md)을 유지한다. 앱 재시작은 ActivityManager의 SplashActivity 시작 요청부터 스플래시와 서재 각각의 첫 표시까지 잰다. 설치 직후와 프로세스를 강제 종료한 뒤의 재시작을 따로 기록한다.

## 리소스와 내부 HTTP

* [시작 시 리소스 조회](wrapper/membership/ViewerCompatProvider.java)는 API 19에서만 기존 부모에게 클래스 조회를 맡긴다. APK 항목을 찾고 여는 데 같은 JAR 캐시를 쓴다. Kotlin 기본 리소스가 원래 보이면 교체하지 않는다. 설치 전후에 다시 열어 보고 실패하면 기존 부모를 복구한다. 준비 조건이 맞지 않으면 공용 설치기를 사용한다.
* [내부 HTTP 응답](wrapper/membership/KitKatTransport.java)은 뷰어의 루프백 소켓에서 작은 쓰기를 즉시 보낸다. 서버가 압축하려는 응답 중 루프백 요청이 통상적인 gzip 또는 gzip과 deflate 목록을 보낸 경우에만 압축을 생략한다. 가중치나 와일드카드를 지정한 요청은 기존 협상을 따른다. 인증, 자원 선택 및 내용 처리는 앱에서 수행한다.

## 도서 파일 수신

[파일 리스너](wrapper/membership/FileReadWindow.java)는 읽기 제한이 5분이고 인터셉터가 없는 전용 HTTP/1.1 클라이언트에서 기존 리스너가 NONE일 때만 동작한다. 응답 본문을 읽기 시작할 때 만료 시 동작이 없는 타이머 하나를 등록한다. 이후 같은 제한의 짧은 읽기마다 Okio 감시 스레드를 깨우는 횟수가 줄어든다. 더 이른 만료 시각과 네트워크 자체의 읽기 제한은 그대로다. 본문 종료, 취소, 오류, 호출 종료 시 등록을 해제한다. 5분이 지나면 스스로 만료되며 갱신하지 않는다. 이 큐는 같은 프로세스의 다른 Okio 호출과 공유한다.

한 코어 ARMv7 API 19 AVD에서 같은 공개 파일의 앞 16MiB를 한 요청씩 받아 비교했다. 순서를 바꿔 세 번씩 측정했다. 계측판에서 응답 헤더 확인 후 저장과 진행 보고까지의 시간 중앙값은 4,729ms에서 4,083ms로 줄었다. 회차별 HttpsURLConnection 읽기 대비 처리량의 중앙값은 74.23%에서 88.12%로 바뀌었다. 세 회 중 한 회가 90% 이상이었다. 이 실험에는 도서 요청, DB 갱신과 서재 UI가 포함되지 않았다. 실제 도서 속도는 [다운로드 계측기](measure_download.py)로 별도 확인해야 한다.

## 회귀 검사

* [리소스](wrapper/ViewerResourcesTest.java)는 부모 우선순위, 서비스 열거, 한글 URL, 누락, 네 스레드의 동시 열기를 검사한다.
* [전송](wrapper/KitKatTransportTest.java)은 루프백 판정과 압축 조건, 파일 클라이언트 정책을 검사한다. [리스너](wrapper/FileReadWindowTest.java)는 별도 호출의 격리, 타임아웃 순서, 취소와 종료 처리를 검사한다. 호스트에서는 OkHttp 4.12.0, Okio JVM 3.6.0, Kotlin 표준 라이브러리 1.9.10을 클래스 경로에 둔다. 빌드에 쓰는 compileonly/fileclient 선언은 APK와 시험 런타임에서 제외한다.
* [마스크](wrapper/device-tests/FrameCheck.java)는 Android의 Canvas를 사용한다. 아래 명령은 Android 빌드 도구와 adb가 경로에 있고 ANDROID_JAR, ANDROID_SERIAL이 각각 플랫폼 JAR과 시험 기기를 가리킬 때 이 문서의 폴더에서 실행한다.

```bash
out=$(mktemp -d)
mkdir "$out/classes"
javac --release 8 -cp "$ANDROID_JAR" -d "$out/classes" \
  wrapper/membership/FrameOpacity.java wrapper/device-tests/FrameCheck.java
jar cf "$out/tests.jar" -C "$out/classes" .
d8 --min-api 19 --lib "$ANDROID_JAR" --output "$out/frames.jar" "$out/tests.jar"
adb push "$out/frames.jar" /data/local/tmp/millie-frames.jar
adb shell 'CLASSPATH=/data/local/tmp/millie-frames.jar app_process /system/bin me.hegelty.kitkatwrapper.FrameCheck'
```
