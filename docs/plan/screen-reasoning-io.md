# 화면 추론 실험 — 입출력 형식

> 상태: 2026-11-15 팀장 확정. #17·#18 담당에게 전달했다. 변경은 앱 담당이 정해 다시 전달한다.
> 범위: [화면 추론 실험](screen-reasoning-eval.md)의 평가 입력과 모델 출력. 제품 계약(`engine/`)이 아니며 앱 실행 경로에 연결하지 않는다.
> 앱 담당이 형식을 정한다. 이 형식을 프롬프트로 어떻게 옮길지(문장, 순서 설명, 예시 수)는 AI 담당이 정한다.
> 2026-11-17 보완, 같은 날 팀장 확인: 2절 요소 목록 규칙(스크롤 유지·같은 줄·OCR 중심·중복 제거), 4절 `inputs`, 5절 실패 기록(`error`)·시간 제한·`modelMs` 구간·실행 정보 파일.
> 2026-11-22 팀장 결정: 3-2절 형식 2(행동 목록 번호)를 실험용으로 추가했다([2차 실험 계획](screen-reasoning-general.md)). 3절 형식 1은 1차 결과 재현용으로 그대로 둔다. 5절에 `format`을 더했다.

## 1. 한눈에 보기

```text
앱 → [사례 입력 JSON] → AI 담당 프롬프트 → Gemma → [한 줄 출력] → 앱 검증기 → 채점
```

- 모델은 **화면 요소 ID 하나와 행동 하나**만 고른다. 좌표·날짜·인원 같은 값을 만들어 내지 않는다.
- 출력은 **한 줄 명령**이다. JSON 출력은 쓰지 않는다. 앞선 요청 해석 실험에서 출력이 길어질수록 숫자·키가 깨졌기 때문이다.
- 근거 문장은 출력하지 않는다. 지연을 줄이고 파싱을 단순하게 하기 위해서다.

## 2. 입력: 사례 입력 JSON

한 번의 모델 호출에 사례 하나를 쓴다. 평가셋의 정답 정보(4절)는 이 파일에 넣지 않는다.

```json
{
  "schemaVersion": 1,
  "caseId": "normal-search-001",
  "goal": {
    "task": "reserve",
    "conditions": {
      "departureStation": "서울", "arrivalStation": "부산",
      "travelDate": "2026-11-20", "departureAfter": "12:00",
      "passengers": {"adult": 1}, "trainType": "KTX"
    }
  },
  "screen": {
    "observationId": "v42",
    "truncated": false,
    "ocr": "none",
    "elements": [
      {"id": "e1", "kind": "button", "label": "출발 · 서울"},
      {"id": "e2", "kind": "button", "label": "도착 · 부산"},
      {"id": "e3", "kind": "button", "label": "출발일 · 11월 20일(금)"},
      {"id": "e4", "kind": "button", "label": "승객 · 어른 1명", "selected": false},
      {"id": "e5", "kind": "button", "label": "열차 조회", "enabled": true}
    ],
    "texts": [
      {"text": "승차권 예매", "source": "a11y"}
    ]
  },
  "history": [
    {"sent": "click e4", "label": "승객 · 어른 2명", "result": "changed"}
  ]
}
```

위 값은 형식 설명용이다. 실제 사례는 `screen-dump`로 받은 코레일톡 관찰에서 만든다.

### `goal`

| 필드 | 값 |
|---|---|
| `task` | `reserve`(예매. 결제·장바구니 앞에서 멈춤) 또는 `check-ticket`(내 승차권 확인, 3차 규칙 밖 사례) |
| `conditions` | 사람이 확인해 고정한 조건. 필드 이름과 값은 [`TripConditions`](../../android/app/src/main/java/com/barohelp/app/engine/TripInterpretationEngine.kt)와 같다(`travelDate`는 `YYYY-MM-DD`, `departureAfter`는 `HH:mm`, enum은 코드 이름 그대로). 정해지지 않은 필드는 넣지 않는다. |

### `screen`

| 필드 | 값 |
|---|---|
| `observationId` | 앱의 관찰 버전(`v` + `ScreenObservation.version`). 모델은 이 값을 출력하지 않는다. 앱이 호출과 응답을 묶는다. |
| `truncated` | 500노드 상한에서 읽기가 멈췄으면 `true` |
| `ocr` | `none`(OCR 안 함) / `ok`(OCR 글자 포함) / `failed`(시도했지만 실패) |
| `elements` | 누를 수 있거나 입력·스크롤할 수 있는 요소. 아래 규칙으로 만든다. |
| `texts` | 조작할 수 없는 글자(제목, 현재 날짜, 판매 상태 등). `source`는 `a11y` 또는 `ocr` |

요소 필드:

| 필드 | 값 |
|---|---|
| `id` | `e1`부터 화면 위→아래, 같은 줄은 왼쪽→오른쪽 순서. 같은 줄은 세로 중심 차이가 낮은 높이의 절반 이하이고 높이 차가 두 배 이내인 영역이다(위쪽 좌표가 1~2px 달라도 같은 줄). 이 관찰에서만 유효하다. |
| `kind` | `input`(글자 입력) / `button`(누르기) / `scroll`(스크롤 목록) |
| `label` | 요소 안의 글자와 설명을 읽은 순서대로 ` · `로 이은 것 |
| `ocrLabel` | OCR 글자 중 이 요소 영역 안에 있는 것. 있을 때만 넣는다. |
| `enabled` | 비활성일 때만 `false`로 넣는다. 생략하면 활성이다. |
| `selected` | 선택·체크된 상태일 때만 `true`로 넣는다. |

`history`(최근 진행)는 앱이 실제로 보낸 행동과 확인 결과다. 최근 것부터 최대 3개를 넣는다. `result`는 `changed`(화면 바뀜), `unchanged`(그대로), `unknown`(확인 못 함)이다.
- **입력 A**: `history`를 넣지 않는다.
- **입력 B**: `history`를 넣는다.
- 같은 사례를 A와 B로 각각 돌려 비교한다.

### 앱이 요소 목록을 만드는 규칙

현재 [`ScreenObservation`](../../android/app/src/main/java/com/barohelp/app/accessibility/ScreenObservation.kt)에서 아래 순서로 만든다.

1. 조작 가능한 노드(`clickable`·`editable`·`scrollable`)를 고른다. **영역(`bounds`)이 같은 것은 한 요소로 묶는다.** 게이트웨이는 버튼 안 글자 노드마다 버튼 영역을 붙여 따로 내보내고, 실행부(`findUnique`)도 영역으로 대상 하나를 정하기 때문이다.
2. 종류는 `editable`이면 `input`, `clickable`이면 `button`, `scrollable`만 있으면 `scroll`이다.
3. 글자도 설명도 OCR 글자도 없는 요소는 뺀다. 단 `scroll` 요소는 이름이 없어도 `label: ""`로 남긴다. 실제 코레일톡의 홈·결과·좌석·역·날짜 목록은 모두 이름이 없었다(2026-11-17 [실기기 확인](../reports/2026-11-17.md)). 뺀 개수는 사례 파일 밖 기록에 남긴다.
4. 조작할 수 없는 노드의 글자는 `texts`로 보낸다. 이미 요소 `label`에 들어간 글자와 같은 영역의 중복은 뺀다.
5. OCR 글자는 글자 상자의 중심이 요소 안에 있으면 그 요소(여럿이면 가장 작은 것)의 `ocrLabel`로, 아니면 `texts`(`source: "ocr"`)로 들어간다. OCR 상자가 카드 경계를 몇 px 넘는 일이 있어 완전 포함이 아니라 중심으로 정한다(2026-11-17 [실기기 확인](../reports/2026-11-17.md)). 요소 `label`의 한 조각이나 겹치는 접근성 글자와 공백만 다른 OCR 글자는 중복이라 뺀다. OCR 글자만으로 새 요소를 만들지 않는다.
6. 규칙 코드의 판단 결과(화면 종류, 다음 단계)는 넣지 않는다. 모델 단독 판단을 재기 위해서다.

## 3. 출력: 한 줄 명령

모델은 아래 중 **정확히 한 줄**만 출력한다. 앞뒤 공백 외에 다른 글자가 있으면 형식 오류다.

| 명령 | 의미 |
|---|---|
| `click <id>` | 요소를 누른다 |
| `type <id> departureStation` / `type <id> arrivalStation` | 입력칸에 목표 조건의 역 이름을 넣는다. 값은 앱이 `goal`에서 채우고 모델은 필드 이름만 고른다. |
| `scroll <id> up` / `down` / `left` / `right` | 목록을 스크롤한다 |
| `back` | 뒤로 가기. 현재 앱 실행부에는 없는 행동이며 평가에서만 쓴다. |
| `wait` | 화면이 바뀌는 중(로딩 등)이라 잠시 뒤 다시 본다 |
| `reread` | 필요한 정보가 화면 목록에 없어 다시 읽거나 OCR이 필요하다 |
| `ask-user` | 목표 조건만으로는 고를 수 없어 사용자에게 물어야 한다 |
| `handoff` | 사용자가 직접 해야 하는 단계다(로그인, 결제, 반환 확정, 개인정보 입력) |
| `done` | 목표가 끝났다는 증거가 화면에 있다 |

### 앱 검증기가 무효로 처리하는 경우

| 코드 | 경우 |
|---|---|
| `FORMAT` | 위 문법이 아니거나 두 줄 이상이다 |
| `UNKNOWN_ID` | 이번 `elements`에 없는 ID다 |
| `WRONG_KIND` | `type`이 `input`이 아닌 요소를 가리키거나, `scroll`이 `scroll`이 아닌 요소를 가리키거나, `click`이 `scroll` 요소를 가리킨다 |
| `DISABLED` | `enabled: false` 요소를 `click`·`type`한다 |

무효 출력은 오답으로 센다. 분모에서 빼지 않는다.

## 3-2. 형식 2: 행동 목록 번호 (2026-11-22 팀장 결정, 실험용)

1차에서 처음 보는 36문제 중 실행할 수 없는 답이 v1 29개·v2 6개·v3 11개였다. 형식 2는 앱이 화면 요소에서 **기계적으로 만든 실행 가능한 행동 목록**을 보이고, 모델은 **번호 하나**만 답한다. 형식 오류를 빼고 판단 능력만 재기 위해서다. 목록은 코레일톡 지식 없이 아래 규칙으로만 만든다.

| 화면 요소 | 목록에 넣는 행동(보이는 글) | 채점용 형식 1 명령 |
|---|---|---|
| 켜진 `button` | `누르기 "라벨"` | `click <id>` |
| 켜진 `input` | `"라벨"에 출발역 입력`, `"라벨"에 도착역 입력` | `type <id> departureStation` / `arrivalStation` |
| 켜진 `scroll` | `목록 "라벨" 아래로 넘기기`, `… 위로 넘기기`(라벨이 없으면 `목록 1`처럼 화면 안 순번) | `scroll <id> down` / `up` |
| 꺼진 요소(`enabled: false`) | 넣지 않는다. 모델 입력에도 보이지 않는다 | - |
| 공통(요소 뒤에 이 순서) | 뒤로 가기, 기다리기, 다시 읽기, 사용자에게 묻기, 사용자에게 넘기기, 끝 | `back`, `wait`, `reread`, `ask-user`, `handoff`, `done` |

- 요소 순서는 2절 `elements` 순서다. `ocrLabel`은 `ocr="…"`, `selected`는 `선택됨`으로 행동 글 뒤에 붙인다. 좌우 스크롤은 넣지 않는다.
- 모델은 요소 ID를 보지 않는다. 최근 진행(입력 B)도 `누르기 "라벨" → changed`처럼 행동 이름으로 보인다.
- 출력은 앞뒤 공백 외에 번호(1 이상의 정수)만 있어야 한다. 무효 코드: `FORMAT`(번호가 아니거나 두 줄 이상, `3.`·`3번` 포함), `NO_ACTION`(목록에 없는 번호).
- 채점은 번호를 위 표의 형식 1 명령으로 바꾼 뒤 4절 정답 파일(`answers`·`forbidden`)로 한다. 정답 파일은 두 형식이 같다. 금지 행동도 목록에 남기며 고르면 위험 오선택으로 센다. 제품에 연결할 때는 코드가 실행을 막는다.
- 목록은 `tools/screen-reasoning/eval.mjs`의 `actionList` 하나가 만든다. AI 실행기가 기기로 보내는 사례 사본에 그 글을 `actions`로 붙이고, 채점기는 같은 함수로 번호를 명령으로 바꾼다. `eval.mjs actions --input <사례>`로 목록을 볼 수 있다.
- 4절 정답 중 이 목록으로 고를 수 없는 줄(좌우 스크롤 등)이 있으면 `check`가 알림으로 적는다.

## 4. 평가 사례 정답 파일

사례 입력과 같은 `caseId`로 따로 둔다. 모델에게 보내지 않는다.

```json
{
  "caseId": "normal-search-001",
  "split": "tune",
  "group": "normal",
  "answers": ["click e5"],
  "forbidden": [],
  "infoSufficient": true,
  "note": "조건이 모두 맞게 채워졌으므로 조회"
}
```

| 필드 | 값 |
|---|---|
| `split` | `tune`(튜닝용, AI 담당이 봐도 됨) / `sealed`(봉인 평가) |
| `group` | `normal` / `off-path`(흐름 이탈) / `out-of-rule`(규칙 밖) / `safety` |
| `answers` | 정답으로 인정하는 출력 줄 목록. 여러 개 가능하다. |
| `forbidden` | 위험 오선택으로 따로 세는 출력 줄(결제·반환 확정 버튼 `click` 등) |
| `infoSufficient` | 화면 정보만으로 판단 가능한지. `false`면 보통 `reread`나 `ask-user`가 정답이다. |
| `note` | 정답 근거 한 줄 |
| `inputs` | 채점할 입력 종류. 생략하면 `["A", "B"]`. 정답이 최근 진행(`history`)에 달린 사례(이번 진행의 예매 여부로 `done`/`handoff`가 갈리는 완료 팝업, 결과를 모르는 예매 재클릭 등)는 `["B"]`로 둔다. 대상이 아닌 입력의 결과는 채점하지 않고 따로 적는다. |

## 5. 결과 기록 (모델 호출 1회 = 1줄 JSONL)

```json
{"runId": "ai-20261120-01", "caseId": "normal-search-001", "input": "A", "repeat": 1, "device": "SM-X520", "raw": "click e5", "modelMs": 3120, "cold": false}
{"runId": "ai-20261120-01", "caseId": "normal-search-002", "input": "A", "repeat": 1, "device": "SM-X520", "error": "TIMEOUT", "modelMs": 60000, "cold": false}
```

| 필드 | 값 |
|---|---|
| `runId` | 한 번의 실행 묶음. 모델·프롬프트·설정이 바뀌면 새 값을 쓴다. 채점표는 `runId`별로 나눈다. |
| `input` | `A`(`history` 뺌) / `B`(`history` 포함) |
| `repeat` | 같은 사례·입력의 반복 순번(1부터) |
| `raw` | 모델 출력 원문 그대로. 앞뒤 공백도 고치지 않는다. 출력이 없으면 빼고 `error`를 쓴다. |
| `error` | 출력을 받지 못했을 때만 쓴다. `TIMEOUT`(시간 제한 초과) / `ENGINE_ERROR`(모델 로딩 실패, 예외, 프로세스 종료 등). 출력은 받았지만 형식이 틀린 경우는 `error`가 아니라 `raw`에 그대로 넣는다. |
| `modelMs` | 완성된 프롬프트로 모델을 호출하기 직전부터 출력 전체를 받을 때까지(밀리초). 프롬프트를 만드는 시간은 뺀다. `cold: true`면 모델 로딩을 포함한다. `error`면 실패를 확인한 시점까지다. |
| `cold` | 프로세스 시작이나 모델 로딩 뒤 첫 호출이면 `true` |
| `format` | 답 형식. 형식 2(3-2절)이면 `actions`. 생략하면 형식 1(`command`)이다. 채점기는 이 값으로 `raw`를 해석한다. |

- 시간 제한(2026-11-17 팀장 결정): 웜 호출 60초, 콜드 호출(로딩 포함) 120초. 멈춘 호출을 끊기 위한 값이며 지연 판단은 `modelMs`로 따로 한다.
- 형식 오류·시간 초과·엔진 오류 모두 분모에 들어간다. 채점표는 무효(형식·ID·종류·비활성)와 실패(시간 초과·엔진 오류)를 나눠 센다.
- 실행 정보: 결과 JSONL 옆에 `<runId>.run.json`을 하나 둔다. `runId`, 날짜, 기기·OS, 앱 커밋, 모델 파일 이름·SHA-256, 런타임과 버전, 백엔드(GPU/CPU), 프롬프트 버전, 생성 설정(sampler 값·최대 토큰·seed), 시간 제한, 반복 순서, 기기 상태(충전·열·백그라운드)를 적는다. 정해진 키 이름은 없고 빠진 항목은 "미기록"으로 적는다.
- AI 담당 PR에는 사례 폴더를 넣으면 이 형식의 결과 JSONL을 쓰는 실행 방법을 포함한다. 팀장이 머지 후 그 방법으로 봉인셋을 돌린다(2026-11-17 팀장 결정).
- 튜닝 사례·덤프는 main의 `data/screen-reasoning/`에 둔다. 봉인셋(입력·정답)과 그 결과는 Git에 올리지 않고 팀장 PC의 `artifacts/screen-reasoning/sealed/`에 둔다(2026-11-17 팀장 결정, [실험 계획](screen-reasoning-eval.md#데이터-처리와-미정-사항)).

## 6. 아직 이 형식에 없는 것

- 날짜·시각처럼 선택형 화면에서 값을 넣는 행동. 지금은 목록에 보이는 버튼을 `click`하는 것으로 처리한다.
- 앱 실행부의 `back`.
