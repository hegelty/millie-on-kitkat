# 개발 및 병합 절차

GitHub 기본 브랜치 `main`에는 릴리즈할 변경만 반영합니다. 개발 작업은 `dev`에서 시작하고 작업 PR의 대상 브랜치도 `dev`로 선택합니다. GitHub Pages는 `main`의 `docs/`를 게시합니다.

## 작업 시작

```sh
git switch dev
git pull --ff-only origin dev
git switch -c feature/optimize-epub-reader
```

[Conventional Branch](https://conventionalbranch.org/)에 따라 작업 이름은 소문자와 숫자를 쓰고 단어는 하이픈으로 구분합니다. 점은 버전 등에 쓸 수 있습니다. 하이픈과 점은 연속으로 쓰거나 이름 양 끝에 놓지 않습니다. 이 저장소는 개발 통합 브랜치 이름으로 `dev`를 씁니다.

| 작업 | 브랜치 예시 | 커밋 제목 예시 |
| --- | --- | --- |
| 기능 또는 성능 | `feature/optimize-epub-reader` | `perf(epub): reuse chapter data` |
| 오류 수정 | `fix/restore-position` | `fix(epub): restore the saved page` |
| 문서 또는 도구 | `chore/update-guide` | `docs: clarify installation steps` |
| 릴리즈 준비 | `release/v1.2.3` | `chore(release): prepare v1.2.3` |

## 병합

1. 변경을 검증하고 [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/)에 따라 커밋과 PR 제목을 작성합니다. 기본 형식은 `type(scope): 설명`이며 범위는 생략할 수 있습니다. 호환성을 깨는 변경은 `feat(api)!: 설명`처럼 표시할 수 있습니다.
2. 작업 브랜치를 푸시하고 `dev`를 대상으로 PR을 엽니다. PR 검사에서 작업 브랜치 이름, PR 제목과 새 일반 커밋의 제목을 확인합니다. 병합 커밋의 제목도 PR 제목에 맞춥니다.
3. 병합 결과를 확인한 후 로컬과 원격에서 해당 작업 브랜치를 삭제합니다.

## 릴리즈

[배포 절차](revanced/README.md#원격-패치-소스-배포)에 따라 변경 이력, 번들, 체크섬과 피드를 준비합니다. 준비 작업도 먼저 `dev`에 병합합니다. 배포할 변경만 포함됐는지 `git log --oneline main..dev`와 `git diff main...dev`로 확인합니다.

릴리즈 시 같은 저장소의 `dev`에서 `main`으로 PR을 열고 일반 병합으로 이력을 보존합니다. 예를 들어 제목은 `chore(release): publish v1.2.3`으로 작성합니다. 병합된 `main` 커밋에 버전 태그를 붙이고 해당 버전을 배포합니다. 두 상시 브랜치는 유지합니다.
