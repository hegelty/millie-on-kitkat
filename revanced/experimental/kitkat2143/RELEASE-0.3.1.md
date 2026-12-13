# Millie e-ink patches 0.3.1

2026-12-13 릴리스입니다. 밀리 e-ink **2.4.0.0 정식 지원**과 **2.14.3.0 실험 지원**을 함께 제공합니다. 0.3.0에 Morphe Desktop용 공식 지원을 추가했습니다.

## 릴리스 자산

| 파일 | 대상 입력 | 형식·역할 |
| --- | --- | --- |
| `millie-eink-patches-0.3.1.rvp` | 공식 2.4.0.0 원본 | ReVanced·Manager 2.6.0 정식 지원 |
| `millie-eink-patches-0.3.1.mpp` | 공식 2.4.0.0 원본 | Morphe Desktop 2.6.3 정식 지원 |
| `millie-eink-2.14.3-reader-experiment.rvp` | 공식 2.14.3.0 원본 | 공식 원본용 실험, ReVanced |
| `millie-eink-2.14.3-reader-experiment.mpp` | 공식 2.14.3.0 원본 | 공식 원본용 실험, Morphe |
| `millie-eink-2.14.3-epub-update.rvp` | 로컬 `columns` 시험판 | 기존 계정 시험판 업데이트, ReVanced |
| `millie-eink-2.14.3-epub-update.mpp` | 로컬 `columns` 시험판 | 기존 계정 시험판 업데이트, Morphe |
| `millie-eink-2.14.3-kitkat-patches.zip` | 검토용 묶음 | 네 2.14.3 패치와 해시·안내 |

2.4.0.0의 두 형식은 기본값으로 **KitKat TLS**와 **EPUB touch**를 모두 활성화합니다. 같은 프로필의 ReVanced·Morphe 결과를 이어서 적용하지 않습니다. `epub-update`는 공식 원본용이 아니며 입력 `columns` 시험판의 SHA-256은 `bd7eb54d8563eea3460aba4fa4289d40d5f9e3f9c27f972c630b697b1e3809f0`입니다.

## 2.4.0.0 검증

- Morphe Desktop 2.6.3과 ReVanced CLI 6.0.0의 출력은 서명 정보를 제외한 **1,146개 항목이 일치**했습니다.
- 두 출력 모두 DEX CRC·클래스 수·변경 자산·`assets/m7a` 호출 수정·`gc1`·`agconfig` 검증을 통과했습니다.
- Morphe 재적용은 기존 Conscrypt를 감지해 중단됐습니다.
- API 19 v1 서명과 ZIP 정렬을 확인했습니다.

## SHA-256

```text
23c49713f87c52e547510c2fe97cb9fba8b1ee66b128f581ccc92a4a880d908b  millie-eink-patches-0.3.1.rvp
d53c892942f6c8941f9bf2f027420c4f46ebbd4a9df7fe83f717c333791449b7  millie-eink-patches-0.3.1.mpp
cc305f26887d3feed97c856c6b6376b13b60d6cb95d1dc19e8487e81dd0cb307  millie-eink-2.14.3-reader-experiment.rvp
0e756e4caf9aa737adb4e57ef2f0e979bcdf21f437708e2d48d7a78bcf5af4a7  millie-eink-2.14.3-reader-experiment.mpp
427bdc4c0f4657611e73bf755359acaf0b74f19227663ba8a548b40ffb928fc7  millie-eink-2.14.3-epub-update.rvp
8cbed75df6b343a64fbbfbf81715e6ecf4ad45400847edf7a25d34f1379011e7  millie-eink-2.14.3-epub-update.mpp
```

## 알려진 제한

- 2.14.3 실험 자산은 Manager 피드에 포함되지 않습니다.
- 공식 원본 2.14.3.0에 `reader-experiment`를 적용한 APK는 API 19 로그인 전 키 생성에서 멈춥니다.
- 기존 계정 시험판은 AndroidKeyStore 키의 시스템 수준 용도 제한이 원본 API 23 구현과 다릅니다.
- 2.14.3 실험판의 배치 30초와 연속 터치 평균 250ms 목표에는 아직 미달합니다.

2.14.3 측정값과 적용 방법은 [실험 README](README.md)와 [번들 안내](bundles/README.md)에 정리했습니다. 2.4.0.0 정식 지원 범위는 [검증 기록](../../VERIFICATION.md)을 따릅니다.
