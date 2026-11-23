# STT 평가기의 정답 구간 오류 진단

> PR 관리 정리(2026-11-23): 분류기·[분류 계약](stt-error-classification.md), [고정 정답 구간](stt-fixed-reference-spans.md), 첫 연결은 기존 #29에 통합했다. #30/#33은 대체 종료됐다. 통합 범위는 [계획](../../../plan/stt-pr-consolidation.md)을 따른다.

## 범위와 선행 구현

고정 평가의 전체 문장 일치를 유지하면서 오전/오후·시각·관계·출발역·도착역·인원·기타 문구의 편집 수를 함께 기록한다. Debug 전용 보조 진단이며 실제 전사를 수정하거나 AI 예약 조건으로 해석하지 않는다. 말끝 표식·디코더 변경·정확도 개선은 이번 구현에 포함하지 않는다.

착수 main은 `1612871`이다. PR #29의 평가기 `0b98daa`를 재사용하고 PR #30 `84b3ff7`의 SttErrorClassifier와 Unit 두 파일을 같은 내용으로 가져왔다. 정답 구간은 [PR #33의 고정 정의](https://github.com/CapstoneDesign-26-2/Baro_help/blob/92bf2bfacaa75655b374d7589c892564ee1e0d8b/docs/projects/baro-help/guide/stt-fixed-reference-spans.md)를 따른다. 선행 PR은 착수 시 미머지이며 이번 브랜치의 코드를 main 반영 완료로 읽지 않는다.

## 명시 실행

[기존 평가 spec](stt-content-evaluation.md)에 `referenceSet='fixed-eight-v1'`과 아래 회차의 조건을 지정한다. 알 수 없는 세트·회차와 입력 종류·정답 목록·비교 방식·녹음 길이·실행 순서가 다른 설정은 녹음 전에 거부한다. `referenceSet`을 생략하면 기존 임의 평가를 실행하며 `fieldErrors`와 `referenceSet`을 출력하지 않는다.

`nf-am-1` 실행 예시다. 다른 회차는 [정답과 회차별 실행 순서](stt-fixed-reference-spans.md#회차와-정답-대안)를 맞춘다. 발화는 15000ms, 무발화는 5000ms로 지정하고, 후보를 먼저 실행하는 회차는 `candidateFirst=$true`로 설정한다.

```powershell
$spec = @{
    referenceSet = 'fixed-eight-v1'
    caseId = 'nf-am-1'
    buildRef = (git rev-parse --short HEAD)
    inputKind = 'speech'
    comparison = 'greedy-no-fallback-v1'
    recordMs = 15000
    candidateFirst = $false
    accepted = @(
        '내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘',
        '내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘'
    )
}
if (git status --porcelain) { $spec.buildRef += '+dirty' }
$encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($spec | ConvertTo-Json -Compress)))
adb -s <기기> shell am instrument -w -r -e sttContentProbe true -e probeSpecBase64 $encoded -e class 'com.barohelp.app.speech.SttContentProbeDeviceTest#compareSameRecording' com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

| caseId | inputKind | 허용 정답 |
|---|---|---|
| nf-am-1, nf-am-2 | speech | 기존 오전 문장: 아홉 시 반 / 9시 반 두 대안 |
| nf-pm-1, nf-pm-2 | speech | 기존 오후 문장: 두 시 / 2시 두 대안 |
| nf-station-1 | speech | 모레 서대전에서 광주송정 가는 기차표 찾아줘 |
| nf-yes-1 | speech | 네 |
| nf-count-1 | speech | 두 명 / 2명 두 대안 |
| nf-silence-1 | silence | 빈 accepted 목록 |

정답의 정확한 문자열·순서는 고정 정의와 같다. 고유 정답 8개·구간 24개이며 반복 회차에 연결하면 대안 12개·구간 44개다. 원래 표본 수는 발화 7회·무발화 1회로 유지한다. 구간은 공백·끝 문장부호 정규화 후 UTF-16 반개구간이다. 날짜·조사·요청 끝말과 ‘네’는 OTHER이며 입력에 없는 조건을 추론하지 않는다.

## 결과

기존 results의 status/accepted/unexpectedText/termPresence/elapsedWithModelLoadMs와 최상위 samePcmUnchanged는 유지한다. 명시 세트에만 최상위 referenceSet과 mode별 fieldErrors를 추가한다. 기존 지연은 native 호출·모델 로딩 구간으로 유지하고 뒤의 구간 진단 시간을 섞지 않는다.

| fieldErrors 키 | 값·해석 |
|---|---|
| status | MATCH / MISMATCH / AMBIGUOUS / EMPTY / ERROR / SILENCE_SEPARATE / UNAVAILABLE |
| distance | 최소 문자 편집 비용. EMPTY·ERROR·SILENCE_SEPARATE·UNAVAILABLE은 null |
| byField | 고정 field별 insertions/deletions/substitutions. 원문·정답·변경 문자는 포함하지 않음 |

- MATCH는 명시 대안과 정규화 후 일치다. MISMATCH는 최소 비용의 구간별 집계가 하나로 정해지는 경우다. AMBIGUOUS는 최소 비용만 남기고 byField를 비운다. 빈 집계를 오류 없음으로 읽지 않는다.
- null 전사는 ERROR, 빈/공백 전사는 EMPTY다. 문장부호뿐인 비어 있지 않은 입력은 EMPTY 성공으로 바꾸지 않는다.
- 무발화는 분류기를 호출하지 않고 SILENCE_SEPARATE/null/빈 byField다. 기존 TEXT/EMPTY/ERROR와 unexpectedText를 그대로 사용한다.
- 분류 상한(정규화 512 UTF-16 문자 등) 밖 입력은 진단만 UNAVAILABLE이다. 실제 입력을 자르거나 기존 전체 문장 판정을 변경하지 않는다.
- 숫자 대안은 명시한 것만 허용한다. 오전→5전·이후→2요를 치환하지 않으며, 집계는 기준문 위치의 변화이지 원인·CER/WER·예약 조건 정확도가 아니다.

동률 정렬·정답과 삽입 경계의 세부 규칙은 [선행 분류 계약](https://github.com/CapstoneDesign-26-2/Baro_help/blob/84b3ff7d17d54510e9958b268c366e52800d61c2/docs/projects/baro-help/guide/stt-error-classification.md)을 따른다.

## 검증 명령·실제 범위

Unit은 :app:testDebugUnitTest, 빌드는 Whisper 포함 Debug/Release/Lint/androidTest APK를 사용한다. 실제 녹음은 #compareSameRecording의 명시 실행을 사용한다. 준비·카운트다운 중의 취소와 창 이탈은 `CANCELLED`이며 녹음·결과 없이 끝난다.

마이크·모델 없이 JSON 연결만 확인하는 명령은 다음과 같다.

```powershell
adb -s <기기> shell am instrument -w -r -e sttFieldProbeSmoke true -e class 'com.barohelp.app.speech.SttContentProbeDeviceTest#fieldDiagnosticsFromSyntheticText' com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

합성 5전/2요의 AM_PM·RELATION 집계, null·무발화의 JSON 상태·null 거리·빈 집계를 확인하고 고정 검증 메타데이터만 출력한다. 실제 녹음·JNI 호출은 하지 않는다.

2026-11-22 Unit 307개·전체 빌드/Lint·합성 기기 검증과 오전 문장 발화 1회를 확인했다. 실제 발화에서는 두 방식 모두 accepted=true 및 fieldErrors MATCH/거리 0이었다. 이는 평가기 연결 확인이며 기존 4/7 결과와 합산하거나 정확도 개선으로 일반화하지 않는다. 자세한 수치·복구는 [검증 기록](../verification/verification.md#stt-구간-진단-평가기-연결-2026-11-22)과 [일일 보고](../../../reports/2026-11-22.md#stt-정답-구간-진단의-평가기-연결)를 따른다.

## 게시용 적용 검증 (2026-11-23)

main `de1b8b5`와 미병합 선행 PR들을 별도 작업 폴더에 적용하여 Unit 307개·Whisper 포함 Debug/Release/Lint/androidTest APK 생성과 Debug 전용 경계를 다시 확인했다. 평가 소스는 원본 `4489b2c`와 같고 제품 소스는 최신 main을 유지한다. 새 APK의 기기 합성 JSON·발화는 수행하지 않았다. 상세는 [게시용 검증](../verification/verification.md#게시용-적용-자동-검증-2026-11-23)과 [11월 23일 보고](../../../reports/2026-11-23.md)를 따른다. 선행 PR의 main 반영·인식 품질 개선으로 해석하지 않는다.

후속 main `b298d11` 반영에서도 STT 평가 코드는 원본대로 유지했다. Whisper 포함 Unit 308개·Debug/Release/Lint/androidTest APK·Debug 전용 경계를 다시 확인했으며, 기기 합성 JSON·발화는 미수행이다. 자세한 기준은 [main 반영 검증](../verification/verification.md#stt-게시용-브랜치-main-b298d11-반영-2026-11-23)을 따른다.

고정 main `649014e`의 검증 문서 충돌을 양쪽 기록 보존으로 해결한 뒤 Unit 309개·Whisper 포함 전체 빌드/Lint·평가 코드의 Debug 포함/Release 제외를 확인했다. 제품·AI 날짜 수정은 main 원본 그대로이며 STT 평가 코드는 유지한다. 기기 합성 JSON·발화는 미수행이다. [고정 main 검증](../verification/verification.md#pr-29-main-649014e-충돌-정리-2026-11-23)을 따른다.
