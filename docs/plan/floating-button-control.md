# 플로팅 버튼 제어와 앱 이름 통일 계획

## 의도
- 사용자 요청(2026-11-06): 시작 화면에서 B 플로팅 버튼을 켜고 끄고, 표시 이름을 Baro Help로 통일한다.
- 이전 엔진 연결 변경은 보존하며 담당 엔진 내부는 수정하지 않는다.

## 건드리는 대상 (edges에서 인용)
| 대상 | 소유권(A표) | 연관해서 볼 것(B표) | 충돌 주의(C표) |
|---|---|---|---|
| 이름/UI | 앱 이름·앱 화면·문구: 우리 Android 앱 | 본 앱 Activity·앱 화면: manifest의 런처·테마·문자열·시스템 insets·`appForeground` | HTML 원본을 변경하지 않는다. |
| B 표시 | 도움 세션 상태·전이: `HelpSessionController` | 세션 상태 추가·전이: 앱 화면의 `when`, `OverlayController`의 카드·B·토스트 표시 규칙, Unit 테스트 | 세션을 숨김 상태로 바꾸지 않고 B 표시 선호만 별도 저장한다. |
- B 표시 선호 영속 저장 소유권은 엣지 미기재 — 앱 SharedPreferences로 명시한다.

## 수용기준 (verification에서 지목)
- [x] Unit: `:app:testDebugUnitTest` 실패 0 (기존 세션 회귀).
- [x] Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug` 성공.
- [x] App(E2E): 갤탭에서 켜기/끄기, 앱 재실행 유지, 홈에서 B 표시/숨김, Baro Help 이름 확인.
- 미정의 계층: 플로팅 창 자동 E2E 명령 미정의. 실기기 수동 확인으로 구분한다.

## 작업 조각
1. 앱 구성의 영속 표시 선호와 시작 화면 버튼, 서비스 표시 연결.
2. 제품 문자열의 이름 통일, 영향 문서 갱신, 빌드/실기기 검증.

## 미해결·확인 필요
- 접근성 서비스 권한은 OS 설정에서 사용자가 허용하며 앱 토글로 자동 승인하지 않는다.

## 검증 결과와 review
- Unit 76개 실패 0, debug/release 빌드 및 lintDebug 성공.
- 갤탭 SM-X520: 앱 이름/접근성 서비스 이름 Baro Help, 시작 화면 토글, 강제 종료 후 꺼짐 선호 유지 확인.
- 강제 종료가 접근성 서비스까지 해제하여 테스트 전 활성 상태로 복원했다. 이후 홈에서 앱 소유의 가시 ACCESSIBILITY_OVERLAY 창 수가 켬 1 → 끔 0 → 켬 1임을 확인했다. UIAutomator 기본 트리는 이 오버레이를 포함하지 않아 표시 판정에 쓰지 않았다.
- review: B 표시만 변경하며 안내 카드와 세션 상태/엔진 계약은 보존한다. 추가 발견 없음. 기존 엔진 연결 미커밋 변경은 유지한다.
