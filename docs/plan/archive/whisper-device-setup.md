# 갤탭 실제 STT 빌드·모델 준비

## 의도
- main 통합 커밋 da433f9는 완료했다. 갤탭에서 예시 문장이 즉시 입력되는 원인은 네이티브 라이브러리와 앱 내부 ggml-base.bin이 모두 없어 debug 팩토리가 대체 엔진을 고르는 것이다. 실제 Whisper를 선택하는 기존 조건을 만족시킨다.

## 연관·소유권
- edges의 “새 요청 해석값”은 엔진 반환값 소유, “도움 세션 상태·전이”는 세션 단일 소유, “대체 엔진·테스트 화면”은 debug 소유다. 기존 앱–엔진 계약과 실제/대체 구분을 유지한다.
- ocr-speech-integration의 준비 지침에 따라 whisper.cpp d1be6fde11ac6e0407606b4e42fe72d34add8037, NDK 25.2.9519653, CMake 3.22.1, 다국어 ggml-base.bin을 사용한다. speech/·ai/·STT 내부는 수정하지 않는다. 외부 소스·모델은 Git 제외 artifacts 및 SDK 영역에 둔다.

## 수용 기준
- [x] Unit: 앱 코드 변경 없이 기존 통합 Unit 203개 결과 재사용. native 빌드·선택 확인과 구분했다.
- [x] Integration: -PwhisperCppDir 지정 debug/release·lint·androidTest APK 성공, arm64-v8a/libbaro_whisper.so 포함 확인. 로컬 경로는 코드에 하드코딩하지 않았다.
- [x] App(E2E): 사전 통지 후 모델 배치·install -r, 로컬/기기 해시 일치, engineKind=OCR_AI_TTS_REAL_STT_REAL. Idle·원문 ON 유지. 에이전트는 마이크를 켜지 않았다.
- [x] 실제 음성 정확도·긴 발화·취소/재시작은 사용자 발화 전 미검증으로 보고했다. 기기 instrumentation 미실행(모델 보존).

## 작업
1. 누락된 소스·NDK·모델 준비와 무결성 확인.
2. 기존 구성으로 실제 STT를 포함한 APK 생성·기기 준비, 진단으로 선택 확인.
3. 검증 기록·로컬 재빌드 방법을 문서에 남기고 별도 커밋 제안. 자동 커밋·push하지 않는다.
