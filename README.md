# millie-on-kitkat

Android 4.4 기반 전자책 단말기에서 밀리 e-ink 앱을 사용할 수 있도록 호환성을 보완하는 ReVanced 패치입니다.

[배포판 설치 방법](https://github.com/hegelty/millie-on-kitkat/blob/main/README.md#설치-방법) · [최신 릴리즈](https://github.com/hegelty/millie-on-kitkat/releases/latest) · [개발 및 병합 절차](CONTRIBUTING.md)

> [!CAUTION]
> **원본 APK와 패치된 APK는 배포하지 않습니다.**
> 사용자는 [저작권법](https://www.law.go.kr/법령/저작권법)에 따라 정당한 권한으로 원본 APK를 직접 획득하고 사용해야 합니다. 이 패치와 분석 자료를 호환 목적 이외에 사용하면 법령을 위반할 소지가 있습니다.

## 주요 변경사항

- 구형 Android 환경에서 로그인 통신을 위한 TLS 호환성 보완
- 2.4.0.0의 Android 4.4 EPUB 터치 지연 완화
- 앱 시작을 막는 업데이트 안내 생략
- 패치 후 서명 변경으로 발생하는 실행 중단 문제 보완
- 루트 권한이나 시스템 파일 변경 없이 설치 가능

## 설치 방법

### 준비물

- **Android 8 이상 휴대폰**과 [ReVanced Manager 2.6.0](https://github.com/ReVanced/revanced-manager/releases/tag/v2.6.0)
- 정당한 권한으로 획득한 **밀리 e-ink 2.4.0.0 원본 APK** (아래 지원 목록 참고)
- 앱을 사용할 **Android 4.4 / ARMv7 전자책 단말기**

### 지원 앱 버전

최신 [정식 릴리즈](https://github.com/hegelty/millie-on-kitkat/releases/latest)는 다음 원본 APK를 지원합니다.

| 앱 버전    | 원본 APK                                                                      | 상태 |
| ------- | --------------------------------------------------------------------------- | ------ |
| 2.4.0.0 | [공식 다운로드](https://apis.millie.co.kr/v1/download/apk/millie-app-2.4.0.0.apk) | 공식 지원 |

2.1.0.0은 공식 지원이 종료됐습니다. 해당 버전을 지원한 마지막 번들은 [0.2.6](https://github.com/hegelty/millie-on-kitkat/releases/tag/v0.2.6)입니다.

**2.14.3.0 실험 지원**은 [0.3.0 프리릴리즈](https://github.com/hegelty/millie-on-kitkat/releases/tag/v0.3.0)에서 별도로 제공합니다. [공식 2.14.3.0 APK](https://apis.millie.co.kr/v1/download/apk/millie-app-2.14.3.0.apk)에 `reader-experiment.rvp` 또는 `reader-experiment.mpp` 한 개를 적용하면 로그인과 서재, EPUB 최적화가 포함됩니다. API 19의 키 보호 제한과 [적용 방법](revanced/experimental/kitkat2143/bundles/README.md)을 먼저 확인하세요. ReVanced와 Morphe 개발판에서는 아래 소스로도 적용할 수 있습니다.

Morphe Desktop 2.6.3에서 0.3.0 프리릴리즈를 사용한다면 `millie-eink-patches-0.3.0.mpp`를 선택합니다. 기본값으로 KitKat TLS와 EPUB touch가 모두 활성화됩니다.

### 휴대폰에서 패치하기

ReVanced Manager에서 최신 정식 릴리즈를 받으려면 다음 주소를 복사하세요.

```text
https://millie.hegelty.me/patches.json
```

개발판을 사용하려면 아래에서 해당 앱의 주소 하나를 등록하세요. 두 주소 모두 `dev` 브랜치의 최신 번들을 제공합니다.

- ReVanced Manager 개발판 (2.4.0.0 및 2.14.3.0 실험판) — <https://millie.hegelty.me/dev/patches.json>
- Morphe Manager 개발판 (2.4.0.0 및 2.14.3.0 실험판) — <https://millie.hegelty.me/dev/patches-bundle.json>

두 개발판에서 **2.14.3.0**을 사용하려면 소스를 새로고침한 뒤 공식 원본 APK를 선택하고 기본으로 꺼진 `Millie KitKat reader experiment` 하나만 켜세요. 이미 패치한 APK에는 다시 적용할 수 없습니다. API 19에서는 키 보호에 제한이 있어 시험용 계정을 권장합니다.

**Android 4.4.2에 설치할 때**는 v1 서명이 필요합니다. ReVanced Manager 2.6.0을 권장합니다. Morphe Manager에서 v1이 빠진 경우 [휴대폰에서 다시 서명하는 방법](revanced/README.md#kitkat-모바일-서명)을 따르세요. 기존 앱을 덮어 설치하려면 이전과 같은 서명 키도 필요합니다.

Morphe 정식 소스는 `.mpp`가 포함된 첫 정식 릴리즈부터 [패치 소스 안내](https://millie.hegelty.me/)에 표시됩니다.

#### ReVanced Manager 설치 순서

1. 휴대폰에 ReVanced Manager를 설치하고, 원본 APK를 저장합니다.
2. Manager에서 **패치 번들 → 연필 아이콘(우하단) → + 패치 추가 → URL 입력 → 다음**를 누릅니다.
3. **패치 번들 URL**에 위 주소를 붙여 넣고 **추가**를 누릅니다. 다운로드가 끝나면 목록에 **Millie e-ink patches**가 나타나는지 확인합니다. **자동 업데이트**를 켜면 이후 패치 파일의 업데이트도 받을 수 있습니다.
4. **앱 → 기기 저장소에서 선택**에서 원본 APK를 선택합니다.
5. **패치 선택**에서 2.14.3.0은 **Millie KitKat reader experiment** 하나만 켜고 **패치**를 누릅니다. 2.4.0.0은 **Millie e-ink KitKat TLS**와 **Millie e-ink EPUB touch**가 함께 선택됩니다. 기존 터치 동작을 원하면 **EPUB touch**만 해제하세요.
6. 완료되면 **저장 버튼(좌하단)**으로 결과 파일을 저장합니다.

위 메뉴 이름은 Manager 2.6.0 한국어를 기준으로 합니다. 앱 언어에 따라 표시가 다를 수 있습니다. 패치 파일이 업데이트되어도 단말기에 설치된 밀리 앱이 자동으로 바뀌지는 않습니다. 새 패치를 적용하려면 원본 APK를 다시 패치한 뒤 설치하세요.

기존 GitHub Raw 주소로 등록했다면 소스를 위 주소로 다시 등록하세요. 기존 주소는 패치 다운로드를 계속 제공하지만, Manager의 **변경 사항 보기**는 새 주소에서 지원합니다.

### 버전별 패치 선택

| 패치 | 지원 앱 | 적용 내용 | 기본 선택 |
| --- | --- | --- | --- |
| **Millie e-ink KitKat TLS** | 2.4.0.0 | TLS, 앱 시작 및 책 열기 호환성을 보완합니다. | 켜짐 |
| **Millie e-ink EPUB touch** | 2.4.0.0 | EPUB 터치 지연을 완화합니다. | 켜짐 |
| **Millie KitKat reader experiment** | 2.14.3.0 | 개발판에서 로그인, 서재, EPUB 호환성을 보완합니다. | 꺼짐 |

2.4.0.0에서 터치 패치를 선택하면 필요한 KitKat TLS 패치도 자동으로 적용됩니다. 호환성 패치만 선택하면 터치 처리는 원본대로 유지됩니다. 두 패치를 함께 적용하면 이전 통합 번들 0.2.3과 같은 수정 내용이 적용됩니다.

### 전자책 단말기에 설치하기

1. 휴대폰에서 저장한 APK를 USB 연결 등으로 전자책 단말기에 옮깁니다.
2. 기존 밀리 앱이 설치돼 있다면 필요한 기록이 계정에 동기화됐는지 확인합니다. 서명이 다른 앱은 덮어쓸 수 없으므로 기존 앱을 삭제해야 할 수 있습니다. **앱을 삭제하면 다운로드한 책과 기기에만 저장된 앱 데이터도 지워집니다.**
3. 단말기에서 APK 파일을 열어 설치합니다. 설치가 차단되면 단말기의 설정에서 해당 파일을 설치할 수 있도록 허용합니다.
4. 앱을 실행하고 본인의 밀리 계정으로 로그인합니다. 서비스 이용에 필요한 구독과 도서 이용 권한은 별도로 갖추어야 합니다.

처음 실행할 때 설치 경로 경고를 한 번 닫은 뒤 로그인한 사례가 있습니다. 재실행해도 401·402가 반복되거나 앱이 종료되면 [기기별 보고와 재현 방법](revanced/REPORTS.md)을 확인하세요.

이후에도 같은 서명으로 패치하려면 Manager의 서명 키를 보관하세요.

## 기기별 문제 확인과 테스트

Galaxy Tab 4에서 재실행할 때마다 뜨는 401·402는 관리자가 AppGuard 경고로 확인했습니다. 사운드업의 통신 오류, 빈 표지, 터치·스와이프 문제는 별도로 보고됐습니다. 기기별 결과와 같은 조건에서 다시 확인하는 방법은 [사용자 보고](revanced/REPORTS.md)에 정리했습니다.

[공식 원본 2.1~2.14.3의 버전·기기 조건 확인](revanced/compatibility.md), [GitHub Actions 환경별 테스트](.github/workflows/compatibility.yml)와 [개발자 검증 안내](revanced/README.md)를 참고하세요.

## 상세 분석

- [변경 이력](CHANGELOG.md)
- [수정 원리와 적용 범위](docs/PATCH-DESIGN.md)
- [검증 결과와 알려진 제한 사항](revanced/VERIFICATION.md)
- [패치 소스 빌드 및 검증 방법](revanced/README.md)

## 면책조항 및 주의사항

이 저장소에서는 [저작권법 제101조의4 제1항](https://www.law.go.kr/법령/저작권법/제101조의4)과 [같은 법 제104조의2 제1항 제6호](https://www.law.go.kr/법령/저작권법/제104조의2)에 따라, 정당한 이용자가 구형 Android 환경에서 프로그램 간 호환성을 확보할 수 있도록 필요한 범위의 프로그램코드역분석과 수정을 진행했습니다.

해당 조항의 적용에는 정당한 이용 권한, 호환 정보 획득의 필요성, 필요한 범위로의 제한 등 법률상 요건이 따릅니다. 호환 목적이라는 설명만으로 모든 이용이나 배포의 적법성이 보장되지는 않습니다.

- **이 프로젝트는 있는 그대로(AS IS) 제공됩니다.** 개발자와 기여자는 법령이 허용하는 범위에서 정상 동작, 특정 목적에 대한 적합성, 보안성, 서비스의 지속 이용 및 제3자의 권리 비침해를 보증하지 않습니다.
- **사용자는 원본 APK의 취득, 패치, 설치, 이용 및 배포 등 자신의 행위에 따른 모든 민·형사상 책임을 부담합니다.** 개발자와 기여자는 법령이 허용하는 범위에서 프로젝트 사용으로 발생한 데이터 손실, 기기 오작동, 계정 제한 및 그 밖의 손해에 책임을 지지 않습니다. 법률상 배제하거나 제한할 수 없는 책임은 이 면책조항의 적용 대상에서 제외됩니다.
- 원본 앱과 도서 등 콘텐츠의 권리는 각 권리자에게 있습니다. 이 프로젝트는 해당 권리에 대한 이용 허락을 부여하지 않습니다. 원본·수정 APK나 콘텐츠를 권한 없이 공유하거나 재배포하지 마세요.
- 패치와 분석 자료는 호환 목적에 필요한 범위에서만 사용해야 합니다. 무단 복제, 구독·접근 권한 우회 등 호환 목적 이외의 이용은 법령 위반 소지가 있습니다.
- 밀리의서재나 ReVanced가 제작·승인한 프로젝트가 아니며, 공식 지원을 제공하지 않습니다.
- 사용 전 [검증 결과](revanced/VERIFICATION.md)를 확인하세요. 앱이나 서버 정책이 바뀌면 동작하지 않을 수 있습니다.
