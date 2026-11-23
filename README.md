# Baro Help

대학생 3인의 캡스톤디자인 프로젝트. 고령층의 앱 사용을 보조하고 직접 수행해야 하는 단계를 화면·음성으로 안내하는 Android 서비스를 목표로 한다. 접근성 기반·온디바이스 중심 처리를 지향한다.

## 현재 상태

앱 개발 기준 브랜치는 `main`이다. `android/`에 Kotlin·Jetpack Compose 기반 본 앱이 있다. 개발 빌드에서 글/대체 음성 요청부터 테스트 화면의 안내·대신 누르기까지 한 흐름이 동작한다. 코레일톡도 도움 대상으로 허용한다. debug는 ML Kit OCR과 기기 기본 TTS를 사용한다. 기기에 Gemma 모델 파일이 있으면 Gemma 4 E2B로 요청을 해석하고, Whisper를 포함해 빌드하고 모델 파일이 있으면 Whisper로 음성을 인식한다. 없으면 각각 개발용 대체 구현을 쓴다. release의 엔진은 미연결이다. 첫 지원 앱은 코레일톡이며, 2026-11-10 데모 목표는 결제 실행 직전까지의 정상 흐름이었다([라이브 데모 계획](docs/plan/archive/korail-live-demo.md)). 지금 진행 중인 일과 다음 할 일은 [계획 현황판](docs/plan/README.md)에 있다. 실제 코레일톡 전체 흐름의 검증 범위는 [검증 지침](docs/projects/baro-help/verification/verification.md)에 기록한다. 프로젝트 맥락 문서, 개발 AI 하네스와 참고용 웹 프로토타입도 보관한다.

2026-11-02 팀 회의 결정:

- 역할은 앱(팀장), AI, OCR·음성 모델 담당으로 나눈다. 자세한 내용은 [협업 방식](docs/collaboration.md)을 따른다.
- 최소 사양 기기는 **갤럭시 S23**이다.
- AI는 **LiteRT 엔진 + Gemma 4 E2B**를 사용한다.

2026-11-03 OCR은 **ML Kit 한국어 번들**로 정했다([비교 결과](docs/projects/baro-help/reference/korean-ocr-benchmark.md)). 모두 본 앱에 아직 연결하지 않았으며, S23에서의 실행 성능은 검증하지 않았다.

## 문서와 프로토타입

- [프로젝트 문서 지도](docs/README.md)
- [프로젝트 개요](docs/projects/baro-help/guide/overview.md)
- [서비스 범위](docs/projects/baro-help/guide/scope.md)
- [기술 방향](docs/projects/baro-help/guide/technical-direction.md)
- [AI 연결 안내](docs/projects/baro-help/guide/ai-integration.md)
- [OCR·음성 연결 안내](docs/projects/baro-help/guide/ocr-speech-integration.md)
- [프로토타입 출처·동작·한계](docs/projects/baro-help/reference/prototype/README.md)
- [하네스 설치·실행 확인](docs/harness.md)

## 이전 모델 실험

FunctionGemma 실험 코드·공통 평가 계약·학습 및 실기기 기록은 커밋 `86d66c3`에 남아 있다. 이 커밋은 main 이력에 포함되며, 실험 브랜치 `seojin`은 2026-11-05 원격에서 삭제했다. `main`의 현재 파일 구성에서는 제외한다. 기존 커밋 이력은 유지하며 과거 이력에서 실험 파일을 지우는 작업은 하지 않는다.

실험 문서는 `git show 86d66c3:experiments/functiongemma/README.md`로 읽을 수 있다. `artifacts/`와 `.venv*/` 같은 Git 제외 로컬 파일은 보존하지만 `main`의 제품 소스로 취급하지 않는다. 원격 기본 브랜치도 `main`이다.

## 개발 규칙과 검증

Android Studio에서 `android/`를 프로젝트로 연다. SDK 경로는 로컬 `android/local.properties`의 `sdk.dir` 또는 `ANDROID_HOME`으로 설정한다. 빌드 JVM은 Gradle 9.6.0이 지원하는 JDK를 사용하며, 확인한 로컬 환경은 Android Studio 내장 JBR 25다. 전역 Java 설정은 자동 변경하지 않는다.

```sh
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

터미널 Java가 설정되지 않았다면 `JAVA_HOME`을 지정한다. macOS에서 Android Studio 내장 JBR을 쓰는 경우 `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home' ./gradlew :app:assembleDebug`로 실행한다. SDK·에뮬레이터 확인과 설치/실행 명령, 검증 한계는 [검증 지침](docs/projects/baro-help/verification/verification.md)을 따른다.

Claude Code와 Codex는 루트 `AGENTS.md`를 사용한다. 커밋 대상과 파일별 메시지를 먼저 제안하고, 사용자 승인 후에만 커밋한다.

```sh
node --test .agents/hooks/*.test.mjs
```

하네스에는 Git과 Node.js 18+가 필요하다. 제품 런타임에 Node.js 사용을 강제하지 않는다.

OCR 구현 초안과 인계·검증 상태는 [OCR·음성 연결 안내](docs/projects/baro-help/guide/ocr-speech-integration.md)를 참고한다. ML Kit 한국어 번들 의존성이 추가됐으며 빌드·합성 OCR 기기 테스트를 통과했으며 앱 화면 연결은 미완료다.

### Whisper 음성 인식 개발 빌드

`android/`에서 `gradlew.bat :app:assembleDebug "-PwhisperCppDir=<whisper.cpp 절대 경로>"`를 실행한다.
소스·모델 준비 및 앱 배치는 [OCR·음성 연결 안내](docs/projects/baro-help/guide/ocr-speech-integration.md#whisper-음성-인식-개발-빌드)를 따른다.


### STT 내용 비교 실험

명시 실행하는 Debug/androidTest의 메모리 greedy/beam 비교 경로는 [STT A/B 평가 안내](docs/projects/baro-help/guide/stt-content-evaluation.md)를 따른다. 제품 기본 인식 설정을 바꾸지 않고 Release에는 포함하지 않는다.

후속 어휘 힌트 후보는 같은 도구의 rail-vocab-v1 비교로 분리하며, 무발화·짧은 답변 회귀도 별도 집계한다. 계획과 실제 검증 범위는 평가 안내를 따른다.

온도 재시도 미적용 후보 greedy-no-fallback-v1도 같은 도구에서 기본 Greedy와 비교한다. 제품 적용과 과거 오인식 원인 확정은 별개이며 [평가 계획](docs/plan/stt-fallback-evaluation.md)을 따른다.

명시 발화 평가는 기기에서 준비 버튼을 누른 뒤 시작하며 녹음 전에는 취소할 수 있다. 마이크 없는 기존 JNI 호환 확인은 별도 명시 테스트로 실행하며 정확도 표본과 분리한다.

고정 정답 구간의 삽입·삭제·치환과 모호함을 집계하는 Debug 독립 함수는 [STT 기준 구간 오류 분류](docs/projects/baro-help/guide/stt-error-classification.md)를 따른다. Debug SttFieldEvaluation과 Unit에서 호출하며 전사 교정·제품 인식 개선으로 기록하지 않는다.

비교 방식·녹음 길이·실행 순서를 확인하는 고정 8회 구간 진단은 [평가기 연결 안내](docs/projects/baro-help/guide/stt-field-evaluation.md)를 따른다. 기존 문장 판정에 원문 없는 field별 편집 수를 추가하며 제품 전사를 교정하지 않는다.
