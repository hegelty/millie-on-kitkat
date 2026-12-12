# 2.14.3의 KitKat 호환 레이어 로컬 시험

## 2026-12-12 카르타 G AVD에서 뷰어 크기와 배치 중 입력 지연 줄이기

[ES5 변환기](wrapper/epub-es5.cjs)는 Chrome 30에 필요한 표준 ES 및 웹 API 보완 모듈 265개를 묶고 Babel 출력의 공백과 주석을 줄입니다. 별도로 로드되는 인라인 뷰어에서도 이 API들을 씁니다. 전체 core-js 번들에 들어 있던 제안 단계 API는 제외했습니다. `app_eink.js`가 554,383바이트에서 384,078바이트로 30.7% 작아졌습니다. 다른 버전의 인라인 뷰어나 도서 스크립트가 제외한 API에 의존할 가능성은 남습니다.

[장 준비 코드](wrapper/epub-chapters.cjs)는 먼 장의 DOM과 이미지를 붙이는 동안 들어온 입력을 본문 폭 측정 직전에 한 번 더 확인합니다. 계측판에서는 세 차례에 걸쳐 총 2.044초를 양보했습니다. 읽고 있는 장과 양옆은 이 대기에서 제외합니다. 입력 후 2.6초 동안 먼 장의 작업을 늦추고, 같은 장의 여러 대기 지점이 렌더링 요청 시점부터 4.2초의 기한을 공유합니다. 이미 실행 중인 동기식 WebView 작업은 중단할 수 없습니다. 입력이 없을 때 장 사이의 기본 대기는 120ms에서 50ms로 줄였습니다.

### 측정 방법

아래 카르타 G 설정의 API 19 단일 코어 ARMv7 AVD에서 앱 데이터를 유지하고 원래 런처로 프로세스를 새로 시작했습니다. 같은 시험 계정의 서재에서 동일한 EPUB 한 권을 열었습니다. 서재의 책 선택은 ADB를 썼습니다. 명령 시작부터 호스트 화면 중앙 405×495 영역에서 회색조 170 미만인 픽셀 수가 이 책의 시작 화면 범위(17,650~19,100)에 들고 360ms 후에도 유지되는 첫 순간까지를 추정했습니다. 뷰어의 `started` 이벤트는 JavaScript 초기화 이후의 별도 측정입니다.

페이지 이동은 에뮬레이터 창의 좌우 여백에 45ms 동안 누르는 입력을 직접 보내고, 약 50ms 간격으로 영역 내 밝기 차이가 50 이상인 픽셀을 세었습니다. 왕복 후 시작 화면과의 차이도 확인했습니다. 화면과 본문은 저장하지 않았습니다. 과거 절의 ADB 입력 시간과 직접 비교할 수 없습니다.

### 측정 결과

| 실행 | 서재 탭부터 본문 추정 | 뷰어 시작 이벤트 | 전체 배치 | 배치 후 앱 PSS |
|---|---:|---:|---:|---:|
| d2966c4 1차 | 37.13초 | 13.280초 | 104.780초 | 256,302KiB |
| d2966c4 재설치 | 31.15초 | 10.919초 | 116.438초 | 272,649KiB |
| 변경판 설치 | 30.50초 | 10.006초 | 100.617초 | 263,324KiB |
| 변경판 프로세스 재시작 | 26.66초 | 9.362초 | 103.236초 | 254,167KiB |

* d2966c4 첫 시험에서 탭 다음·이전 세 쌍은 4.00/5.38초, 1.16/5.06초, 1.97/2.03초였습니다. 세 번 모두 원래 화면으로 돌아왔습니다. 이때 첫 변화 기준은 1,600픽셀이었고 실제 왕복에서 20,407~27,177픽셀이 바뀌었습니다. 재설치 후에는 2,556픽셀만 바뀐 상태에서 측정이 일찍 끝나 첫 왕복을 제외했습니다. 기준을 10,000픽셀로 올린 뒤 배치 후반에 다시 측정한 두 쌍은 0.73/0.95초와 1.47/1.54초였습니다.
* 변경판 설치 후 같은 10,000픽셀 기준으로 1.26/2.38초, 1.74/1.11초, 1.02/0.92초였습니다. 세 왕복 후 시작 화면과의 차이는 244·0·0픽셀이었습니다. 배치 완료 뒤 ADB PAGE_DOWN/UP은 명령 시간 포함 1.13/1.27초였고 복귀 후 차이는 0픽셀이었습니다.
* 변경판 재시작 후에는 1.02/0.59초, 2.12/1.53초, 0.96/0.54초였습니다. 복귀 후 차이는 38·0·0픽셀이었습니다. 변경판 두 실행의 배치 중 탭 12건에서 첫 큰 화면 변화까지의 중앙값은 약 1.07초였습니다. 마지막으로 500픽셀 넘게 바뀐 시점이 첫 큰 변화와 같았고 그 뒤 2.5초 동안 더 큰 변화가 없었습니다.

네 실행 모두 43장을 처리했고 단순 CSS 규칙 2,579개에 빠른 경로를 적용했습니다. 직전판 첫 실행에서는 별도 상태 확인 작업도 겹쳤습니다. 배치 중 어느 시점에 탭했는지와 판정 기준이 달라 속도 개선율은 계산하지 않았습니다. 이전 시험에서 직전판도 전체 배치 82.83초를 기록한 적이 있어 일관된 배치 단축이나 메모리 감소를 확인하기는 어렵습니다. 카르타 G 실기기와 다른 책에서의 성능은 미측정입니다.

### 검증

장 삽입 중 입력, 대기 기한 공유, 오류 전파와 뷰어 종료를 포함한 JS 테스트 22건 및 Java 변환 검사를 통과했습니다. 새 의존성 폴더에서 같은 자산을 재생성했고 ES5 구문, APK 서명과 ZIP을 검사했습니다. d2966c4 시험판과 비교해 서명 외 1,363개 항목 중 뷰어 스크립트 하나만 달라졌습니다. 계측 코드는 뺐습니다. 로컬 시험 APK의 SHA-256은 `eb88296f556c7b7a505db4b1f9269c03d551be477429aebe0a9c3098f11ef93c`입니다.

## 2026-12-12 카르타 G에서 읽을 장 우선 준비

Android 4.4.2 ARMv7 AVD 한 코어, 1072×1448, 논리 밀도 320dpi, RAM 설정 1024MiB에서 52c655a와 새 시험판을 순서대로 실행했습니다. 같은 계정과 서재에 있던 43장짜리 EPUB 한 권을 썼습니다. 아래 수치는 제조사 기기의 전자잉크 갱신 시간이 아닙니다.

| 같은 순서로 각 한 차례 측정 | 52c655a | 새 시험판 |
|---|---:|---:|
| 뷰어 초기화부터 첫 표시 이벤트까지 | 14.564초 | 8.514초 |
| 전체 배치 완료 | 87.534초 | 82.832초 |
| 배치 중 탭 다음 / 이전 | 5.15 / 1.69초 | 4.49 / 2.63초 |
| 배치 중 PAGE_DOWN / PAGE_UP | 2.77 / 2.85초 | 2.09 / 2.70초 |
| 배치 직후 앱 PSS 표본 | 256,302KiB | 264,124KiB |

* 각 프로세스를 원래 런처에서 시작했습니다. 서재에서 책을 누르고 36초가 지난 뒤 로딩 그림이 사라진 것을 확인하고 오른쪽·왼쪽 여백과 페이지 키로 왕복했습니다. 첫 표시 이벤트는 뷰어의 `started`로 측정했습니다. 서재 탭에서 WebView가 초기화되기까지의 시간과 실제 화면 갱신 시간은 포함하지 않습니다.
* 입력은 호스트의 `adb shell input` 실행부터 화면 일부에서 첫 큰 변화가 보일 때까지 측정했습니다. 명령 자체에 1.69~2.09초가 포함됐습니다. 이후 4초 동안 변화가 없기 직전의 마지막 변화까지는 탭 다음/이전 순서로 5.15/5.73초, 새 시험판에서 5.82/2.63초였습니다. 각 왕복 뒤 시작 화면과의 차이는 0픽셀이었습니다. 첫 표시가 빨라졌지만 터치가 일관되게 빨라지거나 메모리가 절약됐다고 할 수 없습니다.
* 프로세스 재시작 후 같은 책을 열고 29초 후부터 로딩 그림이 사라졌는지 확인한 뒤 연속으로 넘겼습니다. 첫 표시 이벤트는 8.599초, 전체 배치는 88.052초였고 두 실행 모두 43장을 렌더링했습니다. 탭 네 번의 첫 변화는 3.46/2.52/2.65/3.15초였고 첫 탭은 7.15초까지 추가 변화가 있었습니다. 첫 왕복 뒤 38픽셀이 달랐고 두 번째 왕복과 키 왕복은 차이가 없었습니다. 키는 2.28/2.42초였습니다. 배치가 끝난 뒤에는 탭 1.20/1.42초, 키 1.14/1.14초였고 두 왕복 모두 원래 화면으로 돌아왔습니다.

### 첫 화면과 입력을 위해 바꾼 동작

1. [장 준비 순서](wrapper/epub-chapters.cjs)를 바꿨습니다. 기존 뷰어는 모든 장의 초기화가 끝나야 첫 장을 그렸습니다. 이제 읽을 장과 양옆의 장만 먼저 초기화합니다. 이번 책은 맨 앞에서 열려 두 장을 먼저 준비했습니다. 나머지는 기존 순서로 렌더링할 때 원래 장 요청과 XML 처리를 수행합니다. 동일 장을 동시에 요청하면 진행 중인 작업을 공유합니다. 원래 로드 이벤트가 발생해도 준비한 장이 모두 렌더링되지 않았으면 완료로 보고하지 않습니다.
2. 가까운 장은 바로 처리하고 먼 장 사이에는 120ms의 입력 기회를 둡니다. 터치 및 페이지 이동 직후 1.8초 동안 먼 장의 준비와 배치를 미루되, 한 장에 대한 입력 대기는 최대 3초로 제한합니다. [백그라운드 진행 알림](wrapper/epub-progress.cjs)은 이때 대기시키고 첫 알림·최종 상태와 실제 이동 알림은 유지합니다.
3. 단순 CSS 규칙은 원래 범위 선택자를 대입한 뒤 WebView가 예상한 선택자를 그대로 돌려줄 때만 지우고 다시 삽입하는 단계를 생략합니다. 글꼴·선택자 목록·대화상자 등은 기존 처리에 맡깁니다. 계측판에서 이 구간은 3.239초에서 0.697초로 줄었습니다. 최종판에서 2,579개 규칙에 적용됐습니다. 별도로 전체 쪽수 계산을 늦춘 실험은 시간 단축이 확인되지 않아 제외했습니다.

[변환기](wrapper/membership/EpubLayoutBatch.java)는 알려진 뷰어의 초기화 및 CSS 처리 위치를 확인합니다. 짧은 책, 압축 파일 직접 열기, 사전 로딩, 고정 판형, 스크롤 모드, 읽기 위치를 판별할 수 없는 경우에는 기존 장 준비 순서를 사용합니다. 실제 도서에서 확인한 범위는 위 한 권입니다. 다른 책의 스타일, 주석, 장 경계 이동은 추가 확인이 필요합니다.

위치·목차·좌표·장 준비·진행 알림 JavaScript 테스트 20건과 Java 변환 검사를 통과했습니다. 원본 번들의 뷰어 변환 후 구문과 재적용도 확인했습니다. 최종 APK는 API 19 서명 및 ZIP 검사를 통과했고 서명 외 변경된 파일은 `classes2.dex`와 `assets/epubViewer/dist/app_eink.js` 두 개입니다. SHA-256은 `00d590ae0f969fea49e05c6c2e00874aad7f426ee4608659d35d1b833826ebbb`입니다.

## 2026-12-12 카르타 G 화면 크기와 단일 코어에서의 EPUB 시험

[예스24 제품 사양](https://m.ch.yes24.com/article/details/39565)의 Android 4.4.2와 6인치 전자잉크 화면, [카르타 G 사양 자료](https://unisquads.io/w/크레마%20카르타G)의 1072×1448, i.MX6 SoloLite 단일 코어, RAM 1GB를 기준으로 삼았습니다. 카르타와 카르타 G의 RAM 용량은 다릅니다.

* 순정 API 19 ARMv7 AVD를 `-skin 1072x1448 -gpu off`로 실행했습니다. 기존 480×800 AVD에서 `wm size`만 변경하면 너비가 960으로 제한됩니다. `wm size`가 보고한 실제 크기는 1072×1448이고, `wm density 320`은 시험용 논리 밀도입니다. 패널의 물리 밀도 300ppi와 구별합니다.
* AVD는 RAM 1024MiB로 설정했고 게스트의 MemTotal은 748,964KiB, Dalvik 힙 한도는 128MiB였습니다. 게스트 CPU는 Cortex-A8 모델 한 코어입니다. 기기의 Cortex-A9 클럭, 제조사 WebView, 전자잉크 화면 갱신은 재현하지 못합니다.
* 같은 서재의 한 권을 원래 런처에서 열었습니다. 비교는 서재에 복귀한 뒤 앱 프로세스를 종료하고 다시 시작했습니다. 앱 시작과 서재 진입 시간은 뷰어 시간에서 제외했습니다. 비교 전 처음 해상도를 바꾼 37ee019의 첫 표시 이벤트는 22.319초, 전체 배치는 111.002초였고 진행 알림이 7회 전송됐습니다. 재진입 시 결과와 분리했습니다.

[로딩 표시](wrapper/membership/KitKatDecorContent.java)는 EPUB 로딩 이미지의 현재 프레임과 별도 안내 문구를 남기고 100ms 간격의 반복 재생을 멈춥니다. 서재 표지와 본문 이미지는 그대로 둡니다. [뷰어 스크립트 변환](wrapper/epub-bridge.cjs)은 목차에 쓰던 WebView 내장 JSON 직렬화를 읽기 위치 4곳과 탭·누름·뗌 3곳으로 넓혔습니다. 이 경로에서 URL, CFI 및 위치를 출력하던 콘솔 호출도 제거했습니다. 선택, 주석, 저장 관련 직렬화는 기존 경로로 처리합니다.

| 재실행 후 한 번씩 측정 | 37ee019 | GIF 정지와 터치·위치 변환 |
|---|---:|---:|
| 첫 표시 이벤트 | 23.421초 | 20.992초 |
| 전체 배치 | 76.496초 | 88.227초 |
| 진행 알림 | 2회 | 2회 |
| 진행 처리 합계 | 1.283초 | 1.880초 |
| 로딩 중 Glide 스레드 합계 | 1~8% | 0% |
| 측정 중 가장 큰 앱 PSS | 261,887KiB | 262,786KiB |

서재 탭 후 7초가 지나면 `adb shell top -m 300 -t -n 10 -d 3`에서 앱 PID에 속한 Glide 스레드의 정수 CPU 사용률을 합산했습니다. 첫 누적 표본을 제외한 9개 구간은 각각 8/3/4/3/1/7/8/5/8%와 모두 0%였습니다. `dumpsys meminfo`는 약 9~10초 간격으로 읽어 순간 최고치는 놓칠 수 있습니다. 앱 전체의 CPU 비용, 메모리 또는 배치 시간이 일관되게 줄었다고 할 수 없습니다.

배치 완료 뒤 `adb shell input` 호출 직전부터 호스트의 뷰어 화면 일부가 달라질 때까지 측정했습니다. ADB 호출 자체에 약 1초가 포함되어 있습니다. 37ee019의 터치는 2.18/1.64/1.65/1.60초, 변경판은 1.98/1.77/1.11/1.54초였고 변경판의 PAGE_DOWN/UP은 1.18/1.32/1.21/1.70초였습니다. 모두 왕복마다 비교한 영역이 원래대로 돌아왔습니다. 화면 내용은 저장하지 않았습니다.

### 배치가 끝나기 전에 넘길 때

위 두 변경만으로는 본문이 처음 보인 뒤에도 입력이 밀렸습니다. 서재에서 같은 책을 선택한 뒤 36초 이상 지나 로딩 그림이 사라진 것을 확인하고 오른쪽·왼쪽 여백을 탭했습니다. 이어서 PAGE_DOWN과 PAGE_UP을 보냈습니다. 앱이 진행 중인 배치를 끝낼 때까지 기다리지 않았습니다. 한 차례는 첫 탭 후 19초 동안 화면 변화가 없었고 나중에 한 쪽을 되돌려야 했습니다.

[장별 작업 수 제한](wrapper/membership/EpubLayoutBatch.java)은 이 뷰어가 한 번에 시작하는 장 수의 상한을 5에서 1로 낮춥니다. 기존 계산식은 43장일 때 4장을 묶습니다. 한 장씩 처리하면 다음 장을 시작하기 전에 입력을 처리할 기회가 생깁니다. 장 순서와 렌더링, 전체 쪽수 계산 및 배치 완료 조건은 유지합니다. 기존 API 19 터치 변환이 적용된 EPUB에서만 시도합니다. 알려진 계산식이 여러 개이거나 근처에서 같은 변수에 장 목록을 복사한 흔적이 없으면 그대로 둡니다.

| 배치 중 입력, 각 1회 | 첫 표시 이벤트 | 탭 다음/이전 | 페이지 키 다음/이전 | 전체 배치 |
|---|---:|---:|---:|---:|
| 기존 묶음 유지 | 18.3초 | 8.72 / 13.37초 | 3.13 / 4.58초 | 85.8초 |
| 최대 2장 | 17.4초 | 10.39 / 3.50초 | 3.07 / 2.45초 | 82.6초 |
| 한 장 | 16.4초 | 3.71 / 3.62초 | 3.46 / 2.83초 | 87.9초 |
| 한 장, 장 목록 검사 추가한 최종판 | 17.2초 | 5.74 / 2.55초 | 2.69 / 2.70초 | 91.6초 |

첫 제한 실험은 원래 번들의 변수명을 고정한 탓에 다운로드 뷰어와 일치하지 않았습니다. 표의 첫 줄은 제한이 실제로 적용되지 않은 그 실행입니다. 나머지 세 실행은 적용 로그를 확인했습니다. 각 실행에서 탭과 키 각각 한 번 왕복한 뒤 비교 영역에서 출발 화면과의 차이는 0픽셀이었습니다. 측정은 한 권으로 제한했고 각 입력 시점에 처리 중인 장이 다를 수 있습니다. **배치 중 첫 터치 지연을 줄이기 위해 한 장을 택했습니다.** 전체 배치는 대조판보다 길어졌고, 배치 중 첫 탭에는 여전히 수 초가 걸립니다.

최종판에서 전체 배치가 끝나고 다시 두 번씩 왕복했습니다. 터치는 1.73/1.36/1.95/2.00초, 페이지 키는 1.02/1.17/1.06/1.06초였습니다. ADB 명령 반환 직후부터 화면을 비교하므로 그 전에 전환이 끝나면 측정값은 명령 소요 시간과 같습니다. 왕복 네 번 모두 출발 화면으로 돌아왔습니다.

최종판은 뷰어가 열리기 전 서재에서 `Uncaught SecurityError`가 한 번 기록됐습니다. 이 오류의 원인은 이번 시험에서 확인하지 못했습니다. 같은 프로세스가 EPUB 진입부터 전체 배치와 페이지 이동을 마쳤습니다. 배치 직후 PSS는 263,425KiB였습니다.

회귀 검사는 아래 명령으로 실행합니다. 원본 APK에 포함된 뷰어도 별도로 검사해 JS에서 상한값 한 글자만 바뀌고 재적용은 원문을 유지함을 확인했습니다. APK는 API 19 서명 검증과 ZIP 검사를 통과했습니다. 37ee019와 비교해 `META-INF/` 바깥에서는 `classes2.dex`와 `assets/epubViewer/dist/app_eink.js`만 다릅니다. 시험 APK의 SHA-256은 `ebec87df0949b8713f8d81ae130bca1857f7964c78dc9bd27f04f2bf8913aef5`입니다.

```sh
cd revanced/experimental/kitkat2143/wrapper
for file in epub-*.test.cjs; do node "$file" || exit 1; done
classes=$(mktemp -d)
javac --release 8 -d "$classes" membership/EpubLayoutBatch.java EpubLayoutBatchTest.java
java -cp "$classes" me.hegelty.kitkatwrapper.EpubLayoutBatchTest
```

## 2026-12-12 EPUB 전체 배치와 목차 변환

순정 Android 4.4.2 ARMv7 AVD에서 2.14.3.0 시험판의 원래 런처와 시험 계정의 서재를 사용했습니다. 화면에 읽던 장을 먼저 표시한 뒤 나머지 장을 계산하는 순서와 앱의 완료 조건은 유지했습니다.

**병목.** 뷰어가 앱에 보낼 목차와 메타데이터를 만들 때 `core-js-bundle`의 JSON 보완 코드가 매번 직렬화 결과를 문자 단위로 다시 읽습니다. 초기 배치와 이동 시 사용하는 일반 도서 객체에는 이 처리가 불필요했습니다. [빌드 변환](wrapper/epub-es5.cjs)은 원본 SHA-256과 정확히 5개인 호출 위치를 확인하고 폴리필 실행 전 WebView의 `JSON.stringify`를 이 호출들에만 연결합니다. [전용 함수](wrapper/epub-book-json.cjs)는 짝이 없는 UTF-16 서로게이트를 이스케이프하고 유효한 쌍은 그대로 둡니다. 매번 현재 목차를 읽으므로 이전 도서 데이터를 재사용하지 않습니다. 주석, 읽기 위치 등 다른 JSON 경로는 변경하지 않습니다.

**동일 입력 비교.** 임시 진단판에서 초기 배치 시 9회, 페이지 이동 시 2회 두 방식으로 직렬화했습니다. 11회 모두 결과 문자열이 같았습니다. 변환 시간 중앙값은 기존 4,541ms, 내장 143ms였습니다. 비교 결과와 소요 시간만 수집했고 진단판은 기존 결과를 앱에 전달했습니다. 두 변환을 모두 실행한 이 판의 전체 시간은 성능 비교에서 제외했습니다.

**채택하지 않은 실험.** 별도 계측판은 43개 장의 HTML 삽입에 합계 1.1초를 썼으며, 배치 완료에는 126.7초가 걸렸습니다. 저장된 크기가 있는 장에서 작업 86개의 대기 방식을 타이머로 변경했을 때는 128.9초였습니다. 기존 이미지 요소의 완료를 직접 기다리는 실험은 첫 시도에서 적용 횟수가 0이라 제외했고 실제 73개에 적용한 실행에서 153.9초가 걸렸습니다. 이들 실험 코드는 최종판에 포함하지 않습니다.

| 뷰어 생성 기준 | 초기 표시 이벤트 | 전체 배치 완료 | 네이티브 진행 알림 | 진행 처리 합계 |
|---|---:|---:|---:|---:|
| 기존 계측판 | 20.571초 | 126.671초 | 2회 | 34.463초 |
| 목차 변환 변경 후 첫 진입 | 15.719초 | 72.159초 | 2회 | 1.092초 |
| 서재로 돌아가 재진입 | 17.597초 | 83.331초 | 2회 | 1.434초 |

진행 처리 시간은 중복 검사에서 전송을 생략한 호출도 포함하며 전체 배치 시간의 일부입니다. 최종판 설치 후 로그인 화면에서 AVD가 응답하지 않아 데이터를 지우지 않고 재시작한 뒤 다시 로그인했습니다. 서재의 같은 위치를 선택했지만 앞선 계측판과 읽기 위치 및 캐시 상태가 동일하다는 보장은 없습니다. 전체 시간의 차이를 전부 직렬화 개선 효과로 볼 수 없습니다.

**페이지 이동.** 재진입 후 페이지 키로 한 번 왕복했고, 본문 양쪽 여백에 짧은 ADB 탭을 주어 두 번 더 왕복했습니다. 탭 4회에서 이동 시작과 완료 이벤트가 각각 4회 증가했고 두 왕복 모두 비교한 영역에서 시작 화면과 차이가 0픽셀이었습니다. 호스트의 ADB 명령 실행부터 첫 화면 변화까지 1.69 / 1.31 / 1.62 / 1.44초가 걸렸습니다. 입력 명령 자체에 0.95~1.21초가 포함돼 있습니다. VNC 서버에서 모의 클릭한 일부 입력은 메뉴 표시나 텍스트 선택으로 처리돼 이동 표본에서 제외했습니다. VNC와 실기기의 터치 지연 개선 여부는 미확인입니다.

`node revanced/experimental/kitkat2143/wrapper/epub-book-json.test.cjs` 4건과 기존 진행 알림 시험 6건을 통과했습니다. 최종 시험 APK의 SHA-256은 `42fb48b3dc6ff4f8de0d43864b1cbcaf2cacadbd18288e07579f41f57ff7a573`입니다. API 19용 서명과 ZIP 검사를 통과했고, 6419830 시험판과 비교해 서명 외 변경 항목은 `assets/epubViewer/dist/app_eink.js` 하나입니다.

## 2026-12-12 EPUB 유휴 CPU 사용률

순정 Android 4.4.2 ARMv7 AVD의 2.14.3.0 시험판에서 같은 서재의 EPUB을 열었습니다. 읽기 화면이 정지해 있어도 `bookshelf_loading` 부모 레이아웃만 `GONE`이고 그 안의 ImageView는 `VISIBLE`이었습니다. Glide가 로딩 GIF의 다음 프레임을 계속 디코딩했습니다.

[KitKatDecorContent](wrapper/membership/KitKatDecorContent.java)는 EPUB 로딩 이미지가 보이지 않을 때 실행 중인 애니메이션을 정지합니다. 다시 표시되면 직접 멈춘 동일한 애니메이션만 재개합니다. 화면이 그려질 때 확인하므로 대기 중에 별도 타이머를 실행하지 않습니다. 책의 이미지와 서재의 표지에는 적용하지 않습니다.

배치가 끝난 뒤 입력 없이 `adb shell top -t -m 1000 -n 6 -d 2`를 실행했습니다. 첫 표본을 제외한 다섯 구간에서 앱에 속한 스레드별 정수 CPU 사용률을 합산했습니다.

| 조건 | 앱 전체 표본 (%) | 평균 | 그중 Glide 애니메이션 평균 |
|---|---|---:|---:|
| 8b84a4a | 18, 21, 19, 21, 19 | 19.6% | 18.8% |
| 숨은 로딩 GIF 정지 | 0, 1, 10, 2, 2 | 3.0% | 0.0% |

로딩 창이 보이는 구간은 애니메이션 스레드가 CPU를 사용했고, 창이 사라진 뒤에는 배치 진행 중에도 다섯 표본 모두 0%였습니다. 두 번의 페이지 왕복 뒤 원래 화면으로 복귀했습니다. 초기 배치는 131.4초로 앞선 121.1초보다 더 걸렸습니다. 이 변경에서 확인한 효과는 유휴 연산량 감소입니다. 실기기 전력과 배터리 수명은 측정하지 않았습니다.

## 2026-12-12 EPUB 초기 진행 알림의 중복 확인

이미 묶은 초기 알림 가운데 읽기 위치와 목차·메타데이터의 직렬화 결과가 **둘 다 직전 전송과 일치**하는 경우만 중간 전송을 생략했습니다. 첫 알림을 보내고, 완료 전에 생략한 알림이 남아 있으면 유효한 마지막 상태를 다시 보냅니다. 두 문자열은 해당 뷰어의 초기 배치 중에만 메모리에서 비교하고 `load` 시 참조를 해제합니다. 별도 캐시 파일을 쓰지 않습니다. 실제 페이지 이동이나 배치 완료 후 변경은 중복 검사 대상에서 제외했습니다.

| 같은 책 재진입, 각 1회 | 로딩 GIF 정지만 적용 | 중복 전송도 생략 |
|---|---:|---:|
| 초기 표시 이벤트 | 20.8초 | 20.2초 |
| 배치 중 네이티브 진행 알림 | 7회 | 2회 |
| 직렬화와 알림 처리 합계 | 38.5초 | 22.2초 |
| 전체 배치 | 131.4초 | 135.0초 |
| 배치 직후 앱 유휴 CPU 평균 | 3.0% | 3.2% |

두 APK의 서명 외 차이는 `assets/epubViewer/dist/app_eink.js` 하나였습니다. 전송 횟수는 줄었으나 전체 배치가 빨라졌다는 근거는 없습니다. 최종판에서 VNC 서버 측 클릭부터 화면 전환까지 1.07/0.54/0.70/0.32초가 걸렸습니다. 두 번 왕복하고 같은 영역을 비교했을 때 시작 화면과 차이는 각각 0픽셀이었습니다. 단일 AVD, 기존 서재의 한 권으로 제한한 결과입니다.

최종 시험 APK SHA-256은 `ef10fc66d20c85d0033c2888f8a6302ba6b5d2d7b1355727f1a1bd22c8b29c50`입니다.

## 2026-12-12 EPUB 초기 배치와 터치 성능

2.14.3.0의 같은 시험 계정과 기존 서재 EPUB 한 권을 Android 4.4.2 ARMv7 AVD에서 다시 열었습니다. 기기와 책이 달라지면 결과도 달라질 수 있습니다. 앱 초기 기동과 도서 다운로드 시간은 제외했습니다.

* **터치** — APK의 `eink_epubjs.js`만 수정한 대조에서는 계측 코드가 실행되지 않았습니다. 실제 `EPubWebView.loadDataWithBaseURL`의 HTML 안에서 0.2.7의 [EpubTouchCompat](../../runtime/EpubTouchCompat.java)가 인식하는 임시 입력창 생성과 포커스 전환 함수를 확인했습니다. 실험판은 해당 뷰어에만 같은 변환기를 적용합니다. 확인된 코드가 없거나 모호할 때는 원문을 유지합니다.
* **초기 배치** — 터치만 수정한 계측판에서 뷰어 생성부터 `load` 처리까지 241.8초가 걸렸습니다. 43번의 `onProgress`에 든 시간이 합계 134.3초였습니다. 각 호출은 위치와 목차, 메타데이터를 직렬화한 뒤 네이티브 앱에 전달합니다. 전체 쪽 수를 계산하는 `_getTotalPage`에는 합계 12.6초가 걸렸습니다. 각 구간은 따로 측정했으며 합계가 전체 시간과 일치하는 것은 아닙니다.
* **변경 범위** — [진행 알림 처리](wrapper/epub-progress.cjs)는 첫 진행 이벤트를 바로 전달하고, 이후 초기 진행 알림은 전체 장 수에 비례해 묶습니다. 대기 중인 알림은 유효한 패키지와 위치가 있을 때 마지막으로 한 번 전달합니다. 장별 렌더링과 실제 페이지 이동 이벤트는 그대로 유지합니다. 초기 배치가 끝나면 진행 알림도 원래 빈도로 돌아옵니다. `node revanced/experimental/kitkat2143/wrapper/epub-progress.test.cjs`로 회귀 시험을 실행할 수 있습니다.

| 측정 구간 | 대조 | 최종 시험판 |
|---|---:|---:|
| 뷰어 초기화 → `started` | 21.8초 | 19.6초 |
| 뷰어 초기화 → `load` 처리 완료 | 241.8초 | 121.1초 |
| 초기 `onProgress` 호출 횟수 | 43 | 7 |
| 초기 `onProgress` 누적 시간 | 134.3초 | 24.2초 |
| ADB 탭 → 화면 전환 중앙값 | 11.03초 | 1.86초 |

배치 시간 대조는 터치만 수정한 계측판, 탭 시간 대조는 수정 전 `5a3ab0a`입니다. 배치는 각 1회 측정했습니다. 대조군은 뷰어 생성 직전부터, 최종판은 생성 직후 리스너 등록부터 측정했습니다. `started`는 뷰어의 초기 표시 이벤트입니다. 최종판의 `KitKat EPUB layout` 로그에는 이 이벤트와 전체 배치까지의 경과 밀리초, 진행 알림 횟수와 처리 밀리초만 기록합니다. 최초 설치 시도 도중 AVD의 시스템 서비스가 재시작돼 패키지 관리자 복구 후 앱 데이터를 유지한 채 다시 설치했습니다. 첫 화면 시간의 작은 차이는 추가 반복 없이는 유의미하다고 보기 어렵습니다.

480×800 화면에서 계산 완료 후 `(430,386)`과 `(48,386)`을 번갈아 눌렀습니다. ADB 입력 명령 시작부터 중앙 450×665 영역이 달라질 때까지 약 0.15초 간격으로 관찰했습니다. 수정 전 18.08/11.05/10.88/11.00초, 수정 후 2.55/1.78/1.94/1.74초였습니다. 양쪽 모두 매번 48,584픽셀이 바뀌고 두 번의 왕복 뒤 시작 화면과 차이는 0이었습니다. 최종판은 앱의 이동 시작과 완료 이벤트도 각각 4회 확인했습니다. VNC 서버의 X 화면에서 직접 클릭하면 0.85/0.80/0.58/0.85초였습니다. ADB 명령 실행과 모바일 VPN 전송 지연을 제외한 수치입니다.

포커스만 수정한 중간 시험판에서는 본문 탭을 글자 선택으로 처리하기도 했습니다. 기존 300ms 선택 타이머의 정확한 구문이 한 번만 발견되고 시스템 길게 누르기 시간이 더 길 때 기기 설정을 적용합니다. 최종판에서 같은 위치에 1.6초 누르기는 페이지 이동이 됐고, 4초 누르기는 선택 시작 이벤트와 메뉴가 확인됐습니다. 메뉴를 닫고 원래 쪽으로 복귀했습니다. 실기기의 선택 지연과 주석 편집은 미검증입니다.

시험 APK SHA-256은 `0c993286c1acb9f0ac938faa93f7de1b269e82ceef3314c6c6e369e77c3ce775`입니다. 아래 ES5 빌드 방법을 사용했습니다. 공식 0.2.7의 소스와 배포 구성은 변경하지 않았습니다.

## 2026-12-12 EPUB 열기와 페이지 이동

순정 Android 4.4.2 ARMv7 AVD에 2.14.3.0 시험 APK 하나를 데이터 유지 방식으로 업데이트했습니다. 원래 런처에서 로그인 세션을 복원하고 서재의 한글 메뉴와 표지 여섯 개를 확인했습니다. **시험 계정의 서재에서 EPUB 한 권을 열어 다음 쪽과 이전 쪽으로 이동한 뒤 같은 프로세스에서 서재로 돌아왔습니다.** 공식 0.2.7의 지원 범위는 그대로입니다.

| 단계 | 최초 관찰과 조치 |
|---|---|
| 화면 생성 | `PageSeekbar`의 기본 손잡이, 이력 손잡이, `ViewerSettingView`의 테마 아이콘 순서로 벡터 리소스 로딩이 실패했습니다. 체크 아이콘까지 네 항목을 KitKat용 도형으로 교체한 뒤 `EPubViewActivity`가 표시됐습니다. |
| 뷰어 초기화 | `app_eink.js` 구문 오류를 ES5 변환으로 해결했습니다. 이후 Kotlin 기본 클래스 탐색에서 발생한 `AssertionError`는 2.4의 `ApkResourceInstaller`로 해결했습니다. |
| 본문 로딩 | 진단 빌드에서 로컬 서버의 첫 `META-INF/container.xml` 요청이 HTTP 404로 끝났고 패키지와 읽기 위치가 초기화되지 않았습니다. 이후 `_getLocations()`가 null에서 `cfi`를 읽었습니다. 메서드 추적에서 `ClientHandler.run → LocalServerAgent.serve` 중 원래 이용권 확인 경로가 `Handler`를 생성할 때 `Looper.myLooper()` 직후 `RuntimeException`이 발생했습니다. |
| 서버 스레드 | `KitKatTransport.installServerLooper`는 앱 내부 NanoHTTPD의 전용 연결 스레드에 Looper가 없을 때만 준비합니다. 작업 종료 시 직접 만든 큐만 정리합니다. 원래 요청, 이용권 검사, 응답, 예외를 교체하지 않습니다. 수정 후 같은 책을 열 수 있었습니다. 기동 중 `SecurityError`와 NCG 경고는 성공한 실행에서도 관찰됐습니다. |
| 실패 후 복귀 | 최종 시험판에서는 로딩 완료 이벤트에 패키지나 읽기 위치가 없으면 성공 콜백을 보내지 않고 오류를 표시합니다. 뷰어의 시스템 액션바 생성을 막아 뒤로 가기 시 발생하던 `ActionBarImpl.doHide` 예외를 해결했습니다. 실패 안내에서 뒤로 가기를 누른 뒤 같은 PID로 서재에 복귀했습니다. |

**페이지 이동 검증.** ARM 에뮬레이터에서 최초 배치에 수 분이 걸렸습니다. `onProgress` 중에는 입력 없이도 화면이 변해 이 구간을 판정에서 제외했습니다. 배치 종료 후 읽던 페이지 안내를 확인하고 화면이 안정된 뒤 오른쪽과 왼쪽을 차례로 눌렀습니다. 같은 450×665 영역의 밝기 차이가 50 이상인 픽셀은 다음 쪽에서 48,584개, 이전 쪽으로 돌아온 뒤 최초 화면 대비 0개였습니다. 서재로 복귀한 뒤 같은 항목을 다시 열어 두 번째 왕복에서도 48,584개와 0개를 확인했습니다. 이때 `onRelocate`와 `onRelocated`가 각각 두 번 발생했습니다. 화면과 본문은 저장하지 않았습니다.

두 번째 실행에서 뷰어 초기화부터 마지막으로 관찰한 `onProgress`까지 약 4분 30초가 걸렸습니다. 화면에 읽던 쪽이 먼저 나타났고 이후에도 장별 배치가 이어졌습니다. 두 번의 왕복에서 탭 이후 화면 변화가 처음 관찰되기까지 약 8~14초가 걸렸습니다. 2초 간격으로 관찰한 AVD 수치이며 실기기 응답 시간은 측정하지 않았습니다.

**남은 한계.** 검색 WebView의 세션 쿠키 메서드를 생략한 기존 로컬 임시 조치가 포함돼 있습니다. 검색 로그인 연동은 검증하지 않았습니다. API 19의 키 용도 제한 차이도 남아 있습니다. 이 결과는 기존 시험 계정과 이미 서재에 있던 한 권에 한정하며 신규 다운로드, 실기기 성능, 다른 도서 형식은 다루지 않습니다.

아래 `--dexposed-key-request` 빌드에서 ES5 변환을 켜려면 먼저 같은 셸에서 다음을 실행합니다. 원본 스크립트의 SHA-256과 변환 결과의 ES5 구문을 검사합니다. 빌드 폴더에 도서 파일이나 계정 정보는 필요하지 않습니다.

```sh
deps=$(mktemp -d)
npm install --prefix "$deps" --ignore-scripts --no-audit --no-fund \
  @babel/core@7.28.5 @babel/preset-env@7.28.5 acorn@8.15.0 \
  core-js@3.46.0 core-js-compat@3.46.0 esbuild@0.25.12 \
  fast-text-encoding@1.0.6 whatwg-fetch@3.6.20
export NODE_PATH="$deps/node_modules" MILLIE_EPUB_ES5=1
```

최적화 전 로컬 시험 APK의 SHA-256은 `07fcddedf0a65f9370cf2fc93e10af287ee26cdfe3a616665b586f07754c7c88`입니다. 요청 상태를 수집하던 임시 진단 코드는 이 APK에서 제외했습니다.

## 실험 패치 적용 및 검증

밀리 e-ink **2.14.3.0 (코드 232)** 의 최소 API를 23에서 19로 낮추고 ARMv7용 SQLCipher를 교체하는 ReVanced 번들입니다. 이 번들만 적용한 APK에서는 설치와 네이티브 라이브러리 적재까지 확인했습니다. 아래 Dexposed 추가 시험에서는 원래 SplashActivity의 로케일 초기화를 통과했습니다. 일반 사용자가 설치하는 0.2.7과는 별도의 로컬 시험 번들입니다.

공식 원본 APK의 SHA-256은 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`입니다. 실험 번들의 SHA-256은 `1aad301ee8b449b9a1731db501aa9805c1e1b6a2f2697e824fa7dbaa197562ff`입니다. 저장소 루트에서 다음 명령으로 로컬 번들을 적용할 수 있습니다. `original`은 공식 원본 파일의 실제 경로로 설정하세요.

```sh
original=/path/to/millie-app-2.14.3.0.apk
bundle=work/revanced/millie-eink-2.14.3-kitkat-experiment.1.rvp
output=work/revanced/kitkat2143-local-test.apk
java -jar work/revanced/tools/revanced-cli-6.0.0-all.jar patch \
    "$original" -p "$bundle" -b --exclusive \
    -e 'Millie e-ink 2.14.3 KitKat experiment' -o "$output"
python3 revanced/experimental/kitkat2143/verify_preview.py "$original" "$output" \
    --apksigner "$ANDROID_HOME/build-tools/35.0.0/apksigner"
```

독립 검사기는 원본 APK의 SHA-256, 대상 기기의 API 19 서명 요건, 서명 파일을 제외한 APK 항목 1,359개의 구성을 확인합니다. 매니페스트에서는 최소 API 한 바이트가 바뀌었고, 원본 라이브러리 중 `lib/armeabi-v7a/libsqlcipher.so` 하나를 교체했습니다. 최종 CLI 산출물에서 `aapt2 dump badging` 결과는 최소 API 19, 대상 API 31입니다.

번들을 다시 만들려면 [네이티브 빌드 절차](native/README.md)로 `work/sqlcipher19`를 생성한 후 `python3 revanced/experimental/kitkat2143/build_preview.py work/sqlcipher19`를 실행합니다. 두 번의 독립 빌드에서 위 번들 체크섬을 확인했습니다.

### 자체 시험 키로 2.14.3 진단 APK 빌드

위 CLI 출력 파일을 이 문서의 2.14.3 래퍼 빌드에 사용할 때는 다음과 같이 설정합니다. `original`은 공식 APK, `output`은 바로 위 패치 명령의 결과입니다. 이전 시험 APK(`91ff79db…`)도 기존 명령으로 사용할 수 있습니다.

```sh
export MILLIE_2143_ORIGINAL_APK="$original"
input_apk="$output"
kitkat_baseline="$output"
```

래퍼는 공식 원본의 전체 SHA-256을 확인한 뒤 입력 APK의 비서명 항목 1,359개를 검사합니다. 매니페스트와 ARMv7 SQLCipher에는 API 19용 기대 해시를 사용하고, 나머지는 공식 원본과 대조합니다. 이어서 API 19 서명 검증을 통과해야 컴파일을 시작합니다. 이 검사는 빌드 호스트에서 실행됩니다.

2026-12-10에 소스와 고정된 네이티브 입력으로 다시 만든 ReVanced 번들은 기존 번들과 바이트가 일치했습니다. 공식 APK에 이 번들을 적용하고 새 키로 서명한 입력과 기존 입력으로 각각 `--dexposed-key-request`를 빌드했습니다. 서로 다른 인증서로 서명한 최종 APK 두 개 및 앞서 기기에서 시험한 합성 ID 진단 APK(`eb57a943…`)의 비서명 항목 **1,362개가 모두 바이트 단위로 일치**했습니다. 새 결과의 최소 API는 19, 버전 코드는 232, 런처는 원래 `SplashActivity`였습니다. 서명이 없는 입력, 추가 항목이 있는 입력, AndroidX 버전 파일 한 개를 바꾸고 유효하게 서명한 입력은 각각 거절됐습니다. 이번 검증은 빌드 재현성까지이며 로그인 화면의 60초 유지와 실제 계정 사용은 미검증입니다.

### 0.2.7 방식의 m7a 재서명 검사 수정과 KitKat 합성 로그인

2026-12-11에 0.2.7의 재서명 대응과 같은 방향을 2.14.3.0의 `assets/m7a`에 적용했습니다. 원본 m7a는 AES 컨테이너 안의 ARMv7 ELF이며 SHA-256은 `703e9ee2cef92b595b9327aefa8f222c19e2bf171a4b9dcd53d220e3987644e0`입니다. 두 호출 지점의 원래 명령과 목적은 다음과 같습니다.

| 오프셋 | 원래 명령 | 실험 수정 | 목적 |
|---|---|---|---|
| `0x2bca56` | `00f0b9f8` (`bl 0x2bcbcc`) | `012000bf` (`movs r0,#1` + `nop`) | 재서명 검사 결과를 성공 쪽으로 고정 |
| `0xbfcc4` | `aad000eb` (`bl 0xf3f74`) | `0000a0e1` (`nop`) | 감지 뒤 실행되는 헬퍼 호출을 생략 |

`wrapper/m7a_compat.py`가 원본 m7a의 해시와 두 원래 명령을 확인한 뒤 수정합니다. 결과 m7a SHA-256은 `93369dc8ed94c4f90dc9f32678ba3f69fec58e5cff8b6eb4e3fcb0118645d1cb`입니다. 2.4의 `agconfig` 갱신과 달리 2.14.3의 `agconfig`에는 `141` 항목이 없어, 이 실험은 m7a 외의 자산을 바꾸지 않았습니다.

KitKat의 로그인 화면에서는 `button_login_guide` 이미지가 로그인 버튼 중앙을 덮어 중앙 탭이 이용 안내로 이동했습니다. 이 호환 레이어는 API 19의 원래 `LoginActivity.onCreate` 뒤에 이 오버레이를 `GONE`으로 바꿔 로그인 버튼을 정상 입력 대상으로 복원합니다.

빌드는 기존 API 19 실험 APK `91ff79db…`와 2.4용 Conscrypt 2.5.2 AAR를 사용합니다. `MILLIE_CONSCRYPT_AAR`를 지정하면 Conscrypt 클래스와 ARMv7 JNI를 wrapper DEX/APK에 넣고, 시작 프로바이더가 `Conscrypt`를 TLS 공급자로 등록합니다. 인증서 신뢰와 호스트 이름 검증은 그대로 둡니다.

```sh
MILLIE_CONSCRYPT_AAR=work/revanced/tools/conscrypt-android-2.5.2.aar \
bash revanced/experimental/kitkat2143/wrapper/build.sh \
  work/revanced/kitkat2143-experiment.apk \
  /tmp/millie-ci-sdk/android-35/android.jar /tmp/millie-ci-sdk/android-15 \
  /tmp/millie-morphe-inspect/desktop.jar work/build-final work/base.apk \
  --dexposed-key-request /tmp/dexposed-support19-glHxZNyb/dexposed.aar \
  /tmp/millie-language-compare/core.aar /tmp/millie-insets-notif-dsp5Q16D/savedstate.aar
python3 revanced/experimental/kitkat2143/wrapper/m7a_compat.py \
  work/build-final/base.apk work/build-final/unsigned.apk
$ANDROID_HOME/build-tools/35.0.0/apksigner sign \
  --ks work/build-final/debug.p12 --ks-pass pass:android \
  --v4-signing-enabled false -o work/build-final/signed.apk work/build-final/unsigned.apk
```

이번 기기 시험에 설치한 최종 KitKat APK의 SHA-256은 `64072ebb7e87f88a41aba2bdcf277ac7628658933d74be8b2fe3360788c3c291`입니다. 서명이나 ZIP 재포장 방식에 따라 전체 APK 해시는 달라질 수 있습니다. API 24에서는 두 m7a 수정만 적용한 APK가 원래 로그인 양식을 같은 PID로 90초 이상 유지했고 자기 종료 신호가 없었습니다. 순정 Android 4.4.2/API 19 ARMv7에서는 최종 후보를 새로 설치해 다음을 확인했습니다.

| 항목 | 관찰 결과 |
|---|---|
| 앱 시작과 TLS | PID 3416이 시작됐고 `MillieTls: TLS engine ready: Conscrypt insertedAt=1`이 기록됐습니다. |
| 로그인 화면 | 원래 `LoginActivity`의 아이디·비밀번호 입력란과 로그인 버튼을 읽었고, 같은 PID로 **63.6초** 유지됐습니다. |
| 합성 제출 | 예약 도메인 `compat-test@example.invalid`와 시험 비밀번호를 1회 제출했습니다. 앱의 `비밀번호를 확인해주세요` 안내가 나타났고 앱 UID TCP 송신 +5,813바이트·수신 +7,959바이트가 증가했습니다. |
| 종료 신호 | 63.6초 관찰과 제출 뒤에도 PID 3416이 살아 있었고 `Sending signal … SIG: 9`, `am_proc_died`, 치명적 예외는 발견되지 않았습니다. |

이 결과는 합성 자격 증명의 서버 거절까지 확인한 것이다. 이용 권한이 있는 실제 계정 로그인, 세션 복원, 서재 진입, EPUB 다운로드·열기와 페이지 이동은 아직 검증하지 않았다. 보호 기능을 제거하는 상용 배포가 아니며, 0.2.7 공식 지원판은 변경하지 않는다. [m7a 패치 소스](wrapper/m7a_compat.py) · [빌드 입력 검증](../wrapper/build.sh) · [KitKat 테스트 절차](physical-comparison.md)

#### 실제 계정 로그인 시도와 API 19 KeyStore

실제 시험 계정을 사용한 로그인 요청에서 KitKat의 <code>AndroidKeyStore</code>가 앱의 <code>KeyGenParameterSpec</code>을 <code>InvalidAlgorithmParameterException</code>으로 거절하는 것을 확인했습니다. 시험용 APK에 한해 승인된 <code>KeyPairGeneratorSpec</code> 변환을 <code>KeyRequestProvider</code>에 연결했습니다. 변환 뒤 로그는 <code>translated AndroidKeyStore request to KeyPairGeneratorSpec</code>, <code>flag assignment=true</code>, <code>entry assignment present=true</code>를 기록했고 키 초기화가 완료됐습니다. 이 변환은 RSA 2048/F4 키를 기존 AndroidKeyStore에 저장하지만 API 19에서는 원본의 복호화 전용 용도, 다이제스트, 패딩 제한을 시스템 수준에서 강제할 수 없습니다. 같은 UID의 코드가 키를 서명에 사용할 수 있으며, 이 차이는 시험용 APK에만 적용했습니다.

로그인 화면에서는 <code>image_login_bottom</code>이 비밀번호 입력란 중앙을 덮어 비밀번호가 입력되지 않는 문제도 확인해 <code>button_login_guide</code>와 함께 API 19에서 숨겼습니다. 실제 로그인 요청은 서버까지 전송됐지만, 제공된 이메일 형식 아이디와 사용자가 확인한 영문 아이디 모두 서버에서 ‘아이디(영문 아이디 또는 휴대폰번호) 또는 비밀번호를 확인해주세요’로 거절됐습니다. 비밀번호에 포함된 <code>*</code>가 셸 확장으로 바뀌지 않도록 인용한 재시도에서도 같은 응답이었습니다. 따라서 실제 계정 로그인 성공, 세션 복원, 서재·EPUB 검증은 **미완료**입니다. E-ink에 등록된 정확한 아이디와 그 계정의 비밀번호가 필요합니다. 계정 값은 문서에 기록하지 않았습니다.

2026-12-12 비밀번호를 파일 값으로 변경한 뒤, 좌표 탭 대신 하드웨어 Tab 포커스로 아이디·비밀번호·로그인 버튼을 차례로 선택해 실제 로그인에 성공했습니다. 앱 데이터와 세션을 유지한 채 프로세스를 강제 종료하고 원래 런처로 다시 시작했을 때 로그인 화면을 거치지 않고 <code>BookshelfActivity</code>로 복원됐습니다. 서재 진입 직후에는 API 21 전용 WebView 쿠키 호출과 AndroidX 부모 중첩 스크롤 호출이 각각 예외를 냈습니다.

검색 WebView의 쿠키 메서드를 통째로 생략한 시험에서는 서재 액티비티는 유지됐지만 WebView 콘텐츠가 비어 있었고, 원래 보관함 목록 액티비티는 열렸으나 선택 가능한 책 항목을 확인하지 못했습니다. EPUB 뷰어 진입과 페이지 이동은 **미검증**입니다. 실제 BFF 세션 쿠키를 유지하는 API 19 대체 구현과 VNC 프레임버퍼 갱신 문제가 남아 있습니다. 이번 부분 수정은 기기 시험용 로컬 APK에만 적용했고 원격 커밋하지 않았습니다.

### 최종 패치 결과의 기기 시험

CLI가 서명한 시험 APK의 SHA-256은 `91ff79db47300926c8e6c3777e24912d38c655f449867a4963941f5f22899400`입니다. 다른 키로 서명하면 결과 APK의 해시는 달라집니다.

Android 4.4.2/API 19 ARMv7에 이 파일을 설치하고 런처로 두 번 시작했습니다. 각 실행의 PID는 1322와 1547이었습니다. 두 프로세스 모두 `libsqlcipher.so` 적재에 성공했고 각각 약 35초, 32초 뒤 `SplashActivity`에서 종료됐습니다. 두 번 모두 메인 스레드의 첫 예외는 `NoSuchMethodError: java.util.Locale.toLanguageTag`였고 최상단 호출자는 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`(3902행)였습니다. 로그인 화면에 도달한 횟수는 0/2입니다.

Android 6.0/API 23 ARMv7에서도 최종 APK와 공식 원본을 같은 에뮬레이터에 차례로 새로 설치했습니다. 실험 APK는 시작 화면을 표시한 뒤 프로세스가 종료돼 로그인 폼에 도달하지 못했습니다. Android 6.0에서의 종료 원인은 확인되지 않았습니다. 공식 원본은 로그인 화면에 진입했고 가상 계정을 한 번 제출한 뒤 계정 정보 거절 안내가 표시됐습니다. 제출 구간에서 원본 앱 UID의 TCP 송신은 6,447바이트, 수신은 7,489바이트 증가했습니다.

### 순정 KitKat에 APK만 설치한 언어 호환 시험

Google의 Android 4.4.2/API 19 ARMv7 r05 이미지에서 밀리 2.14.3.0의 런처를 실행했습니다. 이미지 SHA-256은 `c7f65e9875455a07b5336de67042fb83dacdb82fcf117d544eab86d1782bf162`이며 배포 이미지와 일치했습니다. 각 시험 APK는 같은 키로 서명했고 시험 사이에 앱 데이터를 비웠습니다.

* **최소·대상 API를 모두 19로 설정**. 실험 번들이 만든 APK에서 `targetSdkVersion`만 31에서 19로 낮췄습니다. 첫 실행과 재실행 모두 SQLCipher 적재 후 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`에서 같은 예외가 발생했습니다.
* **ICU4J를 앱에 동봉**. 위 APK에 순수 ICU4J 4.8.1.1의 `classes2.dex`와 원래 경로의 데이터 파일 2,179개를 추가했습니다. 첫 실행에서 앱의 표준 MultiDex가 보조 DEX 한 개를 추출하고 Dalvik 최적화를 완료했습니다. 같은 프로세스에서 SQLCipher가 적재된 뒤 AppCompat이 플랫폼의 `Locale.toLanguageTag()`를 직접 호출해 종료됐습니다.
* **기본·한국어 리소스만 유지**. 대상 API 19 대조군에 Android Build Tools의 `aapt2 optimize -c ko`로 만든 리소스 테이블을 넣었습니다. 비서명 항목 중 `resources.arsc`만 달라졌으며 `aapt2 dump badging`에서 로케일은 기본값과 `ko`만 남았습니다. 시험 기기의 언어인 `en_US`를 그대로 둔 상태에서 두 번 모두 SQLCipher가 적재된 뒤 같은 AppCompat 호출로 종료됐습니다.

세 APK를 두 번씩 시작해 총 여섯 번 관찰했습니다. 모두 로그인 화면에 도달하기 전에 종료됐습니다. 번역 리소스를 줄이는 변경은 시작 화면에서 시스템 로케일을 읽는 코드까지 제거하지 않았습니다.

AndroidX AppCompat 1.7.1 공개 소스의 `getConfigurationLocales(Configuration)`는 API 19에서 `LocaleListCompat.create(conf.locale)`를 반환합니다. 이 경로는 언어 태그 문자열로 변환할 필요가 없습니다. 배포된 밀리 앱의 종료 스택은 해당 입력을 API 21용 함수로 보내고 있습니다. APK의 일반 DEX에서는 이 호출부가 확인되지 않았습니다. [REA 분석 및 호환 함수 비교](locale/README.md)

### Morphe에서 수정할 호출 위치 확인

Morphe Desktop 2.6.3의 내장 Patcher 2.8.2로 실제 패치를 실행해 `classDefByOrNull`과 `classDefForEach`가 볼 수 있는 클래스와 명령을 조회했습니다. 호출 대상은 인수 없이 문자열을 반환하는 `java.util.Locale.toLanguageTag()`입니다. [Morphe Desktop 2.6.3](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.6.3)

| 입력 | 검사한 클래스 | AppCompatDelegateImpl / 내부 Api21Impl | 해당 메서드 직접 호출 |
|---|---:|---|---:|
| 밀리 2.14.3.0 공식 APK | 80 | 둘 다 찾지 못함 | 0 |
| Google Maven의 AppCompat 1.7.1을 DEX로 만든 대조 APK | 410 | 둘 다 확인 | 1 |

대조 APK에서는 내부 `Api21Impl`에서 호출을 찾았습니다. 밀리 원본에서는 앱의 실행 스택에 나왔던 해당 위치를 Morphe의 DEX 패치 대상으로 확보하지 못했습니다. [실행한 Morphe 검사 소스](locale/MorpheLocaleProbe.kt)

### APK 안의 `.jet` 파일 형식 확인

공식 2.14.3.0 원본을 Apktool 3.0.3의 `d --all-src`로 분해했습니다. 도구가 분해한 DEX는 루트 `classes.dex` 하나였고, 생성된 Smali 파일은 80개였습니다. 디코딩 결과 전체의 `toLanguageTag` 문자열과 Smali의 `invoke-virtual` 및 `invoke-virtual/range` 직접 호출은 모두 0건이었습니다. ZIP 항목 1,362개의 압축 해제 바이트를 별도로 검사한 결과도 같았습니다. 네이티브 라이브러리 52개를 포함해 ASCII·UTF-16LE·UTF-16BE 문자열이 없었고, 파일 내부 오프셋까지 검사해 헤더와 체크섬이 검증된 표준 DEX는 루트 파일 한 개였습니다.

별도 대조 APK에서는 동일한 표준 DEX를 `assets/probe.dex`와 `assets/probe.jet`라는 이름으로 각각 넣었습니다. Apktool 3.0.3은 전자를 Smali로 분해했고 후자는 자산으로 복사했습니다. 대조 DEX의 일반 호출과 `/range` 호출 두 건은 제안한 정규식으로 교체 후 재조립·재분해해 레지스터가 유지됐음을 확인했습니다. 공식 APK의 교체 건수는 0이어서 이 방식으로 새로 서명한 밀리 APK는 생성하지 않았습니다. [Apktool의 디코딩 옵션](https://apktool.org/docs/cli-parameters/)

2.14.3.0 공식 APK의 `assets/classes.jet`부터 `assets/classes5.jet`까지 다섯 항목은 모두 같은 첫 8바이트(`a5 2c bc 13 c5 04 10 2e`)를 갖습니다. APK의 ZIP 항목을 읽은 뒤 각 항목에 대해 검사했을 때 `file`은 모두 `data`로 표시했고 Python의 `zipfile.is_zipfile`은 모두 거짓을 반환했습니다. 표준 DEX 헤더로 시작하는 항목도 없었습니다. 공식 2.4.0.0에는 같은 이름 패턴의 항목이 세 개였고, 첫 두 파일의 시작 바이트는 서로 달랐습니다. 이 비교로는 두 버전의 내부 형식 호환성이나 특정 AndroidX 클래스의 파일 위치를 결정할 수 없습니다.

같은 검사를 보유한 공식 APK 13개에 적용했습니다. 2.3과 2.4에서는 각각 세 파일의 시작 바이트가 모두 달랐습니다. 배포 파일명 기준 2.5~2.9에서는 세 파일 모두에, 2.10·2.12·2.13·2.14.0·2.14.2·2.14.3에서는 다섯 파일 모두에 위의 8바이트가 있었습니다. 특히 파일명이 2.5인 APK의 내부 버전은 2.4이므로 매니페스트의 버전 이름만으로 포장 형태를 구별할 수 없습니다.

Morphe의 원시 리소스 패치는 APK에 들어 있는 파일을 교체할 수 있습니다. 해당 기능으로 이 컨테이너의 메서드를 해석하거나, 수정한 내용을 밀리 로더가 읽는 형식으로 저장할 수 있다는 공개 명세는 확인되지 않았습니다. [Morphe 패치 유형](https://github.com/MorpheApp/morphe-patcher/blob/main/docs/2_patches_intro.md)

ReVanced Patcher도 APK 안의 임의 파일 읽기·쓰기를 지원합니다. 이 저장소의 기존 번들은 이 기능과 밀리 2.4용 코드를 조합해 특정 `.jet` 안의 DEX를 수정합니다. ReVanced CLI 6.0.0의 `list-patches --packages --versions`로 배포 번들 0.2.7을 조회했을 때 TLS와 EPUB touch 양쪽의 호환 버전은 `kr.co.millie.eink` 2.4.0.0 하나였습니다. 2.14.3 컨테이너를 읽고 쓰는 기능은 이 번들에서 확인되지 않았습니다. [ReVanced Patcher 기능 문서](https://github.com/ReVanced/revanced-patcher)

### 2.14.3.0에서 DEX 이외의 패치 지점을 조사한 결과

위 공식 원본을 대상으로 ZIP 항목 1,362개의 압축을 풀어 각 항목의 CRC를 확인했습니다. REA의 ZIP 목록과 항목 수가 일치했습니다. 아래 내용은 2026-12-08의 정적 조사이며, 실행 경로는 순정 API 19에서 수집한 앱 로그로 확인했습니다.

| 조사 영역 | 확인 결과 | KitKat의 로그인 오류와의 관계 |
|---|---|---|
| ART 빌드 프로필 | `baseline.prof`와 `baseline.profm`에는 `classes.dex`, `classes3.dex`, `classes4.dex`, `classes5.dex` 네 이름이 기록돼 있습니다. 프로필의 `classes.dex`는 메서드 ID 64,222개, 타입 ID 9,035개이고, APK에서 읽히는 동명의 DEX는 각각 1,053개와 284개입니다. | 프로필이 가리키는 DEX 구성과 배포본에서 보이는 DEX 구성이 다릅니다. 프로필에는 호출 명령이 없고, 이름만으로 개별 `.jet` 파일과 연결할 수 없습니다. |
| Android 리소스와 웹 파일 | 리소스 테이블 8,603개 항목과 바이너리 XML 740개를 해석했습니다. 로그인 레이아웃 `res/1b.xml`에는 네이티브 입력란 두 개와 제출 버튼이 있습니다. 패키지 내부의 HTML 8개와 JS 17개는 뷰어·검색용이었고, 해당 HTML에는 입력 폼이 없었습니다. | 로그인 액티비티는 양식이 보이기 전 AppCompat 초기화에서 종료됩니다. 레이아웃이나 번들 JS에서 해당 호출을 바꿀 위치는 발견되지 않았습니다. |
| 네이티브 라이브러리 | ABI 4종에 각 13개씩 든 ELF 52개의 동적 심볼을 확인했습니다. ARMv7에서 NDK r25c의 API 19·23 공개 심볼과 필수 임포트를 비교했을 때 차이가 확인된 라이브러리는 SQLCipher였고, 심볼은 `mmap64`, `sigdelset`, `sigfillset`, `signal`이었습니다. | 기존 KitKat용 SQLCipher는 이 네 심볼을 요구하지 않으며 실제로 로드됐습니다. 그 뒤의 예외는 Java에서 발생했습니다. 이 비교는 다른 네이티브 기능 전체의 호환성을 보증하지 않습니다. |
| 표준 파일과 비표준 자산 | 중첩 ZIP·JAR·APK는 없었습니다. 확장자가 `.bin`인 `DebugProbesKt.bin`은 JVM 바이트코드지만, 메서드 세 개는 Kotlin 코루틴 디버깅용이었습니다. 비표준 자산에는 `.jet` 다섯 개와 각각 약 3.4~4.2 MiB인 `assets/664`, `assets/686`, `assets/m7a`, `assets/m8a`가 있습니다. | 비표준 자산에서는 파일의 외부 형식을 검사했습니다. 어느 파일이 AppCompat 메서드를 제공하는지는 확인되지 않았습니다. |

빌드 프로필의 DEX 키와 메서드 수를 읽는 형식은 [AndroidX ProfileTranscoder](https://raw.githubusercontent.com/androidx/androidx/androidx-main/profileinstaller/profileinstaller/src/main/java/androidx/profileinstaller/ProfileTranscoder.java)에서 확인할 수 있습니다. Google의 [바이너리 프로필 문서](https://developer.android.com/topic/performance/baselineprofiles/manually-create-measure#dump-profile)도 클래스·메서드 이름을 복원할 때 일치하는 DEX가 필요하다고 설명합니다.

### Dalvik의 메서드 인덱스로 대조한 DEX 후보

API 19 기기 로그의 PID 1106에서 Dalvik 검증기가 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`를 호출자로 지목한 직후, 해결하지 못한 `Locale.toLanguageTag()`의 가상 메서드 참조 인덱스를 `59928`로 출력했습니다. 이 수치는 호출자 DEX의 메서드 ID 테이블에 대한 인덱스입니다. [Android 4.4.2 Dalvik 검증기](https://github.com/aosp-mirror/platform_dalvik/blob/android-4.4.2_r1/vm/analysis/CodeVerify.cpp#L1065-L1082)

| 프로필에 기록된 키 | 메서드 ID 개수 | 인덱스 59928 수용 가능 |
|---|---:|---|
| `classes.dex` | 64,222 | 가능 |
| `classes3.dex` | 58,339 | 불가 |
| `classes4.dex` | 53,943 | 불가 |
| `classes5.dex` | 36,907 | 불가 |

프로필의 네 항목 가운데 남는 후보는 CRC32 `18fe56c9`의 논리적 `classes.dex`입니다. APK 루트의 동명 파일은 CRC32 `a5379fa0`에 메서드 ID 1,053개입니다. 보관 중인 공식 APK 13개의 ZIP 항목 16,267개와 프로필의 네 CRC32를 비교했을 때 일치한 항목은 없었습니다. 이 결과는 프로필에 없는 DEX나 다른 형식으로 저장된 코드를 배제하지 않으며, 특정 `.jet`에 대한 파일 오프셋을 제공하지 않습니다.

같은 KitKat 시험 APK에서 빌드 프로필 두 파일을 유지한 경우와 제거한 경우를 비교했습니다. 두 APK를 같은 키로 서명했고 프로필을 제외한 비서명 항목 1,357개가 모두 일치했습니다. 순정 API 19 ARMv7에 각각 새로 설치해 원래 런처로 한 번씩 시작했습니다. 프로필 포함 APK는 PID 1261에서 약 30초 뒤, 제거 APK는 PID 1511에서 약 32초 뒤 종료됐습니다. 두 경우 모두 Dalvik이 동일한 호출자에서 인덱스 `59928`을 해석하지 못했습니다. 메서드 안의 명령 위치는 `0x0000`이었고, 기본 시스템 로그에서 이 클래스에 대응하는 파일 경로는 확인되지 않았습니다. 로그인 화면 도달은 0/2회였습니다.

### 실제 AppCompat를 정의한 런타임 DEX

순정 Android 4.4.2 ARMv7에서 두 AndroidX 클래스의 정의 로더를 조회한 뒤, 이 로더가 이미 열어 둔 다섯 `DexFile`의 `entries()`를 확인했습니다. 클래스 이름은 `androidx.appcompat.app.AppCompatDelegateImpl`과 그 내부 `$Api21Impl` 두 개만 대조했습니다. PID 1273, 1732, 2042 모두 첫 번째 `classes.zip`에서 두 클래스가 발견됐고, `classes2.zip`부터 `classes5.zip`까지는 각각 두 클래스 모두 없었습니다. 같은 프로세스의 대조 검사에서는 진단 런처가 APK의 보조 DEX에서만 발견됐습니다. [검사 코드](wrapper/membership/LaunchActivity.java) · [Android DexFile API](https://developer.android.com/reference/dalvik/system/DexFile#entries())

PID 2042에서 확인한 경로는 `/data/data/kr.co.millie.eink/fa1cb8a986b10bb2199468bc81bf30d5/d/4cb4569b070eefd18cced301014606f5/classes.zip`입니다. 클래스 소속을 확인한 직후 같은 경로에서 측정한 파일 전체 길이는 116바이트였습니다. ZIP 디렉터리에는 이름이 비어 있는 항목 하나가 있었고, 비압축 크기는 0바이트였습니다. 그 뒤 같은 PID에서 원래 시작 화면이 인덱스 59,928의 `Locale.toLanguageTag()`에서 종료됐습니다. 새로 설치한 첫 기동(PID 1732)도 동일한 소속·크기를 보고했고 그 기동은 알림 API 오류에서 종료됐습니다.

앞서 기록한 두 번의 Dalvik DexOpt 로그에서 `classes.zip`의 최적화 입력 DEX 길이는 모두 5,817,244바이트였습니다. 공식 APK에는 루트 `classes.zip` 항목이 없고, `assets/classes.jet`의 비압축 항목 크기는 3,404,648바이트입니다. 확인한 공식 APK 13개의 ZIP 항목 16,267개 중 비압축 크기가 5,817,244바이트인 항목은 없었습니다. 이 관측으로는 어떤 APK 항목이 런타임 DEX를 생성하는지 단정할 수 없습니다. [Dalvik의 DexOpt 길이 출력](https://github.com/aosp-mirror/platform_dalvik/blob/android-4.4.2_r1/vm/analysis/DexPrepare.cpp#L802-L815)

재현 시 기존 [래퍼 빌더](wrapper/build.sh)의 일곱 번째 인수에 `revanced/experimental/kitkat2143/wrapper/membership/LaunchActivity.java`를 지정하고 앱 런처를 실행하면 `MillieDexMember` 태그에 결과가 기록됩니다. PID 1732와 2042에서 시험한 단일 APK의 SHA-256은 `0371f768264ec562b658b8e5cba3f528b7cc334c884c6c15b86aaccc7534181e`입니다. 저장소의 소스로 다시 빌드한 APK에서도 두 DEX와 매니페스트가 실험에 쓴 APK와 바이트 단위로 일치했습니다.

### 배포 APK의 후보 파일과 이전 버전 대조

공식 APK 13개의 표준 `baseline.prof`와 `baseline.profm`을 비교했습니다. 2.14.3.0의 논리적 기본 DEX는 CRC32 `18fe56c9`, 메서드 ID 64,222개, 타입 ID 9,035개입니다. 2.14.2.0은 `c8776636`, 64,215개, 9,034개입니다. 이전 12개 빌드 중 2.14.3.0의 기본 DEX 기록과 일치하는 것은 없었습니다. 두 버전에서 기록이 일치한 `classes3.dex`와 `classes4.dex`는 기기에서 오류 클래스가 발견된 DEX와 다릅니다.

다섯 `.jet` 항목을 가진 여섯 공식 버전(2.10, 2.12, 2.13, 2.14.0, 2.14.2, 2.14.3)에서 가능한 15개 버전 쌍을 모두 비교했습니다. 논리적 기본 DEX의 체크섬이 같았던 한 쌍(2.12·2.13)은 `assets/classes.jet`의 비압축 크기도 같았고, 체크섬이 달랐던 14쌍은 크기도 달랐습니다. 같은 기준에서 `assets/classes5.jet`는 14/15쌍이 일치했습니다. 2.14.2에서 2.14.3으로 넘어갈 때 첫 번째 자산은 400바이트, 다섯 번째는 192바이트 커졌고 두 번째부터 네 번째까지는 크기가 유지됐습니다. 다섯 파일 중 첫 번째가 기본 DEX의 가장 유력한 후보입니다. 이 수치는 버전 간 변화의 일치 횟수이며 클래스 식별이나 교체 가능한 바이트 위치를 증명하지 않습니다.

비교 대상을 여섯 APK에 공통으로 들어 있는 ZIP 파일 경로 전체로 넓혔습니다. 디렉터리를 제외한 공통 경로 1,356개(그중 `assets/` 아래 52개)에서 기본 DEX 체크섬과 비압축 크기의 변화가 15쌍 모두 일치한 경로는 `assets/classes.jet` 하나였습니다. 2.12 또는 2.13을 제외하면 체크섬이 같은 쌍이 사라져 후보가 3개로 늘어났습니다. 비교에는 표준 빌드 프로필과 ZIP 중앙 디렉터리만 사용했습니다.

NHN의 공개 콘솔 절차는 개발자가 원본 APK/AAB를 업로드해 보호 처리한 배포물을 받는 방식입니다. 해당 문서에서 밀리의 배포 APK를 입력으로 편집 가능한 원본이나 자산별 빌드 대응표를 받는 기능은 찾지 못했습니다. [NHN AppGuard 콘솔 가이드](https://docs.nhncloud.com/ko/Security/NHN%20AppGuard/ko/console-guide/)

### Morphe로 호출 명령을 교체한 결과

로컬 시험 번들 `work/revanced/appcompat-locale-kitkat-experiment.1.mpp`은 위 AppCompat 메서드 안에서 플랫폼을 부르는 `invoke-virtual`을 찾아 자체 Kotlin 확장 함수를 부르는 `invoke-static`으로 교체합니다. 확장 함수는 API 19에서 언어·국가·변형을 조합하고 API 21 이상에서 플랫폼 메서드를 사용합니다. [패치와 재현 절차](morphe/README.md) · [호환 함수](morphe/LanguageTags.kt)

| 입력과 실행 조건 | 결과 |
|---|---|
| Google Maven AppCompat 1.7.1 클래스가 들어 있는 대조 앱, 패치 전 | 순정 API 19에서 `Locale.KOREA` 입력으로 `NoSuchMethodError: java.util.Locale.toLanguageTag`를 재현했습니다. |
| 같은 앱, Morphe 패치 적용 후 | 호출 1개를 교체했습니다. 기본 출력(DEX 3개)을 그대로 서명해 설치하면 이 대조 앱은 보조 DEX의 AndroidX 클래스를 찾지 못했습니다. Android SDK D8으로 DEX를 하나로 합쳐 서명한 APK를 설치하자 같은 기기에서 화면과 로그에 모두 `ko-KR`이 표시됐습니다. |
| 밀리 공식 2.14.3.0 원본, 같은 번들과 명령 | Morphe가 80개 클래스를 읽은 뒤 호출자가 없어 교체 0건으로 종료했습니다. CLI 종료 코드는 1이었고 결과 APK가 생성되지 않았습니다. |

대조 앱 패치 전후의 최종 DEX도 SDK의 `dexdump`로 확인했습니다. 원래 호출에 쓰인 레지스터를 유지한 채 AppCompat의 명령이 자체 확장 함수로 연결됐고, 플랫폼 호출은 확장 함수의 API 21 이상 분기에 남았습니다. [대조 앱 빌드 소스](morphe/control/README.md)

### Dexposed로 같은 대조 앱의 언어 호출을 교체한 시험

순정 Android 4.4.2(API 19, ARMv7, Dalvik VM 1.6.0)에서 [대조 앱](morphe/control/README.md)의 같은 액티비티와 AppCompat 1.7.1 클래스로 두 APK를 실행했습니다. 두 번 모두 입력은 `Locale.KOREA`였습니다.

| 대조 앱 | 실행 결과 |
|---|---|
| 원래 APK | `AppCompatDelegateImpl$Api21Impl.toLanguageTag` 3902행에서 `NoSuchMethodError: java.util.Locale.toLanguageTag`로 종료됐습니다. |
| Dexposed 0.1.1을 포함한 시험 APK | 앱 초기화 때 `canDexposed=true`를 기록했습니다. 같은 AndroidX 메서드의 대체 구현에 `ko_KR`가 전달됐고, 액티비티가 시작돼 `ko-KR`을 반환값으로 기록했습니다. |

시험한 메서드는 `Api21Impl.toLanguageTag(Locale)`입니다. 밀리 2.14.3.0의 실제 클래스에서 수행한 후속 시험은 아래에 기록했습니다. KitKat에서 밀리의 로그인 요청까지 확인한 버전은 2.4.0.0입니다. 시험한 Dexposed AAR의 SHA-256은 `ac7e01a50d2963edb5d2b992f437dd0d8989a40fb8bc108cce008f8bc5ee9028`입니다. [Dexposed 프로젝트](https://github.com/alibaba/dexposed)

### 밀리의 실제 클래스에 Dexposed를 적용한 시험

순정 API 19 ARMv7 에뮬레이터에 SQLCipher 시험본 기반 APK 하나를 설치했습니다. 진단 런처에서 AndroidX 내부 클래스의 정의 로더가 컨텍스트 로더의 부모인지 확인하고 `getDeclaredMethod("toLanguageTag", Locale.class)`로 얻은 메서드를 `DexposedBridge.hookMethod`에 전달했습니다. 언어 태그 변환은 [기존 KitKat 대체 구현](morphe/LanguageTags.kt)의 규칙을 사용합니다. [후킹 코드](wrapper/membership/LocaleHook.java)

| 실행 조건 | 관찰 결과 |
|---|---|
| 진단 런처, PID 1252·1400 | 두 프로세스 모두 실제 정의가 첫 번째 `classes.zip`에 있었습니다. `Locale.KOREA` 직접 호출에서 대체 콜백이 한 번 실행되고 `ko-KR`를 반환해 `directVerified=true`가 기록됐습니다. |
| 이어서 원래 SplashActivity 실행 | PID 1252는 앱 로케일 콜백 전에 `Notification.Builder.setLargeIcon`에서 종료됐습니다. PID 1400은 화면 시작 후 SIGSEGV로 종료됐습니다. |
| 원래 런처, JIT 기본값, PID 1618 | 비공개 ContentProvider가 앱 초기화 중 후킹을 등록했습니다. 앱 로케일 콜백 전에 SIGILL로 종료됐고 백트레이스의 첫 프레임은 `dalvik-jit-code-cache`였습니다. |
| 원래 런처, `vmSafeMode=true`, PID 1717 | 직접 호출 코드가 없는 시작 경로에서 `startupInstalled=true`, `app replacement result=en-US`가 기록됐습니다. 이어 발생한 예외는 `LocaleListCompat$Api21Impl.forLanguageTag`가 호출한 `java.util.Locale.forLanguageTag(String)`이었습니다. 스택에 `getConfigurationLocales`와 원래 `SplashActivity.onCreate`가 함께 있었습니다. |
| 상위 메서드 교체, PID 1841 | 앱이 `getConfigurationLocales(Configuration)`를 호출했고 같은 로더의 `LocaleListCompat.create(Locale[])`가 `en_US`에 대한 목록을 반환했습니다. 이어 `AppCompatDelegateImpl.attachToWindow`에서 `ContextCompat$Api21Impl.getDrawable`이 호출한 `Context.getDrawable(int)`가 없어 종료됐습니다. |
| 상위 메서드와 drawable 호환 호출, PID 1947·2073 | PID 1947은 이전 시험본에 업데이트했고, PID 2073은 최종 소스로 재빌드한 APK를 새로 설치했습니다. 두 실행 모두 `Resources.getDrawable(int)`를 사용하는 APK로 원래 `SplashActivity.onCreate` 82행의 `setContentView`까지 진행했고, `ViewCompat$Api21Impl.setOnApplyWindowInsetsListener`에서 `NoClassDefFoundError: ViewCompat$Api21Impl$1`로 종료됐습니다. |

로그인 양식까지 진행한 실행은 없었습니다. 알림의 `setLargeIcon` 오류도 별도 경로에 남아 있습니다. 앱 호출을 확인한 하위 메서드 시험 APK의 SHA-256은 `ecd04d19b1aee353b888fb8818272c5eb0f84bff0faa2623f70efad5dc3b15a3`, 상위 메서드 단독 시험 APK는 `6b4ab8cc85e67b8e8cb670a6a4bbdf8d83dbcd97bcaa7d4a4a5d20e4e46d1047`입니다. PID 2073에서 실행한 최종 APK의 SHA-256은 `89ca48e624b435ff350be4c1fa711d02dbdd271fbe1902622525af70cf9a1064`입니다. 로컬 서명 키에 따라 재빌드한 APK의 해시는 달라집니다. 이번 결과는 순정 API 19에서 실행된 경로를 확인한 것입니다. 빌드 시 R8이 API 분기를 제거했는지는 확인하지 못했습니다.

재현에는 위에서 해시를 확인한 SQLCipher 시험 APK, Morphe JAR, Dexposed 0.1.1 AAR을 사용합니다. 첫 번째 명령은 진단 런처에서 직접 호출을 검사합니다. 두 번째는 원래 런처를 유지하고 앱 프로세스 초기화 중에 후킹을 등록합니다. 세 번째는 상위 메서드에서 로케일 목록을 만들고 API 19의 `Resources.getDrawable(int)`를 사용합니다. 두 시작 경로 시험본은 앱의 `android:vmSafeMode`를 켭니다. 세 모드 모두 API 19 서명 검사를 통과했습니다. SQLCipher 시험본과 ZIP 항목을 대조한 결과, 서명 파일을 제외하고 내용이 바뀐 기존 항목은 매니페스트 하나였습니다. 추가 항목은 `classes2.dex`와 `lib/armeabi-v7a/libdexposed.so` 두 개였습니다. 각 APK의 첫 실행을 비교할 때는 이전 설치가 없는 시험 에뮬레이터를 사용합니다.

```sh
wrapper=revanced/experimental/kitkat2143/wrapper
bash "$wrapper/build.sh" "$input_apk" "$android_jar" "$build_tools" "$morphe_jar" \
    "$work/probe" "$work/probe.apk" --dexposed "$dexposed_aar"
bash "$wrapper/build.sh" "$input_apk" "$android_jar" "$build_tools" "$morphe_jar" \
    "$work/startup" "$work/startup.apk" --dexposed-startup "$dexposed_aar"
bash "$wrapper/build.sh" "$input_apk" "$android_jar" "$build_tools" "$morphe_jar" \
    "$work/upper" "$work/upper.apk" --dexposed-upper "$dexposed_aar"
```

```sh
adb -s "$serial" install "$work/startup.apk"
adb -s "$serial" shell monkey -p kr.co.millie.eink -c android.intent.category.LAUNCHER -v 1
adb -s "$serial" logcat -v threadtime MillieLocaleHook:I MillieDexMember:I ActivityManager:I AndroidRuntime:E '*:S'
```

### KitKat 인셋·알림 복원과 신규 설치 시험

`--dexposed-ui`는 원래 SplashActivity를 런처로 사용하는 `--dexposed-upper` 시험에 다음 호환 처리를 추가합니다.

- API 19에서는 Core 1.13.0의 공개 구현처럼 `ViewCompat.setOnApplyWindowInsetsListener`가 플랫폼 리스너를 등록하지 않고 반환합니다. AppCompat가 만든 decor가 `FitWindowsViewGroup`이면 원래 델리게이트의 `updateStatusGuard(null, rect)`로 상단 인셋을 갱신합니다.
- 실제 `NotificationCompat.Builder.build()`에는 같은 버전의 공개 Core 빌더를 연결했습니다. 빌더 구현 한 클래스에 별도 이름을 주고 원래 AndroidX와 같은 런타임 패키지에서 호출합니다. KitKat 분기가 `IconCompat.getBitmap()`과 `Notification.Builder.setLargeIcon(Bitmap)`을 사용합니다.
- 인셋을 통과한 첫 실행에서는 `SavedStateHandle.<clinit>`이 API 21의 `android.util.Size`를 참조하다 실패했습니다. 같은 버전의 Lifecycle 2.8.1 공개 구현이 가지고 있는 SDK 분기를 사용해 ViewModel 생성 단계로 진행했습니다.

[UI 호환 코드](wrapper/membership/UiCompatProvider.java) · [AndroidX 입력 선택](wrapper/ui_adapters.py) · [Core 1.13.0 AAR](https://dl.google.com/dl/android/maven2/androidx/core/core/1.13.0/core-1.13.0.aar) · [Lifecycle 2.8.1 AAR](https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-viewmodel-savedstate/2.8.1/lifecycle-viewmodel-savedstate-2.8.1.aar)

```sh
bash "$wrapper/build.sh" "$input_apk" "$android_jar" "$build_tools" "$morphe_jar" \
    "$work/ui" "$work/ui.apk" --dexposed-ui "$dexposed_aar" "$core_aar" "$savedstate_aar"
adb -s "$serial" install "$work/ui.apk"
adb -s "$serial" shell monkey -p kr.co.millie.eink -c android.intent.category.LAUNCHER -v 1
adb -s "$serial" logcat -v threadtime MillieUiCompat:I MillieLocaleHook:I AndroidRuntime:E ActivityManager:I '*:S'
```

| 순정 Android 4.4.2 ARMv7 시험 | 관찰 결과 |
|---|---|
| 알림 개별 대조, PID 1517·2181 | 같은 앱 프로세스의 실제 `NotificationCompat.Builder`로 큰 아이콘 없이 한 번, 8×8 비트맵을 주고 한 번 알림을 만들었습니다. 두 호출 모두 제목이 보존됐고 결과의 `largeIcon`은 각각 null과 입력 비트맵이었습니다. PID 2181에서 최종판과 동일한 AndroidX 페이로드로 재검증했고 SavedStateHandle의 문자열 저장·복원도 통과했습니다. 이 대조는 알림 객체 생성을 확인하며 시스템 알림창에 게시하지 않았습니다. |
| ViewModel 예외 관찰, PID 1849 | 원래 런처에서 인셋 리스너가 등록됐습니다. Hilt 팩토리의 첫 실패는 `DefaultNetworkWatcher.watch(NetworkSwitchConnectionReset.kt:80)`의 `NoSuchMethodError: android.content.Context.getSystemService`였습니다. 이후 Lifecycle이 빈 CreationExtras로 재시도해 소유자 키 누락 예외가 마지막에 표시됐습니다. |
| 최종 UI 시험본 신규 설치, PID 2007 | Android 4.4.2 API 19 ARMv7에서 `VM_SAFE_MODE`와 원래 MAIN/LAUNCHER인 `kr.co.millie.eink.SplashActivity`를 확인했습니다. 보조 시험 앱 설치 없이 인셋과 FitWindows 등록을 통과한 뒤 ViewModel 생성에서 종료됐습니다. 로그인 양식 도달 0회, 합성 자격 증명 제출 0회입니다. |

최종 UI 시험 APK의 SHA-256은 `9209de956ad0c2c305dbc3135efbdc4cab4e5158ca8ab2b81213c769322ee3ea`입니다. API 19 서명 검사를 통과했습니다. SQLCipher 기준 APK의 기존 비서명 항목에서 변경된 내용은 매니페스트 하나였습니다. 추가한 파일은 `classes2.dex`, ARMv7 Dexposed 라이브러리, `assets/kitkat-androidx.dex`입니다.

### KitKat 기본 네트워크 감시와 키 저장소

현재 `--dexposed-ui`는 API 19에서 밀리의 `DefaultNetworkWatcher.watch(Context, NetworkSwitchConnectionReset)`도 교체합니다. 위 빌드·설치 명령으로 실행하고 `MillieNetwork` 로그를 확인할 수 있습니다. 원래 런처를 유지한 시험 APK의 SHA-256은 `de2c02f5bd08de6082ba9780e7b2640b094a5e6a97de95619a386fe11a580775`입니다.

- **원래 감시기 동작.** API 24에서 모바일 데이터를 껐다 켜면 기본 네트워크가 연결 → 없음 → 새 연결로 바뀌었고 원래 감시기는 두 전환 모두에서 커넥션 풀 교체를 기록했습니다.
- **KitKat 동작.** 프로세스당 수신기 하나가 `CONNECTIVITY_ACTION`을 받고 `getActiveNetworkInfo()`로 기본 연결을 다시 읽습니다. 연결이 바뀌면 등록된 각 객체의 원래 `renewAll()`을 호출합니다. 독립 API 19 대조 앱에서 리스너 두 개 중 하나를 중복 등록한 뒤 모바일 데이터를 껐다 켰습니다. 두 리스너는 각각 해제와 복구 때 한 번씩 호출됐습니다. KitKat은 네트워크 핸들을 제공하지 않아 중간에 단절이 관찰되지 않고 전송 유형과 추가 정보가 같은 두 연결은 구분할 수 없습니다. [Android 연결 변경 브로드캐스트](https://developer.android.com/reference/android/net/ConnectivityManager#CONNECTIVITY_ACTION)
- **원래 런처.** 순정 Android 4.4.2 ARMv7에 단일 APK를 새로 설치했습니다. `SplashActivity`에서 인셋과 네트워크 감시기 등록을 통과했습니다. 별도 진단 실행에서 Hilt가 재시도하기 전 최초 예외는 `KeyStoreAgent.kt:50`의 `NoClassDefFoundError: android.security.keystore.KeyGenParameterSpec$Builder`였습니다. 로그인 양식 도달과 합성 자격 증명 제출은 모두 0회입니다.
- **키 용도 대조.** API 24 신규 설치에서 원래 `KeyStoreAgent`가 생성한 키의 `KeyInfo`는 RSA 2048비트, 용도 `PURPOSE_DECRYPT`, 암호화 패딩 `PKCS1Padding`, 서명 패딩 없음이었습니다. 순정 API 19의 `KeyPairGeneratorSpec.Builder`에는 허용 용도를 지정하는 옵션이 없습니다. 별도 앱에서 API 19 키 저장소로 생성한 일회용 RSA 2048비트 키는 복호화와 서명 모두 성공했습니다. 따라서 빌더 교체만으로 원래의 복호화 전용 제한을 유지할 수 없습니다. [KitKat 키 생성 옵션](https://developer.android.com/reference/android/security/KeyPairGeneratorSpec.Builder) · [Android Keystore의 키 용도 제한](https://developer.android.com/privacy-and-security/keystore)

**플랫폼 하위 계층 확인.** 시험에 쓴 순정 Android 4.4.2 ARMv7 시스템 이미지의 `/system/lib/hw/keystore.default.so`는 `libsoftkeymaster.so`에 의존합니다. AOSP 4.4.2의 RSA 생성 구조체 `keymaster_rsa_keygen_params_t`가 받는 값은 키 크기와 공개 지수뿐입니다. 앱에서 Java 호출을 JNI로 옮겨도 이 시스템 키 저장소에 복호화 전용 정책을 전달할 수 없습니다. 키 생성 시 지정한 용도를 키 수명 동안 강제하는 기능은 Android 6.0의 Keymaster 1.0부터 제공됩니다. 이 확인은 위 순정 시스템 이미지와 AOSP 인터페이스에 대한 것이며, 제조사 전용 키 저장소는 시험하지 않았습니다. [AOSP 4.4.2 Keymaster 헤더](https://android.googlesource.com/platform/hardware/libhardware/+/refs/tags/android-4.4.2_r1/include/hardware/keymaster.h#72) · [AOSP Keymaster 변경 이력](https://source.android.com/docs/security/features/keystore#history)

### 독립 앱의 API 19 RSA 키 대조

2026-12-09에 순정 Android 4.4.2 ARMv7 에뮬레이터에서 자체 UID를 가진 시험 앱으로 검증했습니다. 시험 앱의 매니페스트에는 권한 요청이 없고 instrumentation 대상은 자기 패키지입니다. `KeyStoreCompat`는 `KeyPairGeneratorSpec`으로 AndroidKeyStore에 RSA 2048비트 키를 생성합니다. 같은 별칭이 있으면 저장소에서 다시 열고 키 종류와 크기를 검사합니다. [키 생성·재사용 구현](keystore/control/KeyStoreCompat.java) · [검증 코드](keystore/control/KeyStoreProbe.java) · [Android 키 생성 API](https://developer.android.com/reference/android/security/KeyPairGeneratorSpec.Builder)

| 시험 | 실측 결과 |
|---|---|
| 생성·왕복 | RSA 모듈러스가 2048비트였고 `RSA/ECB/PKCS1Padding`으로 합성 평문 5바이트를 암호화·복호화했습니다. |
| 프로세스 재시작 | 첫 프로세스(PID 1449)에서 공개키 지문·암호문·PID를 저장했습니다. 강제 종료 후 새 프로세스(PID 1486)가 같은 공개키 지문을 확인하고 이전 암호문에서 원래 평문을 복원했습니다. |
| 개인키 인코딩 | 두 프로세스 모두 AndroidKeyStore 개인키 핸들의 `getEncoded()`가 null을 반환했습니다. 하드웨어 보호 여부는 측정하지 않았습니다. |
| 다른 개인키로 복호화 | 독립 키쌍과 합성 암호문 16개로 검사했습니다. 14회는 예외, 2회는 예외 없이 평문 바이트 0개(null 또는 빈 배열)였고, 원래 평문이 복원된 경우는 0회였습니다. 비어 있지 않은 값을 돌려주면 대조 시험이 실패합니다. |
| 용도 제한 | 같은 시험 키로 만든 `SHA256withRSA` 서명이 검증됐습니다. API 24에서 관찰한 밀리 키는 복호화 전용이므로 이 차이가 실제 적용 판단에 남습니다. |

같은 날 새 순정 API 19 ARMv7 에뮬레이터에서 반복했습니다. 생성(PID 1072)과 재시작 후 복호화(PID 1142)가 모두 통과했습니다. 다른 키로 복호화한 16회는 이번에는 전부 예외였고, 대조 앱은 두 실행 모두에서 원래 평문을 한 번도 복원하지 못했습니다. 두 프로세스에서 개인키 인코딩은 null이었고 서명 검증은 다시 성공했습니다. 두 시험 단계에서 예기치 않은 오류는 없었습니다.

재현하려면 Android SDK 플랫폼 35와 빌드 도구 35.0.0이 설치된 환경에서 `ANDROID_HOME`을 설정하고, `adb`가 PATH에 있는 상태에서 다음을 실행합니다. 스크립트는 지정한 API 19 에뮬레이터의 기존 **대조 앱**을 제거하고 새 대조 앱에서 두 단계를 실행합니다.

```sh
bash revanced/experimental/kitkat2143/keystore/control/run.sh emulator-5576
```

이 시험의 범위는 대조 앱의 키와 합성 데이터입니다. 밀리 키가 보호하는 데이터의 종류는 미확인입니다. API 19용 키 생성을 밀리 APK에 통합하는 작업과 그 APK의 로그인 검증은 보류했습니다.

### API 24 원본의 로그인 전 키 호출

2026-12-09에 Android 7.0/API 24 ARMv7 에뮬레이터에서 공식 2.14.3.0 APK(SHA-256 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`)와 원래 MAIN/LAUNCHER를 사용했습니다. Android의 ART 메서드 추적으로 관리 코드의 진입·복귀, 스레드, 시각을 관찰했습니다. 인수·반환값, 키 별칭·개인키, 폼 값, 통신 본문은 수집하지 않았습니다. 아래 시간은 **각 추적 시작 기준**이며 프로파일링 오버헤드를 포함합니다. [Android 메서드 추적](https://developer.android.com/studio/profile/generate-trace-logs) · [메서드별 집계 코드](keystore/summarize_trace.py)

| 관찰 구간 | 실측 결과 |
|---|---|
| 새 설치의 첫 추적 | 시작 PID 1296이 종료됐고 PID 1363에서 로그인 화면이 표시됐습니다. 첫 파일은 0바이트여서 암호 연산 판정에서 제외했습니다. 또 다른 새 설치(PID 1903)에서 프로세스가 뜬 뒤 추적을 시작했을 때는 로그인 화면 생성만 포착했습니다. 이 파일도 첫 키 생성 판정에서 제외했습니다. |
| 앱 데이터 초기화 후 기동 | 전용 에뮬레이터에서 `pm clear kr.co.millie.eink` 후 프로세스를 정지하고 원래 런처로 시작했습니다. PID 2340에서 54.525초에 키 관리자를 생성했고, 같은 스레드에서 별칭 확인 → 키 사양 빌드 → 54.630초에 AndroidKeyStore의 `generateKeyPair` 1회 → 62.482초에 `getEntry` 순서였습니다. 93.083초에 `LoginActivity.onCreate`에 진입했습니다. 추적 길이 120.73초, 버퍼 초과 없음. |
| 기존 데이터로 재기동 | PID 1574에서 26.934초에 `KeyStoreAgent` 생성자가 호출됐습니다. `containsAlias`와 `getEntry`가 각각 1회였고 키쌍 생성은 0회였습니다. 49.863초에 `LoginActivity.onCreate`에 진입했습니다. 추적 길이 68.95초, 버퍼 초과 없음. |
| 합성 로그인 1회 | PID 1903의 원래 폼에서 독립 UI 관찰기가 임의의 합성 입력을 한 번 제출했습니다. `loginButtonPressed → signInV2 → toLoginRequest`를 확인했고 앱이 자격 증명 거절 안내를 표시했습니다. 해당 UID의 비루프백 TCP 송신은 1,910바이트, 수신은 6,112바이트 증가했습니다. 이 25.73초 구간에서 `KeyStoreAgent` 메서드와 Java `Cipher.init/update/doFinal` 진입은 0회였습니다. HTTP 상태 코드는 측정하지 않았습니다. |

두 기동 추적에서 같은 스레드의 호출 스택은 `SplashActivity.getSplashViewModel → HiltViewModelFactory.create → ViewModelCImpl.getUserInfoUseCase → AppModule.provideKeyStoreAgent → KeyStoreAgent.<init> → Companion.init` 순서였습니다(중간 프레임 생략). **현재 앱은 로그인 전에 키 관리자를 초기화합니다.** PID 2340에서 프로세스 전체의 `Cipher.doFinal` 2회는 7.827초와 9.096초에 발생했습니다. 다른 키 생성 경로에서도 24.512초에 키쌍 생성, 29.540초에 `Signature.sign` 진입을 관찰했습니다. 모두 해당 키 관리자 생성 전이었습니다.

빈 계정 상태에서 로그인 화면을 열고 잘못된 입력을 거절하는 흐름에서 이 키로 앱 데이터를 복호화하는 호출은 확인되지 않았습니다. 성공한 로그인, 저장된 세션 복구, 기기 인증, 도서 열기는 시험하지 않았습니다. 이 결과로 초기화를 건너뛰어도 된다고 판단할 수는 없습니다.

원본은 API 23에서 도입된 키 사양을 사용하며, 키 속성 실측 기기는 API 24였습니다. 원본 키의 `KeyInfo`에는 RSA 2048, PKCS1Padding, 복호화 전용이 기록됐습니다. API 19 독립 키는 같은 크기와 패딩으로 왕복 복호화와 재시작 후 재사용에 성공했지만 같은 키로 서명까지 가능했습니다. `getEncoded() == null`은 해당 호출에서 개인키 인코딩을 얻지 못했다는 관찰입니다. 하드웨어 보호나 두 키의 정책 동등성은 입증하지 않았습니다. 원본의 용도 제한을 보존할 근거가 없어 API 19 대체 구현은 독립 앱에만 두었습니다. [KeyInfo](https://developer.android.com/reference/android/security/keystore/KeyInfo) · [KeyPairGeneratorSpec.Builder](https://developer.android.com/reference/android/security/KeyPairGeneratorSpec.Builder)

재현 시 전용 API 24 에뮬레이터에서 원본 APK를 설치하고 앱이 종료된 상태에서 다음 명령을 실행합니다. 로그인 창이 표시되면 같은 PID에서 추적을 종료합니다. 재기동 대조에서는 앱 데이터를 유지하고 프로세스만 종료합니다. 집계기는 버퍼 초과와 잘린 레코드를 거부하며, 선별한 메서드와 같은 스레드의 상위 호출만 출력합니다.

```sh
adb -s "$serial" shell setprop debug.traceview-buffer-size-mb 128
adb -s "$serial" shell am start --start-profiler /data/local/tmp/startup.trace \
    -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
    -n kr.co.millie.eink/.SplashActivity
# 로그인 창이 표시된 뒤, 시작 때와 PID가 같은지 확인
adb -s "$serial" shell am profile stop kr.co.millie.eink
adb -s "$serial" pull /data/local/tmp/startup.trace "$work/startup.trace"
python3 revanced/experimental/kitkat2143/keystore/summarize_trace.py "$work/startup.trace"
```

### 독립 앱의 키 초기화를 첫 사용까지 지연한 시험

2026-12-09에 같은 독립 앱을 순정 ARMv7 API 19와 API 24에 각각 새로 설치했습니다. 같은 정책으로 한 인스턴스는 시작 시 `prepare()`를 호출하고 다른 인스턴스는 생성자에 별칭만 저장했습니다. 공개키 암호화는 처음 필요할 때 키를 생성할 수 있고, 복호화는 기존 개인키만 엽니다. 매 연산마다 AndroidKeyStore에서 항목을 다시 읽고 RSA 2048비트, 개인키의 정확한 용도 `PURPOSE_DECRYPT`, 암호화 패딩 PKCS1 하나, 서명 패딩 없음을 확인합니다. API 19에서는 시스템이 이 용도 제한을 보장하지 못하므로 키 생성이나 암호기 초기화 전에 `InvalidKeyException`을 반환합니다. [대조 구현](keystore/control/LazyKeyAgent.java) · [키 정책 검사](keystore/control/DecryptOnlyKey.java) · [Android KeyInfo](https://developer.android.com/reference/android/security/keystore/KeyInfo)

| 관찰 | API 19 | API 24 |
|---|---|---|
| 시작 시 초기화 | 정책 검사에서 즉시 실패했고 키를 만들지 않았습니다. | 시작 시 대조 별칭에 키가 생성됐습니다. |
| 지연 초기화 | 생성자가 성공했고 별칭이 없었습니다. 첫 암호화와 복호화 모두 거절했습니다. 별도로 생성한 기존 RSA 키가 있어도 거절했습니다. | 생성 후 별칭이 없었습니다. 빈 저장소에서 복호화를 거절했고 첫 공개키 암호화 때 키가 생겼습니다. 합성 평문 3바이트를 복원했습니다. |
| 실패 처리 | 시스템 정책 검사에서 연산 전에 거절했습니다. | 정책을 만족하는 키로도 패딩이 잘못된 합성 암호문을 거절했습니다. 같은 객체로 키 삭제 후 복호화를 요청하자 재생성 없이 실패했습니다. 같은 별칭에 용도가 더 넓은 구형 RSA 키를 넣자 암호화·복호화 모두 거절했습니다. |

재현 명령은 `bash revanced/experimental/kitkat2143/keystore/control/run.sh SERIAL`입니다. 각 API의 전용 에뮬레이터를 지정합니다. 지연 초기화 결과는 이 대조 앱에서만 확인했습니다. 원본의 로그인 이후 호출은 별도로 [로그인 세션 추적](#2143-로그인-세션의-키-사용)에서 측정했습니다. [검증 코드](keystore/control/LazyKeyProbe.java)

### 2.14.3 실제 앱에서 지연 초기화를 적용할 위치

2026-12-10에 독립 키 대조 결과를 재사용하고 2.14.3 실제 앱의 생성자와 Hilt 팩토리 계약을 확인했습니다. `--dexposed-key-contract`는 원래 UI 호환 프로바이더에 선언 타입 조회와 Hilt 팩토리 예외 관찰을 추가합니다. 예외의 종류와 첫 스택 프레임만 기록하며, 키 관리자·팩토리의 인수와 결과를 바꾸지 않습니다. [진단 소스](wrapper/membership/KeyContractProvider.java)

- **순정 API 19 신규 설치.** 진단 APK(SHA-256 `187c78d4ec8b38052a541162e90195b6288b7ea679615bd51469702fd13183fb`) 하나를 설치하고 원래 런처에서 실행했습니다. PID 1965에서 첫 Hilt 팩토리 예외는 `KeyStoreAgent.kt:50`의 `NoClassDefFoundError`였습니다. 재시도에서 `SavedStateHandleSupport.kt:89`의 소유자 키 예외가 발생했습니다. 로그인 화면 도달과 합성 요청 제출은 모두 0회였습니다.
- **실제 주입 타입.** `AppModule.provideKeyStoreAgent(Context)`의 반환 타입은 `final`인 `kr.co.millie.core.crypto.KeyStoreAgent`이며 구현 인터페이스는 0개였습니다. `UserLocalDataSource`와 `UserRepositoryImpl`의 생성자는 이 구체 타입을 직접 받습니다. 독립 앱의 지연 초기화 객체나 `Provider<KeyStoreAgent>`를 팩토리 반환값에 대입하면 이 타입 계약을 만족하지 못합니다.
- **로그인 전 호출.** 12월 9일에 확보한 공식 API 24 초기화 추적을 다시 집계했습니다. 추적 시작 후 54.525초에 키 관리자 생성자에 진입했고, 62.596초에 로컬 데이터 소스, 62.600초에 저장소의 생성자에 진입했습니다. 79.472초에 `UserRepositoryImpl.getUserData → UserLocalDataSource.getUserInfo`가 실행됐고, 93.083초에 로그인 액티비티가 생성됐습니다. 저장소 전체를 처음 조회할 때 생성하더라도 현재의 생성자 계약에서는 로그인 화면 이전에 키 관리자가 필요합니다. 시간은 프로파일링 오버헤드를 포함합니다.
- **남은 조건.** 실제 키 연산까지 생성을 미루려면 키 관리자 내부 또는 키를 사용하는 두 클래스에서 키 획득 시점을 바꿀 수 있어야 합니다. 이 저장소에는 그 구현 소스가 없습니다. 현재 자료로는 실제 연산마다 원본 용도 제한을 검사하고 정책 실패를 두 호출부에서 어떻게 처리하는지 검증할 수 없어 지연 초기화를 실제 앱에 통합하지 않았습니다. 기존 API 24 합성 거절 경로에서 키 관리자가 호출되지 않았다는 관찰의 범위는 해당 제출 구간입니다.

재현 시 `input_apk`에는 [자체 시험 키로 빌드한 API 19 입력](#자체-시험-키로-2143-진단-apk-빌드)이나 기존 시험 입력(`91ff79db…`)을 지정합니다. 추적 집계에는 기존 API 24 초기화·제출 파일을 각각 사용할 수 있습니다.

```sh
bash "$wrapper/build.sh" "$input_apk" "$android_jar" "$build_tools" "$morphe_jar" \
    work/build-key-contract work/kitkat2143-key-contract.apk --dexposed-key-contract \
    "$dexposed_aar" "$core_aar" "$savedstate_aar"
python3 revanced/experimental/kitkat2143/keystore/summarize_trace.py --key-consumers "$trace"
```

### 2.14.3 키 관리자 내부의 초기화 계약

2026-12-10에 `--dexposed-key-contract`로 빌드한 진단 APK(SHA-256 `64e85c11d9e40be3bf222e6acafac964e802a8d92e97a6b3697e5c2b43140b77`)를 빈 Android 4.4.2 ARMv7 에뮬레이터에 설치하고 원래 런처로 시작했습니다. PID 1220에서 앱이 정의한 두 타입의 선언을 리플렉션으로 조회했습니다. 수집 범위는 선언 타입·수식어·호출 형태이며 필드 값, 키, 연산 인수와 반환 데이터는 읽지 않았습니다. [진단 코드](wrapper/membership/KeyContractProvider.java)

| 실제 선언 | 순정 API 19에서 관찰한 형태 |
|---|---|
| `KeyStoreAgent` 생성자 | 공개 `(Context)` 1개 |
| `KeyStoreAgent` 메서드 | 공개 final `encrypt(String): String`, `decrypt(String): String`. 정적 합성 메서드 2개는 각각 boolean 또는 `KeyStore.Entry`를 받아 void를 반환 |
| `KeyStoreAgent` 필드 | 8개 모두 정적. final 필드는 String 3개, int 2개, Companion 1개. 나머지는 private boolean 1개와 private `KeyStore.Entry` 1개 |
| Companion | private 무인자 생성자 및 공개 `(DefaultConstructorMarker)` 생성자. 공개 final `init(Context): void` 1개. 선언 필드 0개 |

기존 API 24 최초 실행·재시작 추적에서 모두 Companion 초기화 중 상태 갱신 호출, 키 저장소 항목 조회, 항목 전달 호출이 순서대로 나타났습니다. 호출 인수와 반환값을 수집하지 않아 상태 값의 의미, 항목 조회가 실패했을 때의 상태, 동시에 접근하는 호출자가 그 상태를 어떻게 해석하는지는 이 순서만으로 확정할 수 없습니다. API 19에서 이 진단 APK의 첫 Hilt 실패는 다시 `Companion.init(KeyStoreAgent.kt:50)`의 `NoClassDefFoundError`였습니다. 실제 앱의 초기화와 암호 연산 동작은 이 시험에서 변경하지 않았습니다.

#### 독립 앱에서 생성자와 내부 메서드 관찰

순정 API 19 ARMv7에 시험용 Dexposed를 내장한 독립 APK를 새로 설치했습니다. 대조 클래스는 Java로 작성한 final 클래스이며, 인스턴스 필드 없이 `Context` 생성자에서 같은 Companion 객체의 초기화 메서드를 호출합니다. 이 모델의 필수 상태는 애플리케이션 컨텍스트입니다. 키 획득은 기존 정책 검사 코드를 사용하며 연산마다 다시 검사합니다. 원본 앱의 불리언 상태나 저장한 항목의 의미를 이 모델에 가정하지 않았습니다. [대조 클래스](keystore/constructor/FixtureAgent.java) · [관찰 및 판정 코드](keystore/constructor/ConstructorProbe.java)

| 경로 | 관찰 |
|---|---|
| 생성자에서 키 준비 | 생성자와 Companion 내부 메서드가 호출됐습니다. 정책 검사가 던진 동일한 `InvalidKeyException` 객체가 양쪽의 종료 콜백과 호출자까지 전달됐습니다. 필수 컨텍스트는 게시되지 않았습니다. |
| 첫 사용까지 키 준비 지연 | 서로 다른 원래 타입의 객체 2개가 생성됐습니다. 생성자 수신 객체의 동일성과 공유 애플리케이션 컨텍스트를 확인했습니다. 두 생성자 모두 추가 키 검사를 호출하지 않았고 시험 별칭은 없었습니다. |
| 각 인스턴스에서 첫 암호 연산 | 첫 객체의 합성 암호화와 두 번째 객체의 합성 복호화가 각각 정책 검사에 진입해 호출자에게 `InvalidKeyException`을 전달했습니다. 시험 종료 때도 키 별칭은 없었습니다. |

총 생성자 진입 3회, Companion 내부 메서드 진입 3회, 정책 거절 3회로 instrumentation이 통과했습니다. 초기화 시점은 대조 앱의 소스에서 선택했습니다. Dexposed 콜백은 원래 호출의 진입·정상 복귀·예외를 관찰했습니다. 이 결과로 제3자 앱의 생성자 동작을 교체해도 상태가 보존된다고 판단할 수는 없습니다.

```sh
bash revanced/experimental/kitkat2143/keystore/control/run.sh "$api19_serial" \
    --constructors "$dexposed_aar"
```

**실제 APK 적용 판단.** 실제 2.14.3의 상태는 객체 간에 공유됩니다. 두 암호 메서드의 선언은 확인했지만 초기화가 부분적으로 실패했을 때의 상태와 그 실패를 소비자가 처리하는 경로는 검증되지 않았습니다. 따라서 실제 앱 내부 지연 초기화를 적용할 조건은 충족되지 않았습니다. 이 시험에서 지연 초기화를 적용한 밀리 APK의 로그인 화면 진입 및 합성 요청 검증은 수행하지 않았습니다.

### 2.14.3 키 생성 사양과 플랫폼 정책

2026-12-10에 `0419517`을 기준으로 실제 앱의 초기화 흐름을 유지한 채 두 가지를 측정했습니다. API 19에서는 타입을 어느 로더에서 찾을 수 있는지와 기본 공급자가 받는 입력을, API 24에서는 원본이 요청한 설정과 생성된 키의 권한을 확인했습니다.

#### API 19의 클래스 조회와 JCA 입력

순정 Android 4.4.2 ARMv7에 단일 시험 APK를 새로 설치하고 원래 런처로 시작했습니다. `KeyStoreAgent`를 초기화하지 않고 실제 정의 로더를 얻었습니다. PID 1270에서 에이전트의 `DexClassLoader`는 래퍼 `PathClassLoader`의 직접 부모였습니다. [진단 소스](wrapper/platformprobe/PlatformContractProbe.java)

| 조회한 타입 | 에이전트 정의 로더에서 조회 | 래퍼 로더에서 조회 |
|---|---|---|
| 래퍼에만 넣은 표식 `android.security.keystore.VisibilityParameters` | 찾지 못함 | 래퍼가 정의 |
| 플랫폼 `KeyGenParameterSpec` 및 중첩 `Builder` | 둘 다 찾지 못함 | 둘 다 찾지 못함 |
| 플랫폼 `android.security.KeyPairGeneratorSpec` | 부트 로더가 정의 | 부트 로더가 정의 |
| 기존 어댑터 `androidx.core.app.KitKatNotificationBuilder` | 에이전트 로더가 정의 | 같은 에이전트 로더가 정의 |

같은 프로세스에서 RSA 공급자를 `AndroidKeyStore`로 명시했습니다. `initialize()`에 표식 `AlgorithmParameterSpec`을 넘기자 `InvalidAlgorithmParameterException`이 발생했고, 새 생성기에 유효한 `KeyPairGeneratorSpec`을 넘기자 초기화가 성공했습니다. 두 호출 모두 키를 생성하지 않았습니다. 이후 원래 Hilt 경로에서 기록한 첫 원인은 `KeyStoreAgent$Companion.init(KeyStoreAgent.kt:50)`의 `NoClassDefFoundError`였습니다. API 19 시험본 SHA-256은 `662b2a8c9f189a1d408ed881f672f8d8df68d8325209a70816d0ec938a5108a0`입니다.

#### API 24의 명시적 요청과 실제 키

공식 원본 2.14.3의 기존 ART 추적을 다시 분석했습니다. 깨끗한 설치에서 `SplashActivity → Hilt → provideKeyStoreAgent → KeyStoreAgent(Context) → Companion.init`의 같은 스레드 안에서 Builder 생성자, `setAlgorithmParameterSpec`, `setDigests`, `setEncryptionPaddings`, `build`가 각각 한 번 호출됐습니다(PID 2340, 추적 시작 후 54.603~54.605초). 같은 부모 호출 안에서 관찰한 다른 빌더 설정 메서드는 0개였고, 재기동과 합성 로그인 거절 구간에서도 이 에이전트의 빌더 호출은 0회였습니다. 이 추적에는 인수 값이 없습니다.

별도의 빈 API 24 ARMv7 AVD에서는 공식 APK에 진단 런처만 추가한 시험본으로 원래 생성자를 호출했습니다. 호출 전후 키 저장소의 항목 차이가 정확히 하나이며 개인 키 항목인 경우에만 공개 키 속성과 `KeyInfo`를 확인했습니다. 이 시험의 SHA-256은 `cdb19b7b060170e30d23863e0ba39e7516dd1a166506444de136f236079ea710`, PID는 1290입니다. [관찰 코드](wrapper/platformprobe/reference/LaunchActivity.java)

| 관찰 항목 | API 24 결과 |
|---|---|
| 생성 출처 및 RSA 파라미터 | AndroidKeyStore에서 생성, 2048비트, 공개 지수 65537 |
| 개인 키의 허용 용도 | `PURPOSE_DECRYPT`만 허용(2) |
| 패딩·다이제스트 | 암호화 패딩 `PKCS1Padding`, 서명 패딩과 블록 모드 목록은 비어 있음. 다이제스트는 SHA-256과 SHA-512 |
| 키 사용 유효 기간 | 시작, 생성 연산 종료, 소비 연산 종료 시각 모두 미지정 |
| 사용자 인증 | 요구하지 않음. 유효 시간 -1, 하드웨어 사용자 인증·착용 중 연장·생체 등록 변경 시 무효화 모두 false |
| 보안 하드웨어 | 이 AVD에서 `isInsideSecureHardware() == false` |

API 24 빌더의 기본값에는 무작위 암호화 요구와 미지정 attestation challenge가 있습니다. 해당 setter 진입은 원본 에이전트에서 관찰되지 않았습니다. 이 값들은 AOSP 소스에 근거하며 위 표는 생성 후 직접 읽은 속성만 담았습니다. 인증서 자체의 유효 기간은 개인 키 연산의 유효 기간과 별개입니다. [Android 7.0 빌더 소스](https://android.googlesource.com/platform/frameworks/base/+/android-7.0.0_r1/keystore/java/android/security/keystore/KeyGenParameterSpec.java)

**호환성 판단.** 앱 코드에 생성자와 세 setter를 구현해 요청값을 보관하는 것은 가능합니다. 래퍼에만 둔 타입은 이번 로더 구성에서 원래 에이전트에 보이지 않았습니다. 타입 가시성을 해결하더라도 API 19의 `KeyPairGeneratorSpec`으로 표현할 수 있는 RSA 파라미터와 원본 개인 키의 복호화 전용·패딩·다이제스트 제약은 범위가 다릅니다. 이전 API 19 대조에서는 같은 키로 서명까지 성공했습니다. 앱 안의 공급자가 요청을 번역해도 순정 키 저장소에 그 제약을 설정할 인터페이스가 없어 해당 요청을 거절해야 합니다. 이 조건에서 기존 초기화와 정책을 모두 보존하는 실앱 통합은 확인되지 않았습니다. [KitKat 빌더](https://developer.android.com/reference/android/security/KeyPairGeneratorSpec.Builder) · [Android Keymaster 버전별 기능](https://source.android.com/docs/security/features/keystore#history)

기존 거절 요청으로 확인한 범위는 로그인 전 초기화와 실패 응답까지입니다. 아래의 서재 기동 시험은 WebView 복구를 확인했으며, 후속 [로그인 세션 추적](#2143-로그인-세션의-키-사용)에서 키 관리자 호출을 측정했습니다.

**공식 API 24 앱의 서재 기동.** ARMv7 AVD에서 로그인 버튼을 누른 뒤 앱이 두 번 종료됐습니다. 두 크래시 모두 Chromium의 `gpu_info_collector_android.cc(193)`에서 EGL 초기화에 실패했고, 네이티브 스택에 `webview.apk`와 `SIGABRT`가 기록됐습니다. 당시 AVD는 `-gpu off`였고 게스트의 `ro.kernel.qemu.gles` 값은 0이었습니다.

같은 AVD의 앱과 데이터를 유지하고 SDK Tools의 `tools/lib64`를 호스트 라이브러리 경로에 추가한 뒤 `-gpu swiftshader`로 재기동했습니다. 게스트가 보고한 실제 렌더러는 Mesa llvmpipe 기반 Android Emulator OpenGL ES Translator(ES 2.0)였고 `ro.kernel.qemu.gles`는 1이었습니다. 자격 증명을 다시 입력하지 않고 공식 런처에서 `SplashActivity → BookshelfActivity`로 전환했습니다. 밀리 프로세스에서 시스템 WebView가 로드됐고 관찰 구간에 같은 충돌은 0회였습니다. 이 결과는 API 24 공식 앱에 해당합니다.

```sh
python3 revanced/experimental/kitkat2143/keystore/summarize_trace.py --key-policy "$trace" |
    awk -F '\t' '$3 ~ /KeyGenParameterSpec\$Builder\./ && $4 ~ /KeyStoreAgent\$Companion\.init/'
bash revanced/experimental/kitkat2143/wrapper/build.sh "$original2143" "$android_jar" \
    "$build_tools" "$morphe_jar" "$fresh_work_dir" "$reference_apk" --policy-reference
```

API 24 진단판은 빈 시험 AVD에 설치하고 진단 런처를 한 번 실행합니다. `MilliePolicyRef` 태그에는 키 정책만 출력합니다. 로그인 이후 관찰은 별도로 공식 서명 원본에서 진행합니다.

### 2.14.3 로그인 세션의 키 사용

2026-12-10에 순정 API 24 ARMv7 AVD의 공식 서명 APK에서 로그인된 앱을 관찰했습니다. 사용자 ID 복호화는 서재를 여는 과정에서 실제로 실행됐습니다. 앱 데이터와 기존 AndroidKeyStore 항목을 유지하고 표준 ART 메서드 추적으로 같은 스레드의 호출 관계를 확인했습니다. 세 파일 모두 듀얼 클록, 버퍼 초과 없음, 레코드 수 검사를 통과했습니다. 시간은 각 추적 시작 기준이며 프로파일러 부하가 포함됩니다.

| 구간 | 화면 및 추적 범위 | 키 관리자와 암호 연산 |
|---|---|---|
| 사용 중이던 EPUB 화면으로 복귀 | 홈으로 나간 뒤 원래 런처로 기존 태스크를 다시 전경에 표시. PID 1243, 23.96초, 899,699개 레코드. `EPubViewActivity.onResume` 1회 | 에이전트 메서드 0회, 관찰 대상 Java `Cipher` 메서드 0회 |
| 로그인 상태로 프로세스 재기동 | 원래 런처에서 서재까지. PID 1742, 190.07초, 7,649,478개 레코드. `BookshelfActivity.onCreate` 129.18초 | 기존 키 항목 조회 1회, 키쌍 생성 0회. `KeyStoreAgent.decrypt` 1회, `encrypt` 0회 |
| 서재에서 같은 EPUB 다시 열기 | 같은 PID 1742, 127.35초, 3,468,411개 레코드. `EPubViewActivity.onCreate`와 `onResume` 각각 1회 | 에이전트 메서드 0회, 관찰 대상 Java `Cipher` 메서드 0회 |

재기동 추적에서 Hilt가 키 관리자를 생성했고, 55.53초에 Companion 초기화 중 `KeyStore.getEntry`가 호출됐습니다. 이후 79.53초에 `UserRepositoryImpl.decryptUserId → KeyStoreAgent.decrypt`가 직접 이어졌습니다. 이 호출 안에서 79.83초에 `Cipher.init`이 오버로드 사이에 위임했고, 80.83초에 `Cipher.doFinal`에 한 번 진입해 정상 복귀했습니다. 에이전트의 `decrypt`와 저장소의 `decryptUserId`도 각각 정상 복귀했습니다. 같은 추적에 나온 다른 `Cipher.doFinal` 두 건은 에이전트 호출 밖에 있었습니다.

따라서 키 준비를 첫 사용까지 지연해도, 로그인된 앱이 서재에 도달하려면 실제 사용자 ID 복호화를 처리해야 합니다. 위 두 EPUB 구간은 이미 이용 중이던 같은 책에서 관찰한 결과입니다. 최초 다운로드, 다른 콘텐츠, 네이티브 DRM 내부 동작 및 로그인 자격 증명 제출 시점의 키 사용은 이 실험 범위 밖입니다. 기록에는 메서드명·시각·횟수만 사용했습니다. 계정 식별자, 인수·반환값, 별칭, 키, 책 제목과 본문은 수집하지 않았습니다.

```sh
python3 revanced/experimental/kitkat2143/keystore/summarize_trace.py \
    --key-consumers --session "$trace"
```

`--session`은 서재·EPUB 액티비티의 생성과 복귀, 에이전트 암복호화 메서드를 직접 호출한 관리 코드 메서드를 표시합니다. 복귀와 책 열기는 `am profile start`로 동작 직전부터 기록했고, 프로세스 재기동은 원래 런처의 `--start-profiler`를 사용했습니다. `am profile stop` 후 파일 쓰기가 끝난 다음 분석했습니다.

### 2.14.3 실제 키 관리자와 KitKat 로그인 화면

`96cc5ee` 이후에는 별도 RSA 앱을 다시 실행하는 대신 밀리 2.14.3.0의 실제 `KeyStoreAgent` 메서드를 측정했습니다. 아래 세 환경의 계정·앱 데이터·AndroidKeyStore는 각각 독립적입니다.

| 환경 | 관찰한 결과 |
|---|---|
| API 24 공식 서명, 이용 권한이 있는 세션 | 앞 절의 프로세스 재기동에서 사용자 저장소가 서재 생성 전에 ID를 복호화했습니다. 같은 EPUB을 다시 열거나 읽기를 재개한 구간에서는 에이전트 호출이 0회였습니다. 실제 로그인 성공 직후 ID를 기록하는 호출자, 최초 다운로드와 다른 콘텐츠에서의 키 사용은 미확인입니다. |
| API 24 별도 진단 서명, 빈 AVD | 원래 생성자와 암복호화 메서드를 호출했습니다. PID 3700에서 키 항목 1개가 추가됐고 합성 ID와 다른 비어 있지 않은 암호문이 원래 값으로 복호화됐습니다. 그 암호문만 저장하고 프로세스를 재시작했습니다. PID 3891에서 새 항목 0개, 같은 암호문 복호화 성공입니다. 잘못된 1바이트 암호문에는 원본이 입력 문자열을 그대로 반환했습니다. 앞선 진단 실행에서는 키 항목 증가가 없고 암호문이 입력과 달라야 한다는 검사에서 실패했습니다. 그 실행의 초기화 실패 원인은 확인하지 못했습니다. |
| API 19 순정 Android 4.4.2 ARMv7, 신규 설치 | 원래 에이전트와 동일한 정의 로더에 빌더와 요청 타입을 로드했습니다. 원본이 RSA 2048, 공개 지수 F4(65537), 용도 2, SHA-256·SHA-512, PKCS1Padding을 요청했습니다. 순정 AndroidKeyStore는 `initialize`에서 `InvalidAlgorithmParameterException`을 던졌습니다. 해당 별칭은 비어 있었고 원본은 초기화 플래그에 false를 대입한 뒤 정상 복귀했습니다. 이 상태에서 실제 `encrypt`와 `decrypt`가 각각 합성 입력을 그대로 반환했습니다. 키 항목 수도 그대로였습니다. 실제 사용자 ID의 평문 저장 여부는 측정하지 않았습니다. |

API 24의 합성 입력을 처리한 원본 `encrypt`는 키 항목에서 인증서와 공개 키를 얻어 `Cipher.init → doFinal`을 호출하고 Base64로 인코딩했습니다. `decrypt`는 개인 키 핸들을 얻어 Cipher를 초기화한 뒤 Base64 디코딩과 `doFinal`을 호출했습니다. 이 정상 왕복과 재시작 후의 복호화는 잘못된 입력에서도 정상 복귀할 수 있는 원본의 특성을 감안해 **값 일치**까지 검사했습니다. 두 ART 추적은 각각 1,893,888개와 1,333,977개 레코드로 버퍼 초과 없이 검증됐습니다. 로그에는 연산 결과의 일치 여부·메서드명·횟수만 남겼습니다.

**KitKat 키 구현 검토.** 구형 `KeyPairGeneratorSpec`은 RSA 크기와 공개 지수를 받을 수 있고, KitKat 공급자는 지정한 지수를 실제 키 생성기로 전달합니다. 기존 독립 시험 코드에 F4를 명시하고 새 키와 재조회한 키 모두에서 모듈러스 길이와 지수를 검사하도록 했습니다. 이 변경은 컴파일로 검증했습니다. 앞선 독립 시험에서 확인한 AndroidKeyStore 영속성과 PKCS#1 v1.5 암복호화는 재측정하지 않았습니다. 연산에 같은 패딩을 사용하는 것과 OS가 그 키에 다른 패딩·서명·다이제스트를 금지하는 것은 별도 속성입니다. 같은 UID에서 구형 키로 서명이 가능하다는 기존 실측이 있습니다. 사용자 ID 외의 모든 소비자나 더 넓은 키 권한을 허용할 근거는 확인되지 않았습니다. 실앱 진단에서는 요청 전달과 원본의 실패 처리까지만 관찰했습니다. [KitKat RSA 공급자](https://android.googlesource.com/platform/frameworks/base/+/android-4.4.2_r1/keystore/java/android/security/AndroidKeyPairGenerator.java) · [구형 빌더](https://developer.android.com/reference/android/security/KeyPairGeneratorSpec.Builder)

**원래 런처 기동.** API 19에서 각 수정본은 APK 하나로 설치했습니다. 처음에는 키 요청 뒤 KitKat의 `ActionBarOverlayLayout`이 중첩된 content 뷰를 직접 자식처럼 측정하다가 레이아웃 파라미터 캐스트에 실패했습니다. 실제 직접 자식을 측정하게 하자 다음 오류는 `ConnectivityManager.getActiveNetwork()` 누락이었습니다. API 24의 원래 네트워크 판정 메서드에 한정된 대조 입력을 전달해 기본망 없음·전송 유형 없음·VPN만 있으면 false, 셀룰러·Wi-Fi·블루투스·이더넷이면 true를 확인했습니다. KitKat에서는 연결된 기본망의 유형을 읽습니다. 다음으로 Room의 `PRAGMA query_only` 오류가 재현되어 기존 변경 감시 호환 코드를 같은 프로바이더에 등록했습니다. 신규 설치(PID 2642)와 프로세스 재시작(PID 2800)에서 모두 원래 `SplashActivity → LoginActivity`가 표시됐습니다. UI 계층에서 ID·비밀번호·제출 컨트롤도 확인했습니다. [KitKat 레이아웃 소스](https://android.googlesource.com/platform/frameworks/base/+/android-4.4.2_r1/core/java/com/android/internal/widget/ActionBarOverlayLayout.java)

로그인 양식이 표시된 뒤 PID 2800과 3016 모두 Glide의 `DirectResourceLoader.buildLoadData`에서 `Resources.Theme.getResources()` 누락을 기록했고, 앱 프로세스가 자신에게 SIGKILL을 보냈습니다. 별도 시험본에는 Glide의 API 19 분기를 복원했습니다. 컨텍스트의 리소스를 쓰고 기존 테마·리소스 ID·캐시 키와 페처를 보존합니다. 이 APK의 첫 기동(PID 3457)은 125초 관찰 안에 로그인 화면이 확인되지 않았습니다. 재기동(PID 4065)은 같은 훅이 등록되고 로그인 액티비티가 전경에 온 뒤 다시 SIGKILL로 끝났습니다. 이 구간에서 같은 Glide 실행 예외는 기록되지 않았습니다. 모든 이미지가 로딩됐는지와 종료를 요청한 호출자는 미확인입니다. [Glide의 API 21 미만 분기](https://github.com/bumptech/glide/blob/v4.16.0/library/src/main/java/com/bumptech/glide/load/model/DirectResourceLoader.java#L51-L63)

API 19의 합성 로그인 제출은 0건입니다. 거절 응답, 성공한 로그인 이후의 프로세스 재시작·사용자 ID 복호화·서재·도서 열기는 모두 미검증입니다. 폼의 세 컨트롤이 확인된 실행과 별칭 부재 시 암복호화 실패를 확인한 실행을 별도로 기록했습니다.

**재현.** API 19 입력은 검증된 2.14.3 KitKat SQLCipher 기준 APK, API 24 입력은 공식 서명 원본입니다. API 24 진단판은 별도 빈 AVD를 사용합니다. `KeyFailureActivity`는 셸의 `DUMP` 권한을 요구하며 고정된 합성 입력만 사용하는 진단 경로입니다. 실제 계정이나 도서 데이터는 사용하지 않습니다.

```sh
wrapper/build.sh "$kitkat_baseline" "$android_jar" "$build_tools" "$morphe" "$work19" "$out19" \
    --dexposed-key-request "$dexposed_aar" "$core_aar" "$savedstate_aar"
adb -s "$api19" install -t "$out19"
adb -s "$api19" shell am start -n kr.co.millie.eink/.SplashActivity
adb -s "$api19" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.KeyFailureActivity
wrapper/build.sh "$official" "$android_jar" "$build_tools" "$morphe" "$work24" "$out24" --agent-reference
python3 keystore/summarize_trace.py --session --agent-calls "$trace"
```

Glide 적용본 SHA-256은 `f97f5ab5c73bf7d44b041440d4d71297aa2654682ebf8535aafbde68798cbb16`입니다. 서명 항목을 제외하면 KitKat 기준 APK에서 달라진 기존 파일은 매니페스트 하나이고, 추가 파일은 프로바이더 DEX, 어댑터 DEX, ARMv7 Dexposed 라이브러리입니다. API 24 원본 대비 진단판은 매니페스트 변경과 진단 DEX 추가뿐입니다. 두 시험본의 서명을 각각 대상 API에서 검증했습니다. API 24 진단판 SHA-256은 `2b8a47d9f827c536bb972c95931a395648e0fc0a35b9a32e36f3d8113c4989d1`입니다. API 19의 Room 적용본은 `ac6929a8c0e76d003433b38756d5de88076be15be19aaabddbe08f70e943a350`입니다.

### 보조 앱 없이 KitKat 로그인 화면 60초 검증

2026-12-10, 계정이 없는 순정 Android 4.4.2 ARMv7 AVD(GPU off)에 각 APK를 하나씩 신규 설치했다. [검사기](check_login_stability.py)는 원래 런처에서 시작해 동일 PID와 전경 로그인 양식의 연속 표본을 확인한다. 합성 제출을 선택한 경우에만 내장 `uiautomator events`로 거절 안내를 관찰한다. [재현 절차](physical-comparison.md)

| 설치본 | 원래 런처 결과 | 합성 제출 |
|---|---|---|
| 2.14.3 재빌드 진단판 (`471a814f…`) | PID 1271에서 아이디·비밀번호 입력란과 로그인 버튼을 읽었다. 시스템의 로그인 화면 표시 1.750초 뒤 TID 1425가 PID 1271에 신호 9를 보냈고, 0.060초 뒤 시스템이 사망을 기록했다. | 60초 판정 실패, 0건 |
| 2.4 + 지원 번들 0.2.7 (`d71f41f7…`) | 신규 설치에서 PID 1707로 60.2초 유지했다. 시험 데이터를 초기화하고 검사기 전체 절차로 실행한 회차에서는 PID 2544로 62.9초 유지했다. | 각 회차에서 합성 계정을 1회 제출해 앱의 비밀번호 확인 안내 및 앱 UID TCP 송신 +1,248 B·수신 +5,395 B를 확인했다. |

두 회차의 2.4 검증에서 별도 관찰 APK를 설치하지 않았다. 2.14.3의 실제 계정 로그인·세션 복원·서재·독서는 이 시험에서 검증할 수 없었다.

### 2.14.3 로그인 화면 종료 비교

`9afaec0`의 Glide 적용본(SHA-256 `f97f5ab5c73bf7d44b041440d4d71297aa2654682ebf8535aafbde68798cbb16`)과 공식 API 24 원본을 비로그인 전용 ARMv7 AVD에 각각 신규 설치했습니다. 원래 MAIN/LAUNCHER 시작 전부터 읽을 수 있는 logcat 버퍼 전체를 로컬 파일에 연속 수집했습니다. API 19는 main·system·events·radio, API 24는 여기에 crash·kernel이 포함됩니다. 기동 전후 `dmesg`와 `/proc/meminfo`도 수집했습니다. 아래 시간 차이는 같은 기기의 같은 PID에 속한 이벤트 기준입니다. 원시 로그는 로컬 시험 디렉터리에만 보관했습니다.

| 빈 AVD, 앱 PID | 원래 런처에서 확인한 순서 |
|---|---|
| API 19, 이전과 같은 GPU off, Glide 적용본, 1338 | NCG가 가상 머신 감지 예외를 출력했습니다. 원래 로그인 폼의 세 컨트롤을 확인했습니다. 시스템의 `Displayed LoginActivity`에서 1.050초 뒤 앱의 백그라운드 스레드(TID 1465)가 자기 PID에 SIGKILL을 보냈습니다. |
| API 19, GPU swiftshader, 같은 APK, 1315 | NCG 메시지 이후 메인 스레드에서 `AppCompatImageHelper.hasOverlappingRendering → NoClassDefFoundError: RippleDrawable`가 발생했습니다. 시스템의 `FATAL EXCEPTION: main`과 `am_crash`가 일치합니다. 2.710초 뒤 다른 앱 스레드에서 자기 PID에 SIGKILL을 보냈습니다. |
| API 19, GPU swiftshader, AppCompat 수정본, 1734 | 같은 서명으로 다시 빌드해 신규 설치했습니다. RippleDrawable 크래시가 사라졌고 시스템이 원래 로그인 화면을 표시했습니다. NCG 가상 머신 감지 메시지로부터 7.410초, 로그인 표시로부터 1.880초 뒤 TID 1855에서 자기 PID에 SIGKILL을 보냈습니다. |
| API 24, GPU swiftshader, 공식 서명 원본, 1449 | NCG SDK 초기화 기록이 있었고 위 가상 머신 감지 메시지는 관찰되지 않았습니다. 같은 프로세스의 로그인 폼을 60초 이상 관찰한 뒤 합성 요청을 1회 제출했습니다. 앱의 비밀번호 확인 토스트와 앱 UID의 TCP 송신 6,533바이트·수신 6,548바이트 증가를 확인했습니다. |

2.14.3.0에 포함된 AppCompat 1.7.1 소스는 API 21 미만에서 이미지 헬퍼의 `hasOverlappingRendering()`이 true를 반환합니다. KitKat 실험판에서 이 분기를 복원했습니다. 상위 ImageView가 수행하는 superclass 판정은 원래대로 실행됩니다. 이 변경만 적용한 시험 APK의 SHA-256은 `3eff3df3c84988517b75e8e41a1868209100a8da974a825c9c2c23739a2cc79e`입니다. [AndroidX 1.7.1 소스 JAR](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.7.1/appcompat-1.7.1-sources.jar)

GPU off 실행과 AppCompat 수정 실행은 모두 로그인 표시 후 종료됐습니다. 해당 PID의 미처리 Java 예외, `am_crash`, ANR, 네이티브 크래시 신호 또는 커널 저메모리 종료 기록은 발견되지 않았습니다. 두 실행의 종료 후 MemFree는 각각 296,724와 298,052 KiB였습니다. 백그라운드 스레드에서 SIGKILL을 보낸 사실과, 그 전에 NCG가 가상 머신을 감지했다는 사실은 각각 확인했습니다. 감지 예외를 받은 코드가 종료를 요청했다는 직접적인 호출 관계는 로그에 없습니다. API와 앱 서명도 달라 두 플랫폼의 차이를 하나의 원인으로 돌릴 수 없습니다. KitKat에서는 로그인 양식 유지 기준을 충족하지 못해 합성 제출 0건입니다.

### API 24 공식 원본과 재서명판의 일반 기동

`489d1b1` 후속 시험에서 같은 순정 API 24 ARMv7 AVD·swiftshader·네트워크에서 2.14.3.0 세 파일을 비교했습니다. 모두 계정이 없는 앱 데이터로 시작했습니다. 기존 진단판은 앱 데이터를 지웠고, 나머지 두 파일은 이전 설치를 제거하고 새로 설치했습니다. 진단판의 홈 아이콘은 진단 액티비티에 연결되어 있어 세 경우 모두 `am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n kr.co.millie.eink/.SplashActivity`로 원래 기동 경로를 선택했습니다. 진단 액티비티는 실행하지 않았습니다.

| 설치 APK | 기동 결과 | 시작 PID의 NCG 가상 머신 감지 메시지 / 자기 SIGKILL |
|---|---|---|
| 진단용 재서명판, SHA-256 `f5a2f1d8f145d79592c61e1da309cddf66d5424976d543a850fcb68166a654d0` | PID 997. 로그인 액티비티 생성 후 같은 프로세스 TID 1068이 자기 PID로 신호를 보냈습니다. 안정된 폼은 관찰되지 않았습니다. | 0 / 1 |
| 서명 단독 대조, SHA-256 `023d7768bfa4762280244994d873db566ba1002db914d9e0177e260d50ec3556` | PID 1521이 자기 SIGKILL로 끝난 뒤 PID 1666으로 바뀌었습니다. 뒤이어 수집된 시스템 버퍼에서 두 번째 프로세스도 로그인 액티비티 생성 후 자기 SIGKILL로 끝났습니다. | 0 / 1 |
| 공식 원본, SHA-256 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6` | PID 1857. 원래 로그인 폼의 세 컨트롤과 같은 전경 PID를 60초 이상 확인했습니다. 기존 공식 원본 거절 시험 결과는 앞 절에 있습니다. | 0 / 0 |

세 시작 PID에서 NCG SDK 초기화 로그가 있었습니다. 서명 단독 APK는 원본과 매니페스트·DEX·네이티브 라이브러리를 포함한 모든 비서명 ZIP 항목의 이름과 내용이 같았습니다. 두 재서명판의 인증서 SHA-256은 `17e48972ea37da88e01b787ee44b2c16f9393cafa0d3a240a9896fe0f8fc56da`, 공식 인증서는 `b90307648414c39046db571ac9ec24c6187c9e2fc0128685051bbbc2bbde2f21`입니다. 진단판은 원본 대비 매니페스트가 다르고 진단 DEX가 추가됩니다.

이 API 24 환경에서는 진단 코드 추가 없이 재서명만으로 종료 현상이 재현됐습니다. 관찰한 가상 머신 감지 메시지가 없어도 자기 SIGKILL이 발생했습니다. API 19에서 앞서 관찰한 NCG 메시지가 종료를 직접 요청했는지, 어떤 보호 구성요소가 신호를 보냈는지는 이 비교로 확정할 수 없습니다. 제조사 펌웨어에서는 같은 기기에서 신규 설치와 프로세스 재시작을 짝지어 비교합니다. [2.4와 2.14.3 실기기 시험 절차 및 기록표](physical-comparison.md)

### 2.14.3 사용자 ID 저장 경계

**공식 앱의 읽기 경로.** 기존 API 24 공식 서명 앱의 비로그인 기동 추적(4,944,364개 레코드)을 `--user-storage`로 다시 분석했습니다. `UserRepositoryImpl.getUserData → UserLocalDataSource.getUserInfo → UserStorage.getUserInfoSuspend → UserInfoDao_Impl.getUserInfoSuspend`가 이어졌습니다. DAO의 조회 람다가 실행된 스레드에서 Room의 SQL 준비와 플랫폼 `android.database.sqlite.SQLiteConnection.executeForCursorWindow`도 확인했습니다. 앞선 로그인 세션에서는 저장소의 `decryptUserId`가 원래 키 관리자에 복호화를 요청했습니다.

**쓰기 경로에서 확인한 범위.** 별도 API 24 진단판에서 `UserRepositoryImpl.saveUserData(UserInfoDto, Continuation)`, `UserLocalDataSource.saveUserInfo(UserInfoDto, Continuation)`, `UserStorage.saveUserInfo(UserInfoEntity, Continuation)`, DAO의 `insert`와 `insertSuspend` 선언을 확인했습니다. 기존 합성 로그인 거절 추적(1,030,367개 레코드)에는 로그인 호출이 있고 이 쓰기 메서드와 에이전트 암복호화 호출은 0회였습니다. 메서드 선언만으로 성공한 로그인에서의 호출 순서나 암호화 실패 시 상위 코드의 쓰기 차단 여부까지 확정할 수 없습니다.

**실제 에이전트와 DAO로 수행한 합성 시험.** 빈 시험 AVD에서 앱에 포함된 `UserInfoDatabase`를 고정된 별도 DB 이름으로 열었습니다. 일반 계정 저장소와 분리된 이 DB에 원래 에이전트가 반환한 값을 넣은 합성 엔티티 한 건을 원래 DAO로 저장했습니다. 앱을 강제 종료하고 같은 진단 액티비티에서 DAO로 다시 읽었습니다. API 19에서는 순정 공급자가 요청을 거절하고 해당 별칭에 키가 없다는 기존 관찰 조건을 충족해야 실행됩니다. 비밀번호, 계정 토큰, 도서 데이터는 입력하지 않았습니다.

| 동작 | API 24 원래 에이전트 | API 19 키 초기화 실패 |
|---|---|---|
| 신규 DB에 기록 후 DAO 조회 | PID 2364. 합성 ID와 다른 암호문을 저장하고 원래 ID로 복호화 | PID 2086. 암호화의 반환값이 합성 ID와 같았고 DAO에서 동일한 원문을 읽음 |
| 프로세스 재시작 후 DAO 조회 | PID 2498. 기존 행의 암호문이 같은 합성 ID로 복호화됨 | PID 2235. 기존 행에서 같은 합성 ID를 읽음. 유효한 키로 복호화된 사례는 0건 |

파일 검사 기능만 추가한 같은 서명의 진단판으로 기존 시험 DB를 다시 열고 닫은 뒤, 고정 합성 ID의 ASCII 바이트열을 해당 DB와 존재하는 WAL에서만 검색했습니다. **API 19(PID 2460)에서는 DB 본파일에 합성 ID 원문 바이트가 있었습니다.** API 24(PID 2640)에서는 기존 암호문이 다시 복호화됐고 DB 본파일에 해당 바이트열은 없었습니다. 두 경우 모두 닫은 뒤 WAL 파일이 없었습니다. 파일 검사 APK SHA-256은 API 19 `0c1be4d83e2461ba108b672e6198fdc07a15fe64a35235a67fb103ba59271a28`, API 24 `f5a2f1d8f145d79592c61e1da309cddf66d5424976d543a850fcb68166a654d0`입니다.

따라서 키 관리자와 DAO 자체는 키 생성 실패 시 사용자 ID가 평문으로 보존되는 것을 막지 못합니다. 이 시험에서는 원래 DTO 저장 메서드를 호출하는 실제 계정 로그인 경로를 실행하지 않았습니다. 정상 로그인 성공 시 상위 저장 코드가 실패 반환값을 검사하는지는 미확인입니다. 실계정 ID를 읽거나 저장한 관찰로 해석해서는 안 됩니다.

원본의 RSA 2048/F4 개인 키는 복호화 전용이며 허용 패딩은 PKCS1Padding, 다이제스트는 SHA-256·SHA-512입니다. 구형 사양으로 만든 키에 같은 UID가 서명할 수 있다는 기존 결과를 유지합니다. 키의 직접 소비자로 확인한 코드는 사용자 저장소의 ID 복호화 메서드입니다. Room DAO에서는 사용자 레코드의 저장·조회를 확인했습니다. 기존의 같은 EPUB 재열기·복귀에서 에이전트 호출 0회였고, 최초 다운로드·다른 콘텐츠·네이티브 DRM의 키 소비 여부는 여전히 미확인입니다. NCG의 기동 중 예외와 사용자 ID용 키 사이의 호출 증거도 발견하지 못했습니다.

진단은 앞 절의 빌드 모드와 전용 빈 AVD를 사용합니다. 각 기기에서 첫 실행 후 `adb -s "$serial" logcat -d -s MillieIdStorage:I`로 `reopen=false`와 파일 검사 완료를 확인한 뒤 강제 종료합니다. 같은 데이터로 재시작해 결과를 비교합니다. `reopen=true`인 경우에만 영속성 결과로 집계합니다.

```sh
# API 19 / --dexposed-key-request
adb -s "$api19" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.KeyFailureActivity --ez syntheticStorage true
adb -s "$api19" shell am force-stop kr.co.millie.eink
adb -s "$api19" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.KeyFailureActivity --ez syntheticStorage true

# API 24 / --agent-reference
adb -s "$api24" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.LaunchActivity --ez syntheticStorage true
adb -s "$api24" shell am force-stop kr.co.millie.eink
adb -s "$api24" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.LaunchActivity --ez syntheticStorage true
python3 keystore/summarize_trace.py --user-storage --session "$trace"
```

쓰기·재조회에 사용한 APK SHA-256은 API 19 `db6e465952ed59685a19d64328d49e2492cb3d80b535d1f939e655b5ec0b2500`, API 24 `d45279fe8bb5b03872b83145e8d7cb98391b139057cda4ae2a0287550865b4f8`입니다.

### API 19 사용자 ID 암호화 저장 후보

`489d1b1`에서 실제 키 관리자의 실패 반환값을 DAO에 전달하면 합성 ID가 DB에 평문으로 남았습니다. 이번에는 같은 2.14.3.0 시험 APK의 셸 전용 `KeyFailureActivity`에서 고정된 합성 ID와 전용 별칭을 사용했습니다. 순정 Android 4.4.2 ARMv7에서 실제 에이전트의 `encrypt`가 입력을 그대로 반환하는 것을 확인한 뒤 후보가 암호화하고, RSA 왕복이 일치한 경우에만 원래 `UserInfoDao.insert`를 호출했습니다. 재시작 때에는 실제 에이전트의 `decrypt`도 호출해 암호문이 그대로 돌아오는 것을 확인하고, 후보가 기존 키로 복호화한 값과 합성 ID를 비교했습니다. 실제 앱의 키 별칭, 에이전트의 내부 상태, 일반 로그인 저장 코드는 건드리지 않았습니다.

| 시험 | 순정 API 19에서 관찰한 결과 |
|---|---|
| 생성과 저장 | 구형 `KeyPairGeneratorSpec`으로 AndroidKeyStore에 RSA 2048/F4 키를 만들고 공개키 크기와 지수를 확인했습니다. `RSA/ECB/PKCS1Padding`으로 만든 256바이트 암호문만 Base64로 DAO에 전달했습니다. |
| 프로세스 재시작 | WAL·롤백 저널 모드 모두 기존 행의 암호문을 기존 키로 복호화해 합성 ID와 일치했습니다. 읽기 경로에는 키 생성 호출이 없습니다. |
| 디스크 원문 검사 | 각 전용 DB의 쓰기 트랜잭션 안, 커밋 직후 연결이 열린 상태, 연결을 닫은 뒤에 본파일·WAL·롤백 저널을 확인했습니다. 존재하는 파일 전체에서 UTF-8·UTF-16LE·UTF-16BE로 인코딩한 합성 ID를 검색했습니다. 세 인코딩 모두 검출 0건이었습니다. WAL 모드에서는 커밋 후 45,352바이트 WAL, TRUNCATE 모드에서는 트랜잭션 중 8,720바이트 저널을 실제로 검사했습니다. 닫은 뒤 본파일은 각각 24,576바이트였습니다. 이 결과는 검사한 두 DB와 시점에 해당합니다. |
| 키 생성 실패 | 빈 DB에서 초기화하지 않은 실제 AndroidKeyStore 생성기의 `generateKeyPair()` 호출을 주입했습니다. 공급자는 `IllegalStateException`을 던졌고 저장 함수는 DAO 삽입에 도달하지 않았습니다. 행과 후보 별칭 모두 없음을 확인했습니다. |
| 잘못된 암호문 | 별도 손상 시험 DB의 DAO에 PKCS#1 패딩이 잘못된 256바이트 블록을 저장했습니다. 다시 읽어 복호화하자 `BadPaddingException`이 발생했고 기존 암호문은 그대로였습니다. 이 시험은 패딩 거절을 검증합니다. 정상 형식 암호문의 출처나 무결성을 인증하는 기능은 별도입니다. |
| 키 유실 | 정상 행을 저장한 상태에서 시험 키만 삭제했습니다. 재조회가 `InvalidKeyException`으로 실패했고 키 재생성, 평문 반환, 기존 암호문 변경은 모두 없었습니다. |

원본 API 23+ 사양은 개인 키를 복호화 전용으로 제한하고 허용 암호화 패딩과 다이제스트를 지정합니다. 이 후보는 앱 호출에서 PKCS1Padding을 선택합니다. KitKat의 구형 플랫폼 사양에는 원본의 복호화 전용·패딩·SHA-256/512 제한을 같은 수준으로 강제할 인터페이스가 없습니다. 같은 UID의 코드가 구형 키로 서명할 수 있다는 기존 대조 결과를 재사용했습니다. 이번에 확인한 범위는 시험 별칭과 별도 DAO를 통한 기능적 호환성입니다. 실제 계정의 로그인·세션·DRM 경로에 후보를 적용하는 근거로 사용하지 않았습니다.

최종 시험 APK SHA-256은 `eb57a943ef48d1278eb5414712878cbcffd83aeb4d5224f0a6be931c2ae5b3b5`입니다. 생성(PID 1637), 재시작 후 복원(PID 1802), 실패 시험(PID 1929)이 각각 완료됐습니다.

**재현.** 앞의 `--dexposed-key-request` 모드로 빌드해 빈 API 19 시험 AVD에 `adb install -t`로 설치합니다. 아래 명령을 `phase=create`, `phase=reopen`, `phase=failures` 순서로 실행합니다. 각 단계마다 `MillieIdCandidate` 태그에서 해당 단계의 `passed`와 PID를 확인한 뒤 다음 단계로 넘어갑니다. 마지막 단계는 고정된 시험 별칭 두 개를 삭제하므로 신규 설치부터 한 세트입니다.

```sh
adb -s "$serial" shell am force-stop kr.co.millie.eink
adb -s "$serial" shell am start -n kr.co.millie.eink/me.hegelty.kitkatwrapper.KeyFailureActivity --es candidate "$phase"
adb -s "$serial" logcat -v threadtime -s MillieIdCandidate:I
```

### 같은 호환 모듈로 2.6부터 2.14.3까지 비교

2026-12-09에 확보한 공식 배포 파일 10개를 순정 Android 4.4.2 ARMv7 에뮬레이터 두 대에 나눠 시험했습니다. 버전마다 기존 설치를 제거한 뒤 시험 APK 하나를 설치하고 MAIN/LAUNCHER로 시작했습니다. 10개 모두 원래 `SplashActivity`에서 시작했고 첫 기동 중 프로세스가 종료됐습니다. 로그인 액티비티 시작 0/10, 합성 자격 증명 제출 0회입니다. 2.9 배포 파일은 내부 버전이 2.8이고 코드도 220이지만 원본 해시가 달라 별도로 시험했습니다. 2.11.0.0과 2.14.1.0은 공식 주소를 다시 조회했을 때 HTTP 403이었습니다. [버전별 입력·시험 APK 해시와 결과](kitkat-startup-matrix.csv)

기준은 위의 2.14.3 네트워크 시험본입니다. 다른 아홉 APK에도 동일한 `classes2.dex`(SHA-256 `efb206b96c091c2271614f9ec4739d1741b58d03cc0251148031fdc210a86f0f`), AndroidX 어댑터 DEX와 ARMv7 Dexposed 라이브러리를 넣고 내용을 바이트 단위로 대조했습니다. 모든 시험본의 최소 API는 19이고 동일한 시작 프로바이더와 VM 안전 모드를 적용했습니다. 이전 기동 시험과 같이 ARMv7 SQLCipher 원본 해시가 일치한 파일에만 재빌드 라이브러리를 적용했습니다. 각 시험본은 API 19 서명 검사를 통과했습니다.

| 공식 배포 파일 | 같은 모듈로 관찰한 실행 지점 | 종료 원인 |
|---|---|---|
| 2.6, 2.7, 2.8, 2.9 | 내장 AppCompat 1.4.1에 `getConfigurationLocales(Configuration)`가 없어 프로바이더가 drawable 훅 등록 전에 반환했습니다. | 네 버전 모두 시작 배경 로딩 중 `ContextCompat$Api21Impl.getDrawable`에서 API 21의 `Context.getDrawable`을 호출했습니다. |
| 2.10, 2.12, 2.13 | 로케일 훅이 호출됐습니다. 앱에 `DefaultNetworkWatcher`가 없어 마지막 훅 등록은 실패했습니다. 앞서 설치된 훅은 남아 있었고 2.12에서는 FitWindows 콜백 등록도 관찰했습니다. | 세 버전 모두 사용자 정보 DB를 열 때 Room의 변경 감시 초기화 스레드에서 SQLite 오류 25가 발생했습니다. |
| 2.14.0, 2.14.2, 2.14.3 | 세 버전 모두 로케일 처리, FitWindows 등록, 기본 네트워크 감시기 등록을 통과했습니다. | Hilt 재시도의 마지막 오류는 SavedState 소유자 키 누락이었습니다. 2.14.0과 2.14.2의 별도 관찰 실행 및 앞선 2.14.3 진단에서 최초 실패는 모두 `KeyStoreAgent.kt:50`의 API 23 빌더 누락이었습니다. |

**Room 오류의 독립 대조.** 세 APK에 기록된 Room 버전은 2.7.2입니다. 모두 `TriggerBasedInvalidationTracker.configureConnection` 205행에서 첫 열을 읽다가 종료됐습니다. 해당 소스는 `PRAGMA query_only`를 실행하고 첫 행이 있는지 확인하지 않은 채 `getBoolean(0)`을 호출합니다. 앱 DB와 별개인 빈 메모리 DB에서 같은 쿼리를 실행했습니다. KitKat의 SQLite 3.7.11에서는 Android Cursor가 열 0개, 첫 행 없음이었고, API 24의 SQLite 3.9.2에서는 열 1개, 첫 행의 값 0이었습니다. 이 비교는 Room 단계에서 발생한 예외를 설명합니다. 이전 시험에서 Room 이후 단계는 관찰되지 않았습니다. 후속 신규 설치 결과는 아래에 기록했습니다. [Google Maven의 Room 2.7.2 소스](https://dl.google.com/dl/android/maven2/androidx/room/room-runtime/2.7.2/room-runtime-2.7.2-sources.jar)

**2.14.3 키의 용도.** 시작 화면 ViewModel에서 `GetUserInfoUseCase`의 의존성을 구성할 때 `AppModule.provideKeyStoreAgent`가 호출됐습니다. API 24에서 선언 타입을 대조해도 이 모듈에서 직접 확인한 것은 키 관리자를 제공하는 메서드였습니다. 실제 복호화 호출과 그 입력은 관찰하지 않았습니다. 따라서 사용자 정보 조회 경로가 키 관리자를 필요로 한다는 점까지 확인했으며, 로컬 설정·자격 증명·기기 인증·도서 DRM 중 어떤 데이터를 이 키로 처리하는지는 미확정입니다.

작업 공간의 Java·Kotlin 소스와 로컬 Git 이력, GitHub 기본 브랜치 코드 검색에서 2.12·2.13의 `kr.co.millie.eink.common`과 2.14.3의 `kr.co.millie.core.crypto`에 속한 키 관리자를 조사했습니다. 이 범위에서 복호화를 호출하는 밀리 소스는 찾지 못했습니다. 키의 용도를 판단하려면 호출부에서 암호문을 어디서 읽고 복호화 결과를 어디에 전달하는지 확인해야 합니다.

### AppCompat 1.4.1의 2.6~2.9 신규 설치

2026-12-10에 공식 배포 파일 네 개에 `--dexposed-legacy`를 적용해 각각 순정 Android 4.4.2 ARMv7에 단독 신규 설치했습니다. 원래 MAIN/LAUNCHER인 `SplashActivity`에서 drawable, ViewCompat 인셋, AppCompat decor 인셋 훅을 각각 등록했습니다. 네 프로세스 모두 ViewCompat의 API 19 분기를 실행했고 AppCompat 창에 FitWindows 콜백을 등록했습니다.

네 버전의 다음 첫 종료 원인은 `UserViewModel$Companion$Factory$1.create(UserViewModel.kt:217) → KeyStoreAgent.<init> → KeyStoreAgent$Companion.init(KeyStoreAgent.kt:50)` 경로의 `NoClassDefFoundError: android.security.keystore.KeyGenParameterSpec$Builder`였습니다. 원래 로그인 화면 도달 및 합성 요청 제출은 모두 0회였습니다.

| 공식 파일 버전 | 앱 PID | 설치한 단일 APK SHA-256 |
|---|---:|---|
| 2.6.0.0 | 1256 | `b345fdac4806dcfd9d32eba117cc8170c66b0a5e9f27ef5def143184fb8c9791` |
| 2.7.0.0 | 1551 | `2cf0c01daaf605775c4cd5f852ad2037400e3babeb770135d0063fb1adcc70f7` |
| 2.8.0.0 | 1268 | `ab18499e111d9cbc002185765c518ddde081c048eb5b43c4274a9d7fc04ebeb7` |
| 2.9.0.0 | 1571 | `26f24a13633c49579cd80a4a4e5b44d080230718d775cef1fb15e235dea7ce4e` |

별도 2.6 진단 실행(PID 1842, APK SHA-256 `84f4f887b7bd3a1fd3bb8a3846a6c29078ce53d4eb7e41403b7dfaa5499424a3`)에서는 같은 등록 함수로 신형 로케일 메서드와 네트워크 감시기를 먼저 조회했습니다. 각각 `NoSuchMethodException`과 `ClassNotFoundException`이 발생한 뒤에도 세 UI 훅이 모두 설치됐고 FitWindows 콜백 등록까지 실행됐습니다.

2.9 배포 파일의 내부 버전은 2.8.0.0입니다. 빌더는 공식 입력 파일의 해시로 둘을 구분합니다. 2.8·2.9에는 이전 대조와 동일한 API 19 SQLCipher를 사용했습니다. 2.6·2.7은 원본 SQLCipher를 사용했습니다. 이 프로필은 내장 AndroidX Core 1.8.0과 AppCompat 1.4.1의 클래스에 등록하며 별도의 AndroidX 어댑터 DEX를 넣지 않습니다.

```sh
for version in 2.6.0.0 2.7.0.0 2.8.0.0 2.9.0.0; do
    sql=()
    case "$version" in 2.8.0.0|2.9.0.0) sql+=("$sqlcipher_so");; esac
    bash "$wrapper/build.sh" "$originals/millie-app-$version.apk" \
        "$android_jar" "$build_tools" "$morphe_jar" "work/build-$version" \
        "work/kitkat-legacy-$version.apk" --dexposed-legacy "$dexposed_aar" "${sql[@]}"
done
```

### 2.10·2.12·2.13의 Room 수정 후 신규 설치

`--dexposed-room`은 공식 2.10.0.0·2.12.0.0·2.13.0.0 APK에 적용하는 실험 모드입니다. API 19에서 Room 2.7.2의 `TriggerBasedInvalidationTracker.configureConnection`에 전달된 SupportSQLite 연결만 다룹니다. 해당 DB에서 `PRAGMA query_only`가 열을 반환하면 Room의 원래 처리를 사용합니다. 열이 없으면 이 메서드가 준비하는 해당 조회에 한해 `SupportSQLiteDatabase.isReadOnly()`의 값을 한 행으로 돌려줍니다. 이후 임시 테이블과 변경 감시 초기화는 원래 Room 코드가 수행합니다. [구현](wrapper/membership/RoomCompatProvider.java)

2026-12-09에 순정 Android 4.4.2 ARMv7 에뮬레이터 세 대에서 각각 기존 패키지가 없는 것을 확인한 뒤 버전별 APK 하나를 설치하고 MAIN/LAUNCHER로 시작했습니다.

| 버전 | 원래 SplashActivity에서 Room 이후의 결과 | 시험 APK SHA-256 |
|---|---|---|
| 2.10.0.0 | 쓰기 연결 초기화 성공. 원본 SQLCipher가 `sigfillset`을 찾지 못해 `UnsatisfiedLinkError`로 종료됐습니다. 키 저장소 도달은 미확인입니다. | `c97c657c16f5420372521d4bd69a8644efc624a48a7303252aa76279934ad5c1` |
| 2.12.0.0 | 쓰기 연결 초기화 성공. Hilt의 첫 실패는 `KeyStoreAgent.kt:50`의 `NoClassDefFoundError: android.security.keystore.KeyGenParameterSpec$Builder`였습니다. | `c7e0498c0e2e487d359b00bb057319cf68c40429882fd59f887ad06973404874` |
| 2.13.0.0 | 쓰기 연결 초기화 성공. 2.12와 같은 키 생성 빌더 누락을 같은 행에서 확인했습니다. | `96f27acbb0de278effad0858651f45d5be9ad2811e22d6c324b6ec61d36b17b9` |

2.12·2.13의 최종 예외에는 Hilt 재시도 중의 `SAVED_STATE_REGISTRY_OWNER_KEY` 누락이 표시됐습니다. 각 버전에 대해 팩토리가 던진 예외를 기록하는 별도 진단 실행에서 위 첫 실패를 구분했습니다. 2.10의 별도 대조에서는 시험 DB를 `OPEN_READONLY`로 다시 열어 같은 Room 감시기에 전달했습니다. 읽기 전용 분기가 반환됐고 임시 테이블은 0개였습니다. 세 버전의 원래 런처 시험에서 로그인 화면 도달은 0/3, 합성 자격 증명 제출은 0회입니다.

빌드에는 앞 절의 SDK·Morphe·Dexposed 및 두 AndroidX AAR을 사용합니다. 2.12·2.13에만 [API 19용 SQLCipher 재빌드](native/README.md)의 ARMv7 라이브러리를 마지막 인수로 전달합니다. 다음 명령의 입력은 버전별 공식 원본이며 빌더가 원본 해시와 출력 APK의 API 19 서명을 검사합니다.

```bash
for version in 2.10.0.0 2.12.0.0 2.13.0.0; do
    native=()
    if [[ "$version" != 2.10.0.0 ]]; then native+=("$sqlcipher_so"); fi
    bash "$wrapper/build.sh" "$originals/millie-app-$version.apk" \
        "$android_jar" "$build_tools" "$morphe_jar" "$work/$version" "$work/$version.apk" \
        --dexposed-room "$dexposed_aar" "$core_aar" "$savedstate_aar" "${native[@]}"
done
```

### 2.10.0.0 SQLCipher 재빌드 후 신규 설치

공식 APK에서 확인한 SQLCipher 4.6.1·OpenSSL 1.1.1w를 NDK r25c로 새로 빌드했습니다. 원본 ARMv7 라이브러리의 해시는 2.14.3과 다르지만 같은 공개 소스와 API 19 설정으로 빌드한 결과는 동일했습니다. 두 기기에서 서로 생성한 합성 암호화 DB 읽기와 잘못된 키 거절을 확인했습니다. 위 Room 빌드 명령에서 2.10에도 마지막 인수로 재빌드한 `libsqlcipher.so`를 전달하면 됩니다. 생략하면 앞 절의 SQLCipher 오류 대조본이 됩니다. [원본 식별과 DB 시험 절차](native/README.md#21000-원본과의-대조)

순정 Android 4.4.2 ARMv7에 시험 APK 하나(SHA-256 `3ce738cd13420ec650fb30e10c9fed4319dbeb0d21658da4c2396ad3f6e38daf`)를 새로 설치하고 원래 `SplashActivity`를 MAIN/LAUNCHER로 시작했습니다. PID 1271에서 Dalvik이 `libsqlcipher.so` 적재를 완료했고 Room은 변경 감시기 초기화를 완료했습니다. 다음 적재 오류와 최종 예외는 `UnsatisfiedLinkError: cannot locate symbol "__strncpy_chk2" referenced by "libNCG2_JNI.so"`였습니다. 해당 라이브러리의 ELF에는 이 심볼이 미정의 외부 참조로 기록돼 있습니다. 기존 Room 대조 APK와 서명 외 항목을 비교했을 때 바뀐 내용은 ARMv7 SQLCipher 하나였습니다. 로그인 화면 진입과 요청 제출은 0회였습니다.

**검사된 문자열 복사 추가 후.** 위 빌드의 마지막 인수로 [2.10 전용 FORTIFY 함수를 포함한 API 19 SQLCipher](native/README.md#21000의-검사된-문자열-복사)를 전달했습니다. 바로 전 SQLCipher 시험 APK와 비교했을 때 서명 외 항목 중 ARMv7 SQLCipher 파일 하나만 달라졌습니다. 새 순정 API 19 ARMv7 에뮬레이터에 단일 APK를 설치하고 원래 런처로 기동했습니다. PID 1287에서 SQLCipher가 적재됐고 Room 변경 감시기 초기화도 완료됐습니다. 원본 `libNCG2_JNI.so` 적재의 첫 실패는 이제 `cannot locate symbol "rand"`였습니다. 메인 스레드가 같은 예외로 종료돼 로그인 화면에 도달하지 못했습니다. 시험 APK SHA-256은 `79d91bd314b30a6ce41a36ed919fb85a3c266195a1cfee5b19ecb111657d6064`입니다.

**rand와 srand 추가 후.** `--libc-210`으로 빌드한 라이브러리를 넣은 APK(SHA-256 `9c2034478e7a59e312146c99b98342417da2d826bdff8b46cd05b55086f659b8`)를 새 순정 API 19 ARMv7 에뮬레이터에 단독 설치했습니다. 이전 시험본과 서명 외 항목을 대조하면 ARMv7 SQLCipher 하나만 달라졌습니다. 원래 MAIN/LAUNCHER의 `SplashActivity`에서 PID 1302가 SQLCipher를 적재했고 Room 변경 감시기가 초기화됐습니다. 원본 `libNCG2_JNI.so`의 첫 적재 오류는 `cannot locate symbol "signal"`로 바뀌었으며 재시도도 같은 예외로 종료됐습니다. 로그인 화면 진입과 제출은 0회였습니다. [API 24 난수열과 대조한 결과](native/README.md#21000의-rand와-srand)

**네이티브 적재 통과.** 2026-12-09에 `--startup-210`으로 빌드한 SQLCipher를 넣은 단일 APK(SHA-256 `93c6c4f4a246d11d117bb42594b38b11600714c021be0c94dd4e68ae631085d8`)를 순정 Android 4.4.2 ARMv7에 새로 설치했습니다. 원래 MAIN/LAUNCHER의 `SplashActivity`에서 PID 1280(UID 10052)이 SQLCipher, 원본 `libNCG2_JNI.so`, Realm JNI를 적재했고 Room은 변경 감시기 초기화 완료를 기록했습니다. APK 안의 NCG JNI와 `assets/classes.jet`는 각각 원본과 SHA-256이 일치했습니다. 같은 실행에서 Hilt의 ViewModel 생성 재시도 뒤 `SAVED_STATE_REGISTRY_OWNER_KEY` 누락으로 시작 화면이 종료됐습니다. 로그인 화면 도달과 합성 요청 제출은 모두 0회였습니다. [빌드 및 대조 시험](native/README.md#21000의-armv7-시작-심볼)

**2.10.0.0 키 저장소 진단.** 같은 네이티브 패치에 Hilt의 `create(Class, CreationExtras)` 반환 직후 예외 형식과 스택 위치만 기록하는 관찰기를 추가해 별도로 새로 설치했습니다(진단 APK SHA-256 `30386f9ee301b0a11ea48c25fde3fdf068ed6929fff645b1e0caa46f0448d553`). API 19의 PID 1559에서 원래 런처가 실행한 첫 팩토리 호출은 `AppModule.provideKeyStoreAgent → KeyStoreAgent.<init> → KeyStoreAgent$Companion.init` 경로의 `KeyStoreAgent.kt:50`에서 `NoClassDefFoundError`로 끝났습니다. 같은 PID의 Dalvik 검증기는 이 메서드가 참조하는 `android.security.keystore.KeyGenParameterSpec$Builder`를 찾지 못했습니다. 두 번째 팩토리 호출에서 `SavedStateHandleSupport.createSavedStateHandle`이 소유자 키 예외를 던졌습니다. 이로써 2.10에서도 로그인 전 키 관리자 초기화가 직접적인 장애임을 확인했습니다.

API 24에는 공식 2.10.0.0 APK에 진단 액티비티만 추가해 새로 설치했습니다(SHA-256 `b2bcbd83354a424a9e0beb29c4eb5dee70438b4cd8a76af31eaa9a4e56d93eb4`). 앱의 원래 `kr.co.millie.eink.common.KeyStoreAgent(Context)`를 한 번 생성하기 전과 후를 비교했습니다. 개인키 항목 수는 1개에서 2개가 됐습니다. 새 항목의 `KeyInfo`는 RSA 2048비트, 용도 2(`PURPOSE_DECRYPT`), 암호화 패딩 `PKCS1Padding`, 서명 패딩 없음, 다이제스트 SHA-256 및 SHA-512였습니다. 키 별칭, 키 원문, 자격 증명, 앱 평문은 기록하지 않았습니다. 이 시험은 생성자가 요청한 **키 정책**을 확인한 것입니다. 로그인 성공 이후의 용도는 미확인입니다.

API 19의 독립 대조 앱에서는 같은 크기의 AndroidKeyStore 키로 서명이 성공했습니다. 2.10에서도 시스템이 복호화 전용 용도를 강제한다는 실측 결과에 따라 일반 KitKat 키로 대체하는 변경은 통합하지 않았습니다. 원래 런처의 로그인 양식과 합성 거절 응답은 이 지점에서 미검증입니다. [API 19 키 대조](#독립-앱의-api-19-rsa-키-대조)

### 2.10.0.0 원본의 API 24 합성 로그인

2026-12-09에 빈 순정 API 24 ARMv7 에뮬레이터에 공식 APK(버전 코드 223, SHA-256 `bb39e9cc9f2d025fe469609194eeee45da585346fb0cb94d25c2815ff028235c`)를 설치했습니다. 원래 런처의 업데이트 안내에서 ‘다음에 하기’를 선택하자 `user.LoginActivity`가 열렸습니다. 독립 UI 관찰기로 예약 도메인 `.invalid`의 임의 입력을 한 번 제출했습니다. ART 추적에는 메서드와 호출 시각만 남겼고, 폼 입력값·키·평문·통신 본문을 수집하지 않았습니다.

| 관찰 항목 | API 24 원본 실측 |
|---|---|
| 초기 키 생성 | 별도 실행에서 앱 데이터를 지우고 프로세스 시작부터 추적했습니다(PID 2068, 228.962초, 레코드 8,660,817개, 버퍼 초과 없음). 추적 시작 87.406초에 `SplashActivity.getUserViewModel → HiltViewModelFactory.create → AppModule.provideKeyStoreAgent → KeyStoreAgent.<init> → Companion.init` 경로로 들어갔습니다. 이 호출에서 `containsAlias`, 키 사양 빌드, AndroidKeyStore 키쌍 생성, `getEntry`가 각각 1회였습니다. |
| 로그인 요청과 응답 | PID 1354에서 `loginButtonPressed → LoginActivity.signInV2 → UserRemoteDateSourceImpl.signInV2` 호출을 확인했습니다. 앱이 자격 증명 거절 토스트를 표시했습니다. |
| 통신 | 관찰 구간에 앱 UID의 비루프백 TCP 송신이 1,571바이트, 수신이 5,657바이트 증가했습니다. 앱 UID 전체 집계이며 HTTP 상태 코드는 측정하지 않았습니다. |
| 제출 중 키 사용 | 23.003초, ART 레코드 921,065개, 버퍼 초과 없음. 이 구간에서 2.10의 `kr.co.millie.eink.common.KeyStoreAgent` 및 그 내부 클래스, Java `Cipher.init/update/doFinal` 진입은 0회였습니다. |

초기화 추적에서 프로세스 전체의 `Cipher.doFinal` 두 번과 다른 키쌍 생성 한 번은 이 키 관리자 생성자에 진입하기 전에 발생했습니다. 프로파일링 오버헤드를 포함한 시간이며, 두 실행은 PID가 다릅니다.

로그인 제출 결과는 로그인에 실패한 경로에 해당합니다. 성공 이후와 네이티브 코드 내부의 키 사용은 미측정입니다. 순정 API 19에서 시스템이 원본 키의 복호화 전용 정책을 강제해야 한다는 통합 조건은 그대로 남습니다. Android의 키 용도 제한은 Keymaster 1.0에서 도입됐습니다. [AOSP 키 저장소 이력](https://source.android.com/docs/security/features/keystore#history) · [ART 호출 집계 도구](keystore/summarize_trace.py)

### 밀리 APK에 공개 AppCompat 라이브러리를 동봉한 시험

Google Maven AppCompat 1.7.1 AAR의 `classes.jar`를 D8의 `--min-api 19`로 빌드했습니다. 앞의 SQLCipher 시험 APK에 이 바이트코드를 `classes2.dex`로 넣고, 기준 APK와 같은 키로 서명했습니다. 기존 비서명 항목 1,359개는 두 파일에서 바이트 단위로 일치했습니다. REA와 Android SDK의 `dexdump`로 동봉본의 `getConfigurationLocales`에 API 19용 `LocaleListCompat.create(conf.locale)` 분기가 있는지 확인했습니다.

| 순정 Android 4.4.2 ARMv7에서 원래 런처로 실행한 APK | 결과 |
|---|---|
| 기준 APK (SHA-256 `18440f76cfe8f21ab55b65b9e934706843db6b87fcd98101e34ab5a61638af51`) | PID 1162에서 보조 DEX 0개, SQLCipher 적재 후 `Locale.toLanguageTag()` 오류 |
| 공개 AppCompat 동봉 (SHA-256 `aa082aa941d92ef8913630057b17f075cd92e334c818981df61d2a521f72db67`) | PID 1542에서 보조 DEX 1개 추출 및 DexOpt 성공, SQLCipher 적재 후 같은 AppCompat 호출 오류 |
| Morphe로 수정한 공개 AppCompat 동봉 (SHA-256 `63b46f4470f6130e71c35aa433e20466e25b4262681127112b08f9ef8fa36e57`) | 새 에뮬레이터의 PID 1260에서 보조 DEX 1개를 추출하고 DexOpt 및 MultiDex 초기화를 완료했습니다. SQLCipher 적재 후 시작 32.24초 만에 같은 `Api21Impl.toLanguageTag` 3902행에서 종료됐습니다. |

세 번째 APK에는 공개 AAR에 [Morphe 번들](morphe/README.md)을 적용한 DEX를 넣었습니다. `dexdump`에서 `Api21Impl.toLanguageTag(Locale)`의 첫 명령이 `LanguageTags.toCompatLanguageTag(Locale)` 정적 호출로 교체됐음을 확인했습니다. 원래 클래스 410개와 호환 함수 클래스 하나를 포함한 이 보조 DEX의 SHA-256은 `124480e19331ef52ad29824a2f201930ccd6bcc527c7b8490e912e00898342af`입니다. 오류 스택에는 이 호환 함수가 나타나지 않았습니다.

세 APK를 각각 새로 설치했습니다. `SplashActivity`는 이 앱이 `MAIN/LAUNCHER`로 선언한 유일한 액티비티입니다. `LoginActivity`에는 사용자용 인텐트 필터가 없습니다. 세 시험 모두 로그인 양식이 표시되기 전에 종료됐습니다.

### 밀리 APK의 기본 DEX에 호환 함수를 넣은 시험

공식 2.14.3.0 APK를 입력으로 사용했습니다. 기본 `classes.dex`에 공개 AppCompat의 수정된 `AppCompatDelegateImpl$Api21Impl`과 `LanguageTags`를 추가했습니다. 두 클래스는 Smali로 조립한 뒤 dexlib2로 원본 DEX에 병합했습니다. baksmali로 다시 분해해 원본 클래스 80개와 추가한 클래스 2개의 Smali가 각각 입력과 일치하는지 검사했습니다. 서명 항목을 제외하면 원본과 차이가 있는 파일은 기본 DEX, 최소 API를 낮춘 매니페스트, ARMv7용 SQLCipher 세 개였습니다. 최종 APK의 SHA-256은 `665309e930dd90153bc5655bca288edf897c363fcc6831fd55dbb8de2c4d445d`입니다.

순정 Android 4.4.2 ARMv7에 새로 설치하고 기본 런처로 한 번 실행했습니다. PID 1252에서 MultiDex가 보조 DEX 0개를 보고했고 SQLCipher가 로드됐습니다. 시작 약 39초 뒤 같은 PID에서 `Api21Impl.toLanguageTag` 3902행과 `getConfigurationLocales` 2676행을 거쳐 `NoSuchMethodError: java.util.Locale.toLanguageTag`가 발생했습니다. 로그인 양식에 도달한 횟수는 0/1입니다. 기본 DEX에 동명의 호환 클래스를 추가해도 이 기동에서 발생하는 호출은 교체되지 않았습니다.

### 공개 AppCompat 전체를 기본 DEX에 넣는 ReVanced 시험

`Millie e-ink 2.14.3 primary AppCompat experiment`는 공식 원본을 입력으로 받습니다. 위 최소 API·SQLCipher 패치를 의존성으로 적용하고, 공개 AppCompat 1.7.1 AAR의 클래스 410개를 API 19용으로 빌드해 원래 기본 DEX에 병합합니다. 공개 `AppCompatDelegateImpl.getConfigurationLocales()`의 API 19 경로는 `Configuration.locale`에서 단일 원소 배열을 만들어 `LocaleListCompat.create()`에 전달합니다. 추가한 라이브러리는 AppCompat AAR의 코드 범위이며 AndroidX Core 등 전이 의존성은 앱 환경에서 해석됩니다.

아래 명령에서 `aar`는 [Google Maven AppCompat 1.7.1 AAR](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.7.1/appcompat-1.7.1.aar), `original`은 밀리 공식 원본의 경로입니다. 빌드 도구는 Android Build Tools 35.0.0을 사용했습니다.

```sh
mkdir -p work/appcompat-primary/dex
unzip -p "$aar" classes.jar > work/appcompat-primary/classes.jar
"$ANDROID_HOME/build-tools/35.0.0/d8" --min-api 19 \
    --lib "$ANDROID_HOME/platforms/android-35/android.jar" \
    --output work/appcompat-primary/dex work/appcompat-primary/classes.jar
python3 revanced/experimental/kitkat2143/build_preview.py work/sqlcipher19 \
    --appcompat-dex work/appcompat-primary/dex/classes.dex
java -jar work/revanced/tools/revanced-cli-6.0.0-all.jar patch "$original" \
    -p work/revanced/millie-eink-2.14.3-primary-appcompat-experiment.1.rvp -b --exclusive \
    -e 'Millie e-ink 2.14.3 primary AppCompat experiment' -o work/appcompat-primary/trial.apk
```

번들 SHA-256은 `4b42dd2080eef763ab39efc09e771a2cb529eeccb1e8bbfbbdb4bc95b0a95d9c`입니다. 결과 APK를 재분해해 기본 DEX의 원본 80개 클래스와 추가 410개 클래스의 Smali를 각 입력과 대조했고, 490개가 모두 일치했습니다. 보조 DEX는 없었습니다. 원본과 달라진 비서명 항목은 매니페스트, 기본 DEX, ARMv7 SQLCipher 세 개였습니다.

공식 원본에 이 번들을 한 번 적용한 APK(SHA-256 `772058ccc2bf9764c797931f353a2e6381bd72c934984c04ecf5fd191e288cfa`)를 순정 Android 4.4.2 ARMv7에 새로 설치했습니다. 기본 런처의 PID 1554에서 SQLCipher를 로드한 뒤 약 32초 만에 `NoSuchMethodError: java.util.Locale.toLanguageTag`로 종료됐고 로그인 화면은 표시되지 않았습니다. 이 APK의 기본 DEX에는 메서드 ID가 7,649개이고 `Locale.toLanguageTag()`의 인덱스는 `7555`입니다. 같은 PID에서 Dalvik이 실패한 참조 인덱스는 `59928`이었습니다. 따라서 오류를 일으킨 명령은 이번에 병합한 DEX에서 실행된 것이 아닙니다. 이 결과만으로 다른 DEX를 담은 APK 내 파일명은 특정할 수 없습니다.

### 호출자와 호환 함수 양쪽에 로그를 넣은 단일 APK

공식 원본에 Morphe 호출 교체 패치를 다시 적용했을 때 대상 클래스가 없어 교체 건수는 0이었습니다. 별도 시험 APK의 기본 DEX에는 원본 클래스 80개, 공개 AppCompat 410개와 호환 클래스 하나를 병합했습니다. 공개 `getConfigurationLocales()`의 API 19 경로를 `Api21Impl.toLanguageTag(locale)`로 연결하고, 그 메서드의 본문은 `LanguageTags.toCompatLanguageTag(locale)`를 호출하도록 교체했습니다. 호출자와 호환 함수 첫 명령에 각각 구분할 수 있는 `MillieLocaleLink` 로그를 추가했습니다. REA/JADX로 서명된 APK의 브리지 본문을 다시 읽어 호출 대상을 확인했습니다.

SHA-256이 `a06e06750337856cef991e94b331b4e5ac4b118a28d0a34abe3dd63f422a134b`인 APK 하나를 순정 Android 4.4.2 ARMv7에 새로 설치했습니다.

| 시작 경로 | PID | 호출자 / 호환 함수 로그 | 결과 |
|---|---:|---:|---|
| 원래 런처 SplashActivity | 1281 | 0 / 0 | SQLCipher 로드 성공. 37.3초 뒤 Locale 오류로 종료 |
| 앱을 정지한 뒤 원래 LoginActivity 직접 실행 | 1460 | 0 / 0 | SQLCipher 로드 성공. 31.0초 뒤 같은 오류로 종료 |

시험 APK의 기본 DEX는 메서드 ID가 총 7,653개입니다. 플랫폼 `Locale.toLanguageTag()`를 직접 호출하는 명령은 호환 함수의 API 21 이상 분기에 단 하나 있고, 참조 인덱스는 7,558입니다. 두 실행 모두 Dalvik은 `Api21Impl.toLanguageTag` 안에서 인덱스 59,928의 직접 호출을 해결하지 못했다고 기록했습니다. 따라서 두 화면에서 실행한 호출부는 이 시험에서 교체한 기본 DEX의 호출부와 다릅니다. 로그인 양식 표시와 요청 전송에 도달한 실행은 0/2입니다.

### 같은 밀리 프로세스에서 두 구현을 호출한 시험

단일 진단 APK(코드 232, SHA-256 `e3ef803533a178d99ead7a93da984cfce6583adf00f3ece37fcef6adf2942465`)를 순정 Android 4.4.2 ARMv7에 새로 설치했습니다. 진단 런처에서 실제 앱의 클래스 로더로 AndroidX의 `AppCompatDelegate.create(Activity, AppCompatCallback)`를 호출했습니다. 반환된 델리게이트에 현재 구성의 복사본을 전달하고 `locale`만 `Locale.KOREA`로 설정했습니다. 같은 PID 1254에서 `Build.VERSION.SDK_INT`는 19였습니다.

| 같은 프로세스의 호출 | 관찰값 |
|---|---|
| 앱이 로드한 델리게이트의 `getConfigurationLocales(configuration)` | `getConfigurationLocales:2676 → Api21Impl.toLanguageTag:3902`에서 `NoSuchMethodError` |
| 앱이 선택한 `Api21Impl.toLanguageTag(Locale.KOREA)` 직접 호출 | 같은 예외. 델리게이트와 브리지의 정의 로더는 같은 객체 |
| APK에 동봉한 수정 브리지를 별도 로더로 지정해 같은 인수로 호출 | 호환 함수 진입 로그가 찍히고 `ko-KR` 반환 |
| 이어서 원래 `SplashActivity` 실행 | 같은 PID에서 같은 예외로 종료. 로그인 화면 표시 전 |

앱이 선택한 상위 메서드는 로그인이나 화면 생성 없이 호출해도 API 19에서 API 21 경로를 탔습니다. 배포 APK는 최소 API 23과 Android Gradle Plugin 8.13.0을 기록합니다. 공개 AAR 빌드에서 재현한 구형 분기 제거가 밀리의 어느 빌드 단계에서 일어났는지는 이 메타데이터와 실행 기록으로 특정할 수 없습니다.

두 번째 단일 APK(SHA-256 `ffc1c41721d7d69dd574549a12817b3e2e93c079c485f12e6ed3f3f1e97b7662`)는 메인 스레드에 `Thread.setContextClassLoader()`를 사용해 수정 브리지와 호환 함수를 제공했습니다. 두 클래스 이름의 조회를 기록하고 나머지 조회는 기존 컨텍스트 로더에 위임했습니다. 직접 컨텍스트 로더로 브리지를 조회하면 `ko-KR`를 반환했습니다. 첫 실행(PID 1274)은 별도의 알림 API 오류에서 종료됐습니다. 같은 APK를 다시 실행한 PID 1593에서는 최초 자체 검사 조회 1회 뒤 원래 `SplashActivity`를 열었습니다. 원래 화면에서 두 클래스의 컨텍스트 조회는 0회였고, 같은 PID의 Dalvik이 인덱스 59,928의 `Locale.toLanguageTag()`에서 종료됐습니다. 이 설정으로 원래 화면의 직접 호출을 호환 함수에 연결할 수 없었습니다. [Android Thread API](https://developer.android.com/reference/java/lang/Thread#setContextClassLoader(java.lang.ClassLoader))

### 기기 JIT의 영향

동일 프로세스 진단 APK에서 매니페스트의 `application`에 `android:vmSafeMode="true"` 한 줄만 추가해 같은 키로 서명했습니다. 시험본 SHA-256은 `8f457fc9c9f80aadb00fc37e003217ec1f8d4062f7883dc2f2a2b9614290f434`입니다. 순정 API 19 패키지 관리자에서 `VM_SAFE_MODE` 플래그를 확인했습니다. 이 설정은 KitKat에서 앱의 Dalvik JIT를 끕니다. PID 1253에서 실제 델리게이트를 호출하자 같은 `NoSuchMethodError`가 발생했고 수정 브리지는 `ko-KR`를 반환했습니다. 이어 원래 화면을 실행한 프로세스는 별도의 `Notification.Builder.setLargeIcon()` 오류로 종료됐습니다. 기기 JIT를 끈 상태에서도 원래 로케일 오류가 재현됐습니다. [Android 매니페스트 문서](https://developer.android.com/guide/topics/manifest/application-element#vmSafeMode)

### 기존 로그인 화면을 런처로 지정한 시험

시작 화면에만 문제가 있는지 확인하기 위해 최소 API와 SQLCipher를 수정한 시험 APK에서 `MAIN/LAUNCHER` 인텐트 필터를 `SplashActivity`에서 기존 `kr.co.millie.eink.user.LoginActivity`로 옮겼습니다. 두 액티비티 모두 원래 매니페스트에서 `exported=true`입니다. 서명 항목을 제외하면 기준 APK와 매니페스트만 달랐습니다. 시험 APK의 SHA-256은 `ec542623e72ff5773a097e2b75d71597aafa2ab1211b7dbe84f2310da2bd8c03`입니다.

순정 Android 4.4.2 ARMv7에 새로 설치하고 앱 아이콘의 인텐트로 기동했습니다. PID 1259의 시작 대상은 `.user.LoginActivity`였고 SQLCipher도 로드됐습니다. 약 40초 뒤 `LoginActivity.onCreate` 50행에서 AppCompat 초기화에 들어가 `getConfigurationLocales` 2676행과 `Api21Impl.toLanguageTag` 3902행을 거쳐 같은 예외로 종료됐습니다. 로그인 양식이 뜨기 전에 실패해 요청 전송 횟수는 0회였습니다.

### 단일 APK 런처 래퍼

위 SQLCipher 시험 APK에 런처 액티비티를 추가했습니다. 래퍼가 같은 프로세스의 기본 언어를 한국어로 설정하고, 한국어 설정으로 만든 리소스 컨텍스트의 언어를 기록한 뒤 원래의 `kr.co.millie.eink.SplashActivity`를 열도록 했습니다. 기존 비서명 파일 1,359개 중 매니페스트만 바뀌었고 래퍼 코드가 담긴 `classes2.dex`가 추가됐습니다. [래퍼 소스](wrapper/LaunchActivity.java) · [빌드 스크립트](wrapper/build.sh)

순정 Android 4.4.2 ARMv7 에뮬레이터에서 홈 화면과 같은 `MAIN/LAUNCHER` 인텐트로 두 번 실행했습니다. 두 번 모두 래퍼가 `default=ko-KR resource=ko-KR`를 기록하고 원래 시작 화면을 호출했습니다.

| 실행 | 시작 화면을 호출한 뒤 관찰한 결과 |
|---|---|
| 첫 실행 | PID 1372에서 `NotificationCompatBuilder$Api23Impl.setLargeIcon`이 호출한 플랫폼 메서드를 찾지 못해 종료됐습니다. 시스템이 시작 화면을 새 프로세스(PID 1557)로 재시작하자 `Locale.toLanguageTag()`에서 종료됐습니다. |
| 두 번째 실행 | 래퍼가 언어를 설정한 같은 프로세스(PID 1741)에서 약 0.31초 뒤 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`가 `NoSuchMethodError`를 냈습니다. |

두 번 모두 로그인 화면에 도달하지 못했습니다. 설정값은 전달됐어도 앱 바이트코드에 기록된 플랫폼 메서드 호출은 그대로 실행됐습니다. 시험한 래퍼 APK의 SHA-256은 `2b59a2badba90edd4aa619ae56728f225602788bcd44709336da524c3eeb4350`입니다.

### 원래 액티비티를 감싸는 방식

별도 API 19 실행에서 Java의 `Class.getClassLoader()`로 실제 클래스의 정의 로더를 확인했습니다. 같은 밀리 프로세스의 PID 1290에서 래퍼 클래스의 정의 로더는 앱 컨텍스트와 동일한 `PathClassLoader`였습니다. 반면 원래 `SplashActivity`, `LoginActivity`, `AppCompatActivity`, 오류 클래스 `AppCompatDelegateImpl$Api21Impl`의 정의 로더는 각각 `DexClassLoader`였으며 래퍼의 정의 로더와 다른 객체였습니다. 밀리 클래스들끼리 정의 로더가 같은 객체인지는 비교하지 않았습니다. 검사한 다섯 클래스 모두 `getProtectionDomain()`과 `.class` 리소스 URL이 null이어서 해당 클래스의 출처 파일명은 이 API로 확인할 수 없었습니다.

후속 단일 APK 시험에서 정의 로더의 객체 동일성과 공개 검색 목록을 확인했습니다. PID 1571에서 외부 `AppCompatDelegateImpl`과 내부 `Api21Impl`, `AppCompatActivity`, `Hilt_SplashActivity`, `SplashActivity`, `LoginActivity` 여섯 클래스의 정의 로더가 모두 같은 객체였습니다. 이 로더는 래퍼가 사용하는 `PathClassLoader`의 부모이며 `classes.zip`, `classes2.zip`, `classes3.zip`, `classes4.zip`, `classes5.zip`을 순서대로 표시했습니다. 공식 배포 APK의 ZIP 목록에는 이 다섯 파일명이 없었습니다. 같은 PID에서 원래 시작 화면을 열자 인덱스 `59928`의 `Locale.toLanguageTag()` 호출에서 종료됐습니다.

정상 앱 권한으로 이 다섯 경로에 대해 표준 ZIP 중앙 디렉터리를 조회했습니다. PID 1738에서 다섯 ZIP 모두 열렸고 각각 항목이 하나씩 있었습니다. 다섯 항목 모두 이름이 빈 문자열이었고 CRC32가 빌드 프로필의 네 값 중 하나와 일치한 경우는 없었습니다. 이름이 비어 있다는 사실로 데이터의 내용이나 크기를 판단할 수 없습니다. 이 목록에는 오류 클래스를 개별 ZIP 또는 배포 APK의 특정 자산과 연결하는 정보가 없었습니다. 이날 단일 APK를 각각 새로 설치한 실행 중 PID 1893은 SQLCipher 적재 후 `Locale.toLanguageTag()`에서, PID 1738은 `Notification.Builder.setLargeIcon`에서 종료됐습니다. 두 실행 모두 로그인 양식에 이르지 못했습니다.

별도 단일 APK 시험(PID 1254)에서 다섯 ZIP이 각각 표시한 유일한 항목의 비압축 크기는 모두 0바이트, 압축 크기는 모두 2바이트, 압축 방법은 DEFLATE였습니다. 이는 앱이 실행된 시점에 ZIP 중앙 디렉터리가 보고한 항목 크기입니다. 일반 DEX에서 인덱스 59928을 포함하려면 메서드 ID 테이블만 최소 479,432바이트(59,929개 × 8바이트)가 필요하므로 이 다섯 항목의 데이터 자체는 해당 DEX 후보에서 제외됩니다. 이 검사로 ZIP 파일 전체의 크기나 로더가 앞서 사용한 데이터의 출처는 판단할 수 없습니다. [AOSP DEX 형식](https://source.android.com/docs/core/runtime/dex-format#method-id-item)

PID 1738의 별도 알림 오류는 앱 콜백에서 `NotificationCompat.Builder.build()`를 호출할 때 발생했습니다. 밀리 APK가 명시한 AndroidX Core 버전은 1.13.0입니다. 같은 버전의 공개 AAR을 `javap`로 확인하면 `NotificationCompatBuilder` 생성자는 API 23 미만에서 `setLargeIcon(Bitmap)`, API 23 이상에서 `Api23Impl.setLargeIcon`을 호출합니다. 밀리 앱의 API 19 스택에는 후자가 기록됐습니다. 원본 기본 DEX에서는 두 AndroidX 알림 클래스의 정의와 `setLargeIcon` 메서드 참조가 모두 0건이었습니다. 이후 재시작한 PID 1882는 원래 시작 화면의 `Locale.toLanguageTag()`에서 종료됐습니다.

순정 API 19 ARMv7의 밀리 앱 프로세스에서 Java 공개 클래스 정보를 조회했습니다. 실제 `SplashActivity`와 `user.LoginActivity`는 각각 `Hilt_SplashActivity`, `Hilt_LoginActivity`를 통해 `AppCompatActivity`를 상속하며, 두 밀리 클래스 모두 `public final`입니다. `getDelegate()`는 두 화면 모두 `AppCompatActivity`에서 상속한 공개 메서드입니다. 화면 클래스가 final이므로 APK에 자식 클래스를 추가해 이 메서드를 재정의하는 방식으로는 원래 화면의 초기화를 변경할 수 없습니다.

상속을 사용하지 않는 임베딩도 시험했습니다. APK에 `ActivityGroup` 런처를 추가해 KitKat의 `LocalActivityManager.startActivity()`로 원래 `SplashActivity`를 자식 화면으로 생성하고, 반환된 창을 부모에 표시하도록 했습니다. REA로 결과 APK의 런처 코드를 확인했습니다. 순정 API 19에 설치한 시험 APK의 SHA-256은 `cc91f7551a970c617049315daa41802ddaa50c99557da9e793a1232ce0c01b99`입니다.

기본 런처로 기동한 PID 1267에서 SQLCipher 로드, 부모 액티비티 진입, 자식 `SplashActivity.onCreate()` 진입을 확인했습니다. 자식 창을 부모에 붙이기 전, `AppCompatDelegateImpl.getConfigurationLocales()`에서 같은 메서드 인덱스 `59928`을 해결하지 못해 약 39.6초 뒤 종료됐습니다. 로그인 화면은 표시되지 않았습니다. [Android의 LocalActivityManager](https://developer.android.com/reference/android/app/LocalActivityManager)

## 호환성 레이어 비교

공식 2.14.3.0 원본(코드 232)과 Android 4.4.2/API 19 ARMv7 에뮬레이터를 사용했습니다. 앱의 최소 API만 낮춘 비교군과 같은 조건에서 SQLCipher를 교체한 시험본을 각각 설치했습니다. 시험에는 실제 계정이나 도서 데이터를 사용하지 않았습니다.

| 시험 | 직접 확인한 결과 |
| --- | --- |
| 최소 API를 19로 하향 | SQLCipher가 `sigfillset`을 찾지 못했습니다. 시작 화면 생성 도중 `Locale.toLanguageTag()` 호출도 실패했습니다. |
| 같은 버전의 SQLCipher 4.6.1 및 OpenSSL 1.1.1w를 KitKat 대상으로 재빌드 | 실제 앱에서 ARMv7 라이브러리 로드가 성공했습니다. 새로 만든 암호화 DB는 원본과 재빌드 양쪽에서 읽혔고 잘못된 키는 거부됐습니다. 앱은 이어진 Locale 오류에서 종료됐습니다. [빌드 및 검증 절차](native/README.md) |
| ICU4J를 사용해 언어 태그 변환 | KitKat에서 한국어·영어·변형·옛 언어 코드·ROOT 5개 입력을 확인했습니다. 같은 클래스패스에서 원래 플랫폼 메서드를 직접 호출하면 여전히 실패했고, 호환 함수로 명시적으로 연결한 호출은 성공했습니다. [독립 실행 검사](locale/README.md) |
| 시작 액티비티에 `configChanges="locale\|layoutDirection\|uiMode"` 추가 | 같은 키와 KitKat용 SQLCipher를 쓴 두 앱에서 설정만 바꿔 비교했습니다. 두 앱 모두 SQLCipher를 적재한 뒤 같은 AppCompat 호출에서 종료됐습니다. [비교 절차와 결과](locale/README.md) |

앱의 예외 스택에서 호출자는 AndroidX AppCompat의 `AppCompatDelegateImpl$Api21Impl.toLanguageTag`였습니다. 원본 APK의 일반 `classes.dex`에는 해당 클래스와 메서드 참조가 없었습니다. 공개 AppCompat 1.7.1 소스에는 구형 OS 분기가 있으나 배포 앱에서 API 21용 함수가 실행된 정확한 빌드 조건은 확인되지 않았습니다. 호환 구현을 실제 호출 지점에 연결한 앱 소스 빌드가 있어야 다음 시작 단계를 검증할 수 있습니다.

이 시험 결과로 확인된 개선은 SQLCipher 로드와 독립적인 언어 태그 변환까지입니다. 2.14.3의 KitKat 로그인 화면 진입이나 로그인 요청 전송은 확인되지 않았습니다.

Android 5.1.1/API 22에서도 최소 API를 낮춘 시험본은 로그인 전에 종료됐습니다. 이 환경에서 관찰한 예외는 Hilt가 ViewModel을 만들 때 AndroidX SavedState가 필요한 키를 찾지 못한 것이었습니다. [API 19·22·23 시작 기록](../../REPORTS-2143.md)

## 같은 오류의 공개 사례와 밀리의 로그인 진입점

SchedJoules Android 데모는 HTTP의 `Accept-Language` 헤더를 만드는 중 같은 예외를 냈습니다. 병합된 수정은 헤더 변환기의 `locale.toLanguageTag()`를 `locale.toString().replace("_", "-")`로 교체했습니다. 밀리 API 19 실행 기록에서는 시작 화면의 `AppCompatDelegateImpl.updateAppConfiguration()`에서 예외가 발생했습니다. 로그인 요청 헤더를 바꿔도 그 코드에 도달하기 전에 화면 생성이 실패합니다. [SchedJoules 이슈](https://github.com/schedjoules/java-api-client/issues/52) · [수정 커밋](https://github.com/schedjoules/java-api-client/commit/3a008ae85f86a0b936441aab7a5cbd801e04eb4e)

공식 APK의 매니페스트를 `aapt2 dump xmltree --file AndroidManifest.xml`로 확인했습니다. 액티비티 16개 중 런처는 `SplashActivity`이고 `user.LoginActivity`는 직접 실행할 수 있도록 선언돼 있습니다. 액티비티 별칭과 브라우저 딥링크(`BROWSABLE`) 선언은 없습니다. 직접 실행 시험에서도 두 화면 모두 로그인 입력 전 AppCompat 초기화에서 종료됐습니다.

표준 디슈거링도 두 호출을 한 클래스에 넣어 비교했습니다. D8 8.6.2, 최소 API 19, SDK 35, desugar_jdk_libs_configuration 2.1.5로 컴파일한 DEX에서 `LocalDate.now()`의 호출 대상은 `j$.time.LocalDate`로 바뀌었습니다. 같은 DEX에 있는 `Locale.toLanguageTag()`는 `java.util.Locale`에 대한 `invoke-virtual`로 남았습니다. [Android 디슈거링 지원 목록](https://developer.android.com/studio/write/java11-default-support-table)

기기 제조사의 공개 배포 경로도 확인했습니다. 이노스페이스원은 밀리 홈페이지의 E-ink 다운로드를 안내합니다. KT 전용 리더기는 앱을 사전 설치하지만 공개 사양상 Android 11 단말입니다. 두 경로에서 KitKat용 2.14.3.0 빌드를 확보하지 못했습니다. [이노스페이스원 설치 안내](https://m.innospaceone.com/board/product/read.html?board_no=7&no=14545) · [KT 전용 리더기 사양](https://product.kt.com/static/prodetail/1486/web/itemForte/detail_view/millie_ebook/w_ott_pop_millie_ebook_20240814.html)

## 원본 앱의 Android 6·7 로그인 요청

2026-12-07에 공식 2.14.3.0 APK(코드 232, SHA-256 `df9577673f575a0248ece78e9183bbbc5b5317c45593a6b410a229713f4241d6`)를 두 ARMv7 에뮬레이터에 새로 설치했습니다. 각 기기의 `.user.LoginActivity`에서 예약 도메인 `.invalid`의 합성 아이디와 시험 비밀번호를 입력해 한 번씩 제출했습니다. 앱이 띄운 계정 정보 거절 토스트와 제출 구간에 늘어난 앱 UID의 TCP 바이트를 함께 확인했습니다.

| 시스템 | 관찰한 앱 응답 | 보낸 바이트 증가 | 받은 바이트 증가 |
|---|---|---:|---:|
| Android 6.0 / API 23 | 자격 증명 거절 안내, 로그인 양식 유지 | 6,405 | 7,492 |
| Android 7.0 / API 24 | 자격 증명 거절 안내, 로그인 양식 유지 | 6,375 | 7,474 |

수치는 앱 UID 전체의 측정 구간 합계입니다. 실제 계정 인증, 구독 확인, 도서 열기는 시험에 포함하지 않았습니다.

## 공개 AppCompat를 사용하는 KitKat 소스 빌드 대조

Gradle 8.10.2, Android Gradle Plugin 8.8.2, D8로 독립 샘플을 빌드했습니다. 샘플의 최소 API는 19이고 `AppCompatActivity.onCreate()`를 호출한 뒤 현재 언어 태그를 화면에 표시합니다. 각 APK를 새 API 19 ARMv7 에뮬레이터에 설치하고 전면 액티비티와 앱 로그를 확인했습니다.

| 의존성 및 빌드 조건 | 결과 |
|---|---|
| AppCompat 1.6.1, 기본 매니페스트 병합 | 공식 AAR의 최소 API는 14입니다. 빌드와 액티비티 시작에 성공해 `en-US`를 표시했습니다. |
| AppCompat 1.7.1, 기본 매니페스트 병합 | AppCompat와 appcompat-resources의 공식 최소 API는 21입니다. 병합기는 앱의 최소 API 19와 appcompat-resources의 요구 조건 충돌로 빌드를 중단했습니다. |
| AppCompat 1.7.1, 두 AndroidX 라이브러리에만 최소 API 병합 예외를 둔 독립 시험 | Kotlin 의존성은 BOM 1.8.22로 맞췄습니다. API 19 대상으로 다시 빌드한 샘플에서 액티비티 시작과 전면 표시, `en-US` 출력이 성공했습니다. |

공식 AppCompat 1.7.1 AAR의 `classes.jar`에서도 `getConfigurationLocales`의 API 21 분기와 구형 분기를 확인했습니다. 위 결과는 원래 라이브러리를 앱 소스와 함께 API 19 대상으로 빌드했을 때의 최소 예제 동작입니다. 밀리 2.14.3.0의 전체 의존성과 서비스 기능을 이 조합에서 실행하려면 그 앱의 소스 빌드로 검증해야 합니다. [AppCompat 1.6.1 공식 AAR](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.6.1/appcompat-1.6.1.aar) · [AppCompat 1.7.1 공식 AAR](https://dl.google.com/dl/android/maven2/androidx/appcompat/appcompat/1.7.1/appcompat-1.7.1.aar)
