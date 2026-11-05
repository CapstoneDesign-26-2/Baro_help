# 협업 방식

사람과 AI 에이전트 모두 이 문서를 따른다. 에이전트에게는 "docs/collaboration.md를 따라 작업해"라고 지시한다.

## 작업 흐름

1. 최신 `main`에서 새 브랜치와 **별도 작업 폴더**를 만든다.
2. 작업하고 `docs/projects/baro-help/verification/verification.md`의 명령으로 검증한다.
3. 커밋한다. AI는 대상과 메시지를 먼저 제안하고 사람이 승인한 뒤에 커밋한다.
4. 브랜치를 push하고 PR을 연다. 본문은 `.github/pull_request_template.md`의 항목대로 작성한다. GitHub 웹과 달리 `gh`를 화면 없이 실행하면 양식이 자동으로 채워지지 않으므로 직접 작성한다.
5. 리뷰가 필요한 PR은 승인을 받고, Squash로 머지한다.

이슈는 며칠 걸리는 일과 바로 고치지 못하는 버그에만 만든다.

## 규칙

- **`main`에 직접 push하지 않는다.** 모든 변경은 PR로 들어간다. 예외로, 특정 기능이 아니라 프로젝트 전체에 걸친 간단한 문서 수정(팀 결정 기록 등)은 브랜치 없이 `main`에서 커밋한다.
- **에이전트 하나에 작업 폴더 하나를 쓴다.** 같은 폴더에서 브랜치를 바꾸면 다른 에이전트의 변경이 섞인다. Orca는 `orca worktree create`, 그 외에는 `git worktree add`를 쓴다.
- **PR은 작게 만든다.** 한 PR에 한 가지 일만 담고, 계약 변경은 구현과 나눈다.
- **검증 결과를 PR에 붙인다.** 자동 검사(CI)가 없으므로 실행한 명령과 결과를 적는다. 실행하지 못한 것은 못 했다고 적는다.
- **머지 전에 `main`을 반영하고 다시 검증한다.**
- **push는 사람이 요청할 때만 한다.**

## 이름

| 대상 | 형식 | 예 |
|---|---|---|
| 브랜치 | `종류/내용` | `feat/ocr-mlkit`, `fix/overlay-stop`, `test/korean-ocr-benchmark` |
| 커밋·PR 제목 | `[분류] 한국어 제목` | `[Add] ML Kit OCR 엔진 연결` |

분류는 `Add/Update/Remove/Docs/Test/Config/Improve/Refactor/Fix` 중 하나다. 커밋 본문 형식은 `.agents/skills/prepare-commit/SKILL.md`를 따른다.

## 리뷰

팀장의 승인이 필요한 PR은 다음을 바꾼 경우다. 나머지는 검증 결과를 적고 작성자가 머지한다.

- `android/app/src/main/java/com/barohelp/app/engine/`: 엔진 입출력 계약
- `android/app/src/main/java/com/barohelp/app/session/`: 세션과 안전 검사
- `AndroidManifest.xml`의 권한과 서비스 선언
- 도움 허용 대상(`targets`)
- 새 의존성 추가
- 화면·음성 데이터의 저장이나 외부 전송

리뷰는 코드 스타일보다 계약 변경, 측정 수치와 평가 방법, 실제 동작, 개인정보 처리를 본다.

## 저장소에 올리지 않는 것

모델 가중치, 음성 녹음, 앱 화면 캡처, 평가 원본 데이터, 개인정보, API 키는 올리지 않는다. 로컬에서는 Git 제외 경로 `artifacts/`에 두고, 팀 공유 위치는 확인 필요다.

## 역할

2026-11-02 팀 회의에서 세 역할로 나눴다. 앱 담당은 팀장이다.

| 역할 | 맡는 일 | 주요 위치 |
|---|---|---|
| 앱 (팀장) | 세션, 화면, 오버레이, 접근성, 코레일톡 화면 판단과 규칙 실행(열차·좌석 선택·클릭·결과 확인), 엔진 연결, 계약 관리, 리뷰 | `session/`, `ui/`, `overlay/`, `accessibility/`, `engine/` |
| OCR·음성 모델 | OCR(ML Kit)로 글자·좌표 인식, 음성 인식(STT), 음성 출력(TTS), 평가셋, 실측 | 엔진 구현과 별도 실험 폴더 |
| AI | 모델 실행(LiteRT + Gemma 4 E2B), 프롬프트 튜닝, 자연어 요청을 예약 조건으로 해석 | 요청 해석 엔진 구현과 별도 실험 폴더 |

성능 측정의 기준 기기는 최소 사양인 갤럭시 S23이다.

역할이 만나는 곳은 다음과 같이 나눈다. 입출력 계약은 [AI 연결 안내](projects/baro-help/guide/ai-integration.md)와 [OCR·음성 연결 안내](projects/baro-help/guide/ocr-speech-integration.md)를 따른다.

- **코레일톡 절차:** AI는 자연어 요청을 예약 조건으로 바꿔 반환한다. 조건 확인, 화면별 판단, 열차·좌석 선택, 클릭, 결과 확인은 앱의 규칙 코드가 맡는다. AI는 정상 흐름에서 클릭 대상이나 좌표를 반환하지 않는다.
- **OCR:** 이미지에서 글자와 좌표를 내는 엔진은 OCR·음성이 맡는다. 캡처, 화면 식별, 인식 결과 해석, 강조 연결은 앱이 맡는다.
- **음성:** STT·TTS 엔진은 OCR·음성이 맡는다. 마이크 권한, 읽을 문장, 호출·취소 시점은 앱이 정한다.
- **엔진 연결:** 각 담당은 계약에 맞는 엔진 구현과 의존성·준비 조건, 입출력 예시, 실측 결과를 넘긴다. 앱 담당이 빌드별 구성에 연결한다.
- **`engine/` 인터페이스:** 앱이 관리하고, 변경은 해당 담당과 PR에서 합의한다.

앱 구조는 [아키텍처 설명](projects/baro-help/guide/architecture.html)에서 확인한다.
