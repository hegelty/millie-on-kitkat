# Millie e-ink patches 0.3.0

2026-12-13 릴리스입니다. 밀리 e-ink **2.4.0.0 정식 지원**과 **2.14.3.0 실험 지원**을 함께 제공합니다. Manager 배포 피드는 2.4.0.0용 `millie-eink-patches-0.3.0.rvp`를 가리키며, 기존 0.2.7 릴리스 자산은 보존합니다.

## 릴리스 자산

| 파일 | 대상 입력 | 적용 패치 |
| --- | --- | --- |
| `millie-eink-patches-0.3.0.rvp` | 공식 2.4.0.0 원본 | 0.2.7과 같은 KitKat TLS·EPUB touch 정식 지원 |
| `millie-eink-2.14.3-reader-experiment.rvp` | 공식 2.14.3.0 원본 | 공식 원본용 KitKat UI·AndroidX·Room·한글·표지·EPUB 호환 시험 |
| `millie-eink-2.14.3-reader-experiment.mpp` | 공식 2.14.3.0 원본 | 위와 같은 Morphe 형식 |
| `millie-eink-2.14.3-epub-update.rvp` | 로컬 `columns` 시험판 | 기존 계정 시험판용 EPUB 배치·터치·파일 캐시 개선 |
| `millie-eink-2.14.3-epub-update.mpp` | 로컬 `columns` 시험판 | 위와 같은 Morphe 형식 |
| `millie-eink-2.14.3-kitkat-patches.zip` | 검토용 묶음 | 위 네 패치와 해시·안내 |

ReVanced CLI에서는 `.rvp`, Morphe Desktop에서는 `.mpp`를 사용합니다. 2.4.0.0 정식 지원은 Manager 피드 또는 단일 `millie-eink-patches-0.3.0.rvp`로 적용합니다. 같은 2.14.3 프로필의 ReVanced·Morphe 형식을 이어서 적용하지 않습니다. `epub-update`는 공식 원본에 적용하는 패치가 아니며, 입력 `columns` 시험판의 SHA-256은 `bd7eb54d8563eea3460aba4fa4289d40d5f9e3f9c27f972c630b697b1e3809f0`입니다.

## SHA-256

```text
1a3b4805eed261bce596521435fb57f5c3461ee8993c8c7358ad34e5c34e6f36  millie-eink-patches-0.3.0.rvp
cc305f26887d3feed97c856c6b6376b13b60d6cb95d1dc19e8487e81dd0cb307  millie-eink-2.14.3-reader-experiment.rvp
0e756e4caf9aa737adb4e57ef2f0e979bcdf21f437708e2d48d7a78bcf5af4a7  millie-eink-2.14.3-reader-experiment.mpp
427bdc4c0f4657611e73bf755359acaf0b74f19227663ba8a548b40ffb928fc7  millie-eink-2.14.3-epub-update.rvp
8cbed75df6b343a64fbbfbf81715e6ecf4ad45400847edf7a25d34f1379011e7  millie-eink-2.14.3-epub-update.mpp
e63f911f6d325b21abad36f3604b97d4b465ca19c27d7b4bc3b92b59fcaf4ba9  millie-eink-2.14.3-kitkat-patches.zip
```

## 확인된 범위

- 순정 Android 4.4.2 API 19, ARMv7, 루팅 불필요, 단일 APK 조건에서 기동과 열람을 시험했습니다.
- 2.4.0.0 Manager 번들은 0.2.7과 `META-INF/MANIFEST.MF`만 다르며 기존 정식 지원 검사 결과를 그대로 적용합니다.
- 기존 계정 시험판에서 로그인 세션 복원, 서재 진입, 다운로드한 43장 EPUB 열기와 페이지 이동을 확인했습니다.
- ReVanced·Morphe 결과 네 개는 각 목표 APK와 서명 외 1,363개 항목이 일치했고, API 19 서명·정렬과 재적용 거부를 통과했습니다.
- 인증·구독·DRM·콘텐츠 접근 권한을 우회하거나 변경하는 패치는 포함하지 않습니다.

## 알려진 제한

- 0.3.0은 2.4.0.0 정식 지원과 2.14.3.0 실험 자산을 한 릴리스에 묶은 것입니다. 2.14.3 실험 자산은 Manager 피드에 포함되지 않습니다.
- 공식 원본 2.14.3.0에 `reader-experiment`를 적용한 APK는 API 19 로그인 전 키 생성에서 멈춥니다.
- 기존 계정 시험판은 AndroidKeyStore 키의 시스템 수준 용도 제한이 원본 API 23 구현과 다릅니다.
- 서재 탭부터 43장 완료 30초, 연속 터치 평균 250ms 목표에는 아직 미달합니다.
- 카르타 G 실기기, 다른 책, 모바일 ReVanced Manager와 제조사별 Dalvik은 이 릴리스에서 검증하지 않았습니다.

입력 선택과 적용 명령, 2.14.3 측정값은 [실험 README](README.md)와 [번들 안내](bundles/README.md)에 정리했습니다. 2.4.0.0 정식 지원 범위는 [검증 기록](../../VERIFICATION.md)을 따릅니다.
