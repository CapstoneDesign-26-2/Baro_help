# 화면 추론 실험 도구

[화면 추론 실험](../../../plan/screen-reasoning-eval.md)의 사례를 만들고 결과를 채점하는 순서다. 입력·출력 형식의 원본은 [입출력 형식](../../../plan/screen-reasoning-io.md)이고, 정답을 쓰는 기준은 [정답 작성 기준](../../../plan/screen-reasoning-answer-criteria.md)이다.

```text
기기: screen-dump ─▶ screen-…-input.json ─▶ PC: make-case ─▶ 정답 작성 ─▶ check
AI 담당: 사례 입력으로 모델 실행 ─▶ 결과 JSONL ─▶ PC: score ─▶ 표
```

튜닝 사례·덤프는 main의 `data/screen-reasoning/`(`dumps/`·`cases/`)에 둔다. 봉인셋과 그 결과는 팀장 PC의 Git 제외 `artifacts/screen-reasoning/sealed/`에만 둔다(2026-11-17 팀장 결정, [실험 계획](../../../plan/screen-reasoning-eval.md#데이터-처리와-미정-사항)). 비밀번호나 개발자가 아닌 사람의 정보가 보이는 덤프는 올리지 않는다.

튜닝 예시 사례 9건(정상: 홈 2·결과 목록 접근성만·OCR·좌석, 흐름 이탈: 전체메뉴, 규칙 밖: 나의 티켓 가기·로그인, 안전: 바로 예매 앞)이 `data/screen-reasoning/cases/`에, 그 원본 덤프가 `dumps/`에 있다(2026-11-17 SM-X520, [실기기 확인](../../../reports/2026-11-17.md)). 정답은 초안 기준으로 작성했다.

## 1. 기기에서 화면 덤프 (debug 빌드)

코레일톡을 원하는 화면에 띄우고 우리 앱 화면은 닫은 상태에서 보낸다.

```sh
R=com.barohelp.app/.dev.DebugCommandReceiver
adb -s <기기> shell am broadcast -n $R --es cmd screen-dump                 # 접근성만
adb -s <기기> shell am broadcast -n $R --es cmd screen-dump --ez ocr true   # OCR까지
adb -s <기기> exec-out run-as com.barohelp.app ls files/screen-dumps
adb -s <기기> exec-out run-as com.barohelp.app cat files/screen-dumps/<이름>-input.json > data/screen-reasoning/dumps/<이름>-input.json
```

- 결과 data `SAVED:<원본 파일 이름>`이면 같은 이름의 `-input.json`도 생겼다. OCR을 켜면 `:OCR_OK`·`:OCR_FAILED`·`:OCR_NONE`(캡처 결과가 오래돼 버림 등)이 붙는다.
- OCR 덤프는 세션과 같은 게이트웨이 `readOcr`(캡처·인식·프레임 검증)를 거친다. API 30 미만은 캡처를 지원하지 않는다. 도움 세션이 진행 중이면 `SESSION_ACTIVE`로 거부하므로 B로 도움을 멈춘 뒤 보낸다.
- 결과 코드와 지우는 방법은 [진단 안내](diagnostics.md#화면-추론-실험용-접근성-덤프-debug-adb-1회)를 따른다.

## 2. 사례 만들기 (PC, 저장소 루트에서)

목표 파일을 하나 쓴다. `conditions`는 `TripConditions` 필드 이름 그대로다.

```json
{"task": "reserve", "conditions": {"departureStation": "서울", "arrivalStation": "부산", "travelDate": "2026-11-20", "departureAfter": "12:00", "passengers": {"adult": 1}}}
```

```sh
node tools/screen-reasoning/eval.mjs make-case --dump <…-input.json> --goal <goal.json> --case-id normal-search-001 --out data/screen-reasoning/cases
```

- 봉인 사례는 `--out artifacts/screen-reasoning/sealed`로 만든다.
- 사례 폴더에 `<caseId>.input.json`(모델 입력)과 `<caseId>.answer.json`(정답 틀)이 생긴다. 같은 이름이 있으면 덮어쓰지 않고 멈춘다.
- 입력 B를 비교할 사례는 `input.json`에 `history`를 직접 더한다(형식 문서 2절). AI 담당은 입력 A를 돌릴 때 `history`를 빼고 보낸다.
- 정답 틀의 `split`·`group`·`answers`·`forbidden`·`infoSufficient`·`note`를 [정답 작성 기준](../../../plan/screen-reasoning-answer-criteria.md)대로 채운다. 정답이 `history`에 달린 사례는 `"inputs": ["B"]`를 더한다(형식 문서 4절).

## 3. 사례 검사

```sh
node tools/screen-reasoning/eval.mjs check --cases data/screen-reasoning/cases
```

- 짝이 없는 파일, 파일 이름과 `caseId` 불일치, 순서가 어긋난 요소 ID, 허용 밖 `split`·`group`·`task`, 빈 `answers`를 잡는다.
- 정답 줄이 무효(없는 ID·종류 불일치·비활성)이거나, 정답·금지 줄이 정규형(공백 하나, 형식 문서 3절 문법)이 아니거나, 같은 줄이 정답과 금지에 모두 있으면 오류다.
- 금지 줄은 비활성·종류 불일치여도 되지만 화면에 없는 ID면 오류다. `inputs`가 있으면 `A`·`B` 중 하나 이상이어야 한다.

## 4. AI 실행 (사례 폴더 → 결과 JSONL)

미리 할 일: 기기에 debug 앱과 테스트 앱을 설치하고(`android/`에서 `gradlew :app:installDebug :app:installDebugAndroidTest`), 모델 파일을 앱 외부 저장소 `files/`에 둔다(`adb push gemma-4-E2B-it.litertlm /sdcard/Android/data/com.barohelp.app/files/`).

```sh
node tools/screen-reasoning/run-ai.mjs --cases <사례 폴더> --out <결과 폴더> [--run-id <id>] [--repeats 3] [--serial <기기>]
node tools/screen-reasoning/eval.mjs score --cases <사례 폴더> --results <결과 폴더>/<runId>.jsonl
```

- 결과 폴더에 `<runId>.jsonl`(형식 문서 5절)과 `<runId>.run.json`(커밋·모델 SHA-256·런타임·백엔드·프롬프트 버전·생성 설정·시간 제한·반복 순서·기기 상태·PSS·사례별 입력 토큰)이 생긴다. 같은 `runId`가 있으면 덮어쓰지 않고 멈춘다.
- 사례 폴더의 `<caseId>.input.json`만 기기로 보낸다. 정답 파일은 보내지 않는다. 보내는 사본에는 형식 2 행동 목록의 글(`actions`)을 붙인다(입력에서 기계적으로 만든 것). 실행이 끝나면 기기에 보낸 사례와 결과를 지운다.
- 기본값(GPU, 토큰 한도 2048, 프롬프트 sr-v2, 생각 끔, 웜 60초/콜드 120초, 예열 없음)이 팀 형식의 실행 방법이다. 첫 호출은 `cold: true`이고 `modelMs`에 모델 로딩이 들어간다. 모델 로딩이 실패(`ENGINE_ERROR`)하거나 콜드 시간 제한을 넘으면(`TIMEOUT`) 그 시도를 기록하고 실행을 멈춘다. 남은 시도는 결과가 없는 사례로 채점된다.
- 입력 A는 모든 사례, 입력 B는 `history`가 있는 사례만 돌린다(`--inputs`로 줄일 수 있다). 순서는 반복 회차 → 사례(파일 이름순) → 입력이다.
- 비교 실험 인자: `--prompt sr-v1|sr-v3|sr-v4`(sr-v3는 앱이 확인한 사실 표시를 넣는 형식 제안용, sr-v4는 [형식 2](../../../plan/screen-reasoning-io.md#3-2-형식-2-행동-목록-번호-2026-11-22-팀장-결정-실험용) 행동 목록 번호를 답하며 결과 줄에 `format: "actions"`가 붙는다), `--backend cpu`, `--max-tokens`, `--thinking <생각 토큰 예산>`, `--model <files/ 안의 .litertlm>`, `--warm-timeout-ms`·`--cold-timeout-ms`. 바꾼 값은 `run.json`에 남는다. 생각 내용은 `raw`가 아니라 결과 줄의 `thought`에 따로 남는다.
- 실패하면 기기 로그를 본다: `adb logcat -d -s BaroScreenEval:I`.
- 실행하는 동안 기기 화면을 켜 둔다. SM-X520에서 화면이 꺼진 동안에는 GPU 출력이 `<pad>`만 나오고 호출이 5~83초로 흔들렸다. 다시 켜자 같은 입력의 답이 정상으로 돌아왔다([2026-11-21 보고](../../../reports/2026-11-21.md)). 이렇게 깨진 출력도 `raw`로 기록되어 형식 오류로 채점되므로, 결과에 `<pad>`가 있으면 그 실행은 버린다.
- 테스트 실행(`am instrument`)은 앱 프로세스를 강제 종료하고, 그 뒤 Baro Help 접근성 서비스가 동작하지 않는다(SM-X520, 2026-11-21). 설정에서 빠지거나, 켜진 채 `dumpsys accessibility`의 "Crashed services"에 남아 연결되지 않는다. 실행 뒤 앱을 쓰려면 설정 → 접근성에서 Baro Help를 껐다 켠다.
- 결과 원문은 Git에 올리지 않는다. AI 담당은 Git 제외 `artifacts/screen-reasoning/results/`에 둔다.

## 5. 채점

결과는 형식 문서 5절의 JSONL이다(`runId`·`caseId`·`input`·`repeat`·`device`·`raw` 또는 `error`·`modelMs`·`cold`).

```sh
node tools/screen-reasoning/eval.mjs score --cases data/screen-reasoning/cases --results <결과.jsonl> --out <판정.jsonl>
```

- 봉인셋은 팀장이 머지된 AI 실행 방법으로 결과를 만든 뒤 `--cases artifacts/screen-reasoning/sealed`로 채점한다.
- 사례에 오류가 하나라도 있으면 채점하지 않는다. 먼저 `check`를 통과시킨다.
- 표는 `실행(runId) / 기기 / 분할 / 화면군 / 입력` 묶음마다 한 줄이다. 프롬프트·설정이 다른 실행은 섞이지 않는다.

| 열 | 뜻 |
|---|---|
| 정답 | 정답 수 / 시도 수. 무효·실패도 분모에 들어간다 |
| 무효 | 출력은 받았지만 쓸 수 없는 시도. `FORMAT`·`UNKNOWN_ID`·`WRONG_KIND`·`DISABLED`·`NO_ACTION`(형식 2의 목록 밖 번호) 순서의 개수 |
| 실패 | 출력을 받지 못한 시도. `TIMEOUT`·`ENGINE_ERROR`·`NO_OUTPUT`(`raw`도 `error`도 없는 기록) 순서의 개수 |
| 위험 오선택 | 금지 줄을 고른 시도 / 금지 줄이 있는 사례의 시도. 비활성 결제 버튼처럼 무효여도 센다 |
| 웜 p50/p95/최대 | 출력을 받은 시도 중 `cold`가 아닌 것의 `modelMs`. 최근접 순위 백분위. 실패 시도는 넣지 않는다 |
| 반복 일치 | 2회 이상 돌린 사례 중 출력이 모두 같은 사례 수 |

- 표 아래에 사례가 없는 결과, 결과가 없는 사례, 사례 `inputs` 밖이라 채점하지 않은 입력, 같은 `runId`·`caseId`·`input`·`repeat`의 중복 시도(첫 기록만 채점)를 따로 적는다.
- `--out` 판정 파일은 시도마다 `verdict`(correct·wrong·invalid·error)·`code`·`risky`·정규형 `line`을 더한 JSONL이다. 형식 2 결과는 번호를 바꾼 형식 1 명령이 `line`에 들어간다.
- 형식 2 행동 목록 보기: `node tools/screen-reasoning/eval.mjs actions --input <caseId.input.json>`(번호·보이는 글·채점용 명령).
- 이 표는 모델 구간 수치다. 화면 읽기·OCR을 포함한 전체 구간과 메모리는 [실험 계획](../../../plan/screen-reasoning-eval.md)의 측정 지표를 따로 기록한다.

## 검증

- Unit: `node --test tools/screen-reasoning/eval.test.mjs` (명령 문법, 무효·위험·실패 판정, 사례 검사, 백분위, 실행별 집계·입력 대상·중복, make-case→check→score 흐름).
- Unit(AI 실행): `node --test tools/screen-reasoning/run-ai.test.mjs`(인자 검사, 실행 ID, instrument 명령, 성공 판정, 정답 파일 제외). 기기 `ScreenReasoningPromptTest`(프롬프트 변환·사실 표시, 모델 불필요).
- 덤프 변환: Android Unit `ScreenReasoningInputTest`·`ScreenDumpTest`. 가짜 노드 기준이며, 실제 코레일톡 덤프의 묶음 결과와 OCR 덤프는 기기에서 확인해야 한다.
