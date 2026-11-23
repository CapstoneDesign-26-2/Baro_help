# STT 고정 평가의 정답 구간 정의

## 용도·출처

이 문서는 이슈 #20의 STT 내용 오류 분석을 위한 **후속 평가 준비 자료**다. 기존 고정 8회의 정답을 바꾸지 않고 구간 주석을 정의했다. 실행 가능한 fixture, 분류기 호출, 새 발화 평가를 구현한 것은 아니다. 실제 전사·녹음·화면 원본은 포함하지 않는다.

- 정답·회차 기준: [PR #29의 고정 평가 계획, 커밋 7e315e3](https://github.com/CapstoneDesign-26-2/Baro_help/blob/7e315e39c68fca5dcaca2d05b82d51e8877cf99b/docs/plan/stt-fallback-evaluation.md). 당시 실행에 사용한 로컬 run-case.ps1의 accepted·순서도 대조한다.
- 구간 형식 기준: [PR #30의 분류 함수 안내, 커밋 84b3ff7](https://github.com/CapstoneDesign-26-2/Baro_help/blob/84b3ff7d17d54510e9958b268c366e52800d61c2/docs/projects/baro-help/guide/stt-error-classification.md). 2026-11-22 확인 시 PR #29·#30 모두 미머지다. main에 연결됐다고 해석하지 않는다.
- 이번 작업의 범위·검증: [정답 구간 계획](../../../plan/stt-reference-spans.md). 숫자 대안은 기존에 허용한 것만 유지하며 결과를 본 뒤 추가하지 않는다.

## 회차와 정답 대안

정답 ID는 아래 표를 짧게 연결하기 위한 문서용 이름이다. 새로운 평가 spec 필드나 제품 API가 아니다. 반복 회차는 같은 정답 정의를 공유하되 실제 발화는 별개다. 입력은 발화 15초·무발화 5초, 순서는 기존 Greedy 기준선과 비교 후보 중 누가 먼저 실행되는지를 뜻한다. 이번에는 녹음을 실행하지 않는다.

| caseId | inputKind | 정답 ID(허용 순서) | 실행 순서 |
|---|---|---|---|
| nf-am-1 | speech | am-word, am-digit | 기준선 먼저 |
| nf-am-2 | speech | am-word, am-digit | 후보 먼저 |
| nf-pm-1 | speech | pm-word, pm-digit | 기준선 먼저 |
| nf-pm-2 | speech | pm-word, pm-digit | 후보 먼저 |
| nf-station-1 | speech | station | 기준선 먼저 |
| nf-yes-1 | speech | yes | 후보 먼저 |
| nf-count-1 | speech | count-word, count-digit | 기준선 먼저 |
| nf-silence-1 | silence | 없음 | 후보 먼저 |

## 정답과 정규화 문자열

기존 SttContentProbe.normalized는 공백을 제거하고 끝의 `. ! ? 。 ！ ？`만 제거한다. 숫자·철자·동의어를 바꾸지 않는다. 아래 정답의 공백은 모두 일반 공백이고 끝 문장부호는 없다. 길이와 위치는 **정규화 후 UTF-16 코드 단위**로 계산한다.

| 정답 ID | 허용 정답 | 정규화 문자열 | 길이 |
|---|---|---|---|
| am-word | 내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘 | 내일오전아홉시반이후서울에서부산가는기차표찾아줘 | 24 |
| am-digit | 내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘 | 내일오전9시반이후서울에서부산가는기차표찾아줘 | 23 |
| pm-word | 내일 오후 두 시 이후 서울에서 부산 가는 기차표 찾아줘 | 내일오후두시이후서울에서부산가는기차표찾아줘 | 22 |
| pm-digit | 내일 오후 2시 이후 서울에서 부산 가는 기차표 찾아줘 | 내일오후2시이후서울에서부산가는기차표찾아줘 | 22 |
| station | 모레 서대전에서 광주송정 가는 기차표 찾아줘 | 모레서대전에서광주송정가는기차표찾아줘 | 19 |
| yes | 네 | 네 | 1 |
| count-word | 두 명 | 두명 | 2 |
| count-digit | 2명 | 2명 | 2 |

## 구간 좌표

`start`는 포함, `endExclusive`는 미포함이다. 0부터 시작하고 같은 정답 안에서 겹치지 않는다. 지정한 문자열이 해당 위치에 정확히 있는지 확인한다. 역 이름은 조사 없이 이름만, TIME은 ‘반’을 포함한 시각 표현 전체, PASSENGERS는 인원 단위 ‘명’까지 지정한다.

| 정답 ID | field | start | endExclusive | 예상 문자열 |
|---|---|---|---|---|
| am-word | AM_PM | 2 | 4 | 오전 |
| am-word | TIME | 4 | 8 | 아홉시반 |
| am-word | RELATION | 8 | 10 | 이후 |
| am-word | ORIGIN | 10 | 12 | 서울 |
| am-word | DESTINATION | 14 | 16 | 부산 |
| am-digit | AM_PM | 2 | 4 | 오전 |
| am-digit | TIME | 4 | 7 | 9시반 |
| am-digit | RELATION | 7 | 9 | 이후 |
| am-digit | ORIGIN | 9 | 11 | 서울 |
| am-digit | DESTINATION | 13 | 15 | 부산 |
| pm-word | AM_PM | 2 | 4 | 오후 |
| pm-word | TIME | 4 | 6 | 두시 |
| pm-word | RELATION | 6 | 8 | 이후 |
| pm-word | ORIGIN | 8 | 10 | 서울 |
| pm-word | DESTINATION | 12 | 14 | 부산 |
| pm-digit | AM_PM | 2 | 4 | 오후 |
| pm-digit | TIME | 4 | 6 | 2시 |
| pm-digit | RELATION | 6 | 8 | 이후 |
| pm-digit | ORIGIN | 8 | 10 | 서울 |
| pm-digit | DESTINATION | 12 | 14 | 부산 |
| station | ORIGIN | 2 | 5 | 서대전 |
| station | DESTINATION | 7 | 11 | 광주송정 |
| count-word | PASSENGERS | 0 | 2 | 두명 |
| count-digit | PASSENGERS | 0 | 2 | 2명 |

- 고유 정답 8개·구간 24개다. 반복 회차까지 펼치면 발화 7회에 정답 대안 12개·구간 44개가 연결된다. 이는 음성 평가 시도 수나 정확도 표본 수를 늘린 것이 아니다.
- am-word와 am-digit은 길이가 달라 RELATION·ORIGIN·DESTINATION 위치도 다르다. 한 대안의 위치를 다른 대안에 재사용하지 않는다.
- 내일·모레, 조사, 가는·기차표·찾아줘는 지정하지 않고 OTHER로 남긴다. 날짜 field를 새로 만들거나 AI의 조건 해석 결과로 구간을 보정하지 않는다.
- yes는 구간이 없는 정답이며 모든 위치가 OTHER다. ‘네’의 정확한 전체 문장 일치는 유지한다. 입력에 없는 역·시각·인원 구간을 만들지 않는다.
- 무발화는 accepted 빈 목록이다. 분류기의 Reference 목록은 1개 이상이어야 하므로 이 회차는 구간 분류를 호출하지 않고 기존 TEXT/EMPTY/ERROR·unexpectedText 방식으로 따로 집계한다. 무발화를 정답 ‘없음’이나 빈 문자열 Reference로 바꾸지 않는다.

## 후속 연결 시 확인할 것

1. 위 정의를 실행 가능한 fixture로 옮길 때 정규화는 기존 함수를 재사용한다. 각 숫자 대안의 위치·예상 문자열·겹침을 Unit으로 검증한다. 이 문서만으로 해당 Unit을 통과했다고 기록하지 않는다.
2. 기존 전체 문장 matches를 유지하고 구간 결과를 보조 진단으로 추가한다. ‘두 역명이 포함됨’만으로 역명 외 오류를 특정하거나, AMBIGUOUS의 빈 집계를 오류 없음으로 해석하지 않는다.
3. 실제 전사는 메모리에서만 비교하고 고정 field·편집 수·상태만 남긴다. 기존 4/7 결과의 원문은 보존되지 않았으므로 이번 주석으로 과거 불일치를 소급 분류하지 않는다.
4. 말끝 표식과 새 고정 발화 비교는 별도 구현·기기 검증으로 진행한다. 이번 작업은 STT 오인식 개선이나 이슈 #20 전체 완료의 증거가 아니다.
