# 순정 KitKat 실기기에서 2.4와 2.14.3 비교

같은 Android 4.4.2/API 19 ARMv7 기기에서 2.4.0.0 + 공식 번들 0.2.7(기본 옵션)과 2.14.3.0 실험 APK의 일반 기동을 비교한다. 각 APK를 단독 설치하고 신규 설치와 프로세스 재시작을 각각 측정한다. 이 문서는 실기기 시험 절차다.

1. 밀리 앱·계정·도서 데이터가 없는 전용 기기를 준비한다. 두 APK는 패키지명이 같으므로 기존 사용자의 설치를 교체하면 데이터가 사라질 수 있다. 같은 펌웨어·언어·시간·Wi-Fi·화면 방향·충전 상태를 유지한다. 화면 잠금을 풀고 ADB 연결을 확인한다. APK별 SHA-256과 서명자 인증서 지문을 기록한다. 아래에서 `serial`은 시험 기기, `apk`는 해당 회차의 파일이다.
2. 각 회차에 모델과 펌웨어를 내부 기록으로 남긴다. `adb -s "$serial" shell getprop ro.build.version.sdk`, `ro.product.cpu.abi`, `ro.build.fingerprint`로 환경을 확인한다. `adb -s "$serial" shell pm path kr.co.millie.eink`에 기존 앱이 나오면 전용 시험 설치인지 확인한다. 제조사 ROM의 가상 머신 판정이나 앱 보호 설정을 변경하지 않는다.
3. 첫 회차는 `adb -s "$serial" install "$apk"`로 2.4를 설치한다. 2.14.3의 testOnly 빌드에는 `install -t`를 사용한다. 같은 패키지명을 가진 다른 시험 APK로 넘어갈 때만 전용 기기에서 직전 시험 설치를 제거한다. 각 회차에서 `dumpsys package kr.co.millie.eink`의 버전명·버전 코드를 대조한다.
4. 기동 직전부터 아래처럼 로그를 수집한다. `run_dir`은 회차별 새 디렉터리다. 일반 사용 중의 기기나 로그인 세션에서는 이 전체 버퍼 수집을 사용하지 않는다.

```bash
umask 077
mkdir -p "$run_dir"
pids=()
for b in main system events radio; do
    adb -s "$serial" logcat -b "$b" -v threadtime > "$run_dir/$b.log" 2>&1 &
    pids+=("$!")
done
adb -s "$serial" shell cat /proc/meminfo > "$run_dir/memory-before.txt"
adb -s "$serial" shell am start -a android.intent.action.MAIN \
    -c android.intent.category.LAUNCHER -n kr.co.millie.eink/.SplashActivity
```

5. 원래 로그인 폼의 아이디·비밀번호·버튼이 모두 보인 시각부터 60초간 같은 PID와 전경 액티비티가 유지되는지 확인한다. `adb -s "$serial" shell ps`와 `adb -s "$serial" shell dumpsys activity activities`를 함께 사용한다. 화면 표시, 프로세스 종료나 교체, 보호 안내 및 네트워크 오류를 각각 기록한다. 폼이 안정된 경우에만 등록되지 않은 합성 계정으로 1회 제출한다. 앱이 표시한 거절 안내와 해당 UID의 송수신 증분을 기록한다. 화면이 닫히거나 보호 안내가 나타나면 그 회차의 관찰 결과로 남긴다.
6. 관찰이 끝난 뒤 아래 명령으로 수집을 종료한다. 같은 APK와 앱 데이터를 유지한 상태에서 `adb -s "$serial" shell am force-stop kr.co.millie.eink`를 실행하고 새 디렉터리에서 4~5단계를 반복한다. 재시작 회차에는 폼 유지만 관찰해 합성 제출 수를 APK당 1회로 제한한다.

```bash
adb -s "$serial" shell cat /proc/meminfo > "$run_dir/memory-after.txt"
kill "${pids[@]}"
wait
```

저장소 루트에서 아래 검사기를 사용하면 4단계의 **런처 시작 명령과 5단계의 화면 관찰**을 대신할 수 있다. 로그 수집은 런처 시작 전에 별도로 켠다. 검사기가 설치된 앱을 강제 종료한 뒤 원래 런처로 시작하므로 측정 전에 앱을 직접 열 필요가 없다.

```bash
python3 revanced/experimental/kitkat2143/check_login_stability.py --serial "$serial"
```

검사기는 처음 관찰한 앱 PID를 기록하고, 로그인 액티비티 전경과 아이디·비밀번호·버튼을 반복해서 확인한다. 60초는 첫 유효 UI 표본을 다 읽은 시점부터 마지막 유효 표본을 읽기 시작한 시점까지다. 표본을 읽지 못하거나 양식이 사라지면 시간을 다시 센다. PID가 사라지거나 바뀌면 그 회차는 실패다. 첫 표본 전에 일어난 재기동 여부는 수집한 `am_proc_start`와 대조한다.

계정이 없는 전용 기기의 합성 제출 회차에는 같은 명령에 `--submit`을 붙인다. 안정성 검사를 통과한 뒤 빈 양식에 예약 도메인의 합성 입력을 넣는다. KitKat 내장 `uiautomator events`에서 해당 앱의 UI 이벤트가 들어오는지 확인하고 로그인 버튼을 한 번 누른다. 앱의 비밀번호 확인 안내와 앱 UID의 TCP 송신·수신 증가를 모두 확인해야 통과한다. TCP 수치는 해당 UID 전체의 증가량이다. 관찰 앱을 따로 설치할 필요가 없다.

| 기록 항목 | 2.4 신규 | 2.4 재시작 | 2.14.3 신규 | 2.14.3 재시작 |
|---|---|---|---|---|
| APK 해시·PID·첫 전경 화면 | | | | |
| 폼 표시와 60초 유지 여부 | | | | |
| NCG 감지 메시지 시각·스레드 | | | | |
| 미처리 Java 예외·네이티브 크래시·OS 종료·자기 SIGKILL 중 직접 관찰한 증거 | | | | |
| 합성 제출 수·거절 안내·UID 통신 증분 | | | | |

같은 PID의 `FATAL EXCEPTION`과 `am_crash`, 네이티브 치명 신호, 메모리 관련 시스템 종료, 앱 스레드에서 자기 PID로 보낸 SIGKILL을 구분한다. NCG 메시지가 신호보다 먼저 발생하면 시간 순서를 기록한다. 두 메시지의 순서만으로 호출 관계를 확정할 수 없다. 모델별 차이는 각 기기에서 위 두 APK를 모두 시험한 뒤 비교한다.
