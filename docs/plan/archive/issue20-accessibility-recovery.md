# 이슈 #20 접근성 실제 해제·복구 검증

## 의도
- 2026-11-27, 기존 E06의 실제 서비스 OFF/ON 미검증을 S23+에서 확인한다. STT 후보 비교나 제품 코드 수정은 하지 않는다.
- 원격 main bb03aa5와 앱 코드가 같은 게시 worktree 78585a6으로 시험 APK를 준비한다. 이전 설치본 300e829 계열과 결과를 구분한다.

## 연관·소유권 (edges 인용)
| 대상 | 소유권(A) | 연관(B) | 충돌 주의(C) |
|---|---|---|---|
| 도움 세션 상태·전이 | `HelpSessionController`: 유일한 소유자다. UI·서비스·오버레이는 명령만 전달하고 상태를 표시한다. | 복구 대기·이탈 판별: `HelpSessionState.Recovering`·`RecoveryReason`, 앱 패널·오버레이·음성 `when`, `ScreenGateway.gap`, `SessionTiming` 예산, Unit 테스트 | Android가 빈 프로세스를 캐시로 남길 수 있으며 PID 존재만으로 서비스 실행을 판단하지 않는다. |
| 진단 로그 파일 | debug `DiagnosticFileWriter`, 앱 내부 `files/diagnostics/` | 진단 이벤트·HUD·이유 코드: `SessionDiagnostics`, `HelpFlowRules.screenKind`, debug 파일·HUD | 화면·요청·음성 원문은 수집하지 않는다. 원문 스위치 OFF를 확인한다. |

## 수용기준
- [x] Unit/Integration: `:app:testDebugUnitTest :app:assembleDebug :app:lintDebug` 성공. Unit 319개 실패/오류/생략 0, Lint 오류 0/경고 18/힌트 2. 제품 소스 변경 없음.
- [x] App 준비: 설치 APK SHA-256·기기/OS·모델 구성·원문 OFF·기존 접근성 서비스 목록 확인. 앱 데이터 삭제 없이 install -r하고 다른 서비스 유지.
- [x] 안내: 사용자가 Baro Help만 실제 해제했고, 오버레이 제거·FAILED/SERVICE_LOST/WAIT_TARGET 종료를 확인했다. 설정 해제 완료 경로를 확인했으며 모든 설정 가림 경로의 해결로 일반화하지 않는다.
- [x] 복구: 서비스 ON 뒤 종료 상태 유지·자동 재개 없음, 사용자 명시적 조작 뒤 새 세션 Input 확인. 상세는 [보고](../../reports/2026-11-27.md).
- [x] 자동 수행: `RETURNED_FROM_OTHER_APP` 복구 대기에서 실제 OFF/ON·이전 세션 비재개·명시적 새 세션을 확인했다. 최종 패널은 정상 뒤로가기 경로로 닫아 Idle을 확인했다. 실제 클릭 도중 해제·달력 직접 선택 대기 중 해제는 이번 결과로 입증하지 않는다.
- [x] 보고: 기대/실제·모드·종료 코드/단계를 기록했다. 두 해제 사례는 예상 안전 종료이며 신규 결함·심각도는 해당 없음이다.
- 검증 명령 미정의(App(E2E) 코레일톡 전체 자동 검증). 사용자 직접 OS 조작과 원문 없는 메타데이터로 대조한다. 활성 세션 중 uiautomator는 사용하지 않는다.

## 작업 조각
1. 코드 동일성 확인·빌드·설치 준비.
2. 실제 서비스 해제·복구를 모드별로 확인하고 기존 설정 복구.
3. 결과·차단 항목 기록 및 문서 커밋 제안. 커밋·push·PR 변경은 별도 승인/요청 전 실행하지 않는다.

## 미해결·확인 필요
- 다른 접근성 서비스 2개가 활성 상태이므로 해당 환경의 결과임을 명시한다.
- 실제 Gemma 부재 시 대체 요청 해석을 사용한 세션 수명주기 검증으로 한정한다.
- 기존 STT 내용 보완 미완료·가로 전환/실제 AI 반복 응답/실제 전화 등 다른 미검증은 이번 결과로 닫지 않는다.
