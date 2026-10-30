# Baro Help

대학생 3인의 캡스톤디자인 프로젝트. 고령층의 앱 사용을 보조하고 직접 수행해야 하는 단계를 화면·음성으로 안내하는 Android 서비스를 목표로 한다. 접근성 기반·온디바이스 중심 처리를 지향한다.

## 현재 상태

앱 개발 기준 브랜치는 `main`으로 구성한다. 프로젝트 맥락 문서, 개발 AI 하네스, Claude Design에서 내보낸 웹 프로토타입을 보관한다. Android 제품 앱·APK는 아직 없으며 첫 지원 앱·MVP·제품 언어·UI 프레임워크는 후속 결정이다.

2026-10-30 사용자 결정에 따라 모델 방향은 **Gemma 4 또는 Qwen 3.5**다. 두 후보 중 최종 모델, 정확한 버전·크기·양자화·실행 엔진·지원 기기는 아직 정하지 않았다. 모델의 실행 가능성과 성능을 검증한 상태로 해석하지 않는다.

## 문서와 프로토타입

- [프로젝트 문서 지도](docs/README.md)
- [프로젝트 개요](docs/projects/baro-help/guide/overview.md)
- [서비스 범위](docs/projects/baro-help/guide/scope.md)
- [기술 방향](docs/projects/baro-help/guide/technical-direction.md)
- [프로토타입 출처·동작·한계](docs/projects/baro-help/reference/prototype/README.md)
- [하네스 설치·실행 확인](docs/harness.md)

## 이전 모델 실험

FunctionGemma 실험 코드·공통 평가 계약·학습 및 실기기 기록은 `seojin` 브랜치에 보존한다(분리 기준 커밋 `86d66c3`). `main`의 현재 파일 구성에서는 제외한다. 기존 커밋 이력은 유지하며 과거 이력에서 실험 파일을 지우는 작업은 하지 않는다.

실험 문서는 `git show seojin:experiments/functiongemma/README.md`로 읽을 수 있다. `artifacts/`와 `.venv*/` 같은 Git 제외 로컬 파일은 보존하지만 `main`의 제품 소스로 취급하지 않는다. 원격 기본 브랜치 변경은 별도 작업이다.

## 개발 규칙과 검증

Claude Code와 Codex는 루트 `AGENTS.md`를 사용한다. 커밋 대상과 파일별 메시지를 먼저 제안하고, 사용자 승인 후에만 커밋한다.

```sh
node --test .agents/hooks/*.test.mjs
```

하네스에는 Git과 Node.js 18+가 필요하다. 제품 런타임에 Node.js 사용을 강제하지 않는다. Android 제품 검증 명령은 앱 구조를 정한 뒤 정의한다.
