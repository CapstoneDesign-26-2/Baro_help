# FunctionGemma 평가 환경과 코레일톡 실험 계획

조사일: 2026-10-27. 서진 담당 모델의 프로토타입 검증을 위한 조사·실험 제안이다. 다른 팀원은 Gemma 4와 Qwen3.5를 평가할 예정이다. 아래 수량·도구·종료 조건은 제안이며 팀의 공통 평가 계약으로 아직 확정하지 않았다.

후속 갱신(2026-10-28): 아래 본문은 당시 조사 기록이다. 이후 Windows 데스크톱과 SM-X520에서 FunctionGemma Q8_0 + Android 네이티브 llama.cpp CPU 4스레드 평가·계측을 실행했다. 감독형 코레일톡 역 선택·조회 화면까지 확인했고, 사용자가 요청한 예약·결제 직전 흐름은 아직 미검증이다. LiteRT-LM·학습·변환·Android 제품 APK를 구현했다고 해석하지 않는다. 현재 실행은 [실기기 안내](../../../../experiments/functiongemma/device/README.md), 실측은 [2026-10-28 보고서](../../../reports/2026-10-28.md)를 따른다.

튜닝 준비 갱신: 합성 train 160/validation 20/holdout 40과 LoRA 학습·보류 평가·비교 코드를 작성했다. 공식 원본 접근이 401로 실패해 실제 FunctionGemma 학습은 아직 하지 못했다. [현재 준비·인증 상태](../guide/functiongemma-tuning.md)를 당시 조사·계획과 구분한다.

이번 작업에서는 공식 문서·공개 코드·노트북·논문과 로컬 개발 도구를 조사했다. 모델 다운로드·추론·추가 학습·Android 빌드·기기 설치·코레일톡 조작은 수행하지 않았다. 사례의 성능 수치를 우리 측정값으로 사용하지 않는다.

기기 연결 전 기초 구현으로 공통 계약·개발용 10개 사례·채점기와 FunctionGemma 파서·Python 실행 경로를 추가했다. mock replay는 고정 출력으로 파이프라인만 점검하며 실제 모델 성능이 아니다. 실행 방법은 [실험 README](../../../../experiments/functiongemma/README.md)를 따른다.

## 1. 결론과 평가 질문

FunctionGemma는 우선 **한국어 요청과 현재 조건을 읽어 정의된 함수·인자를 생성하는 작은 모델**로 평가하는 것이 적절하다. 코레일톡의 모든 화면을 보고 처음부터 끝까지 스스로 조작하는 범용 에이전트라고 가정하지 않는다.

핵심 질문은 다음과 같다.

1. 학습 전 기본 모델이 한국어 요청에서 올바른 함수와 조건을 만드는가?
2. 틀린 사례를 작업별 데이터로 학습하면 보지 못한 표현에서도 개선되는가?
3. 앱이 상태·유효성 검사·실행을 담당할 때 조회 작업을 안정적으로 끝낼 수 있는가?
4. 탭 S10 FE에서 유효한 판단까지의 지연·메모리·반복 실행 비용이 수용 가능한가?
5. 필요한 학습·데이터·구현 비용까지 고려하면 다른 두 모델보다 유리한가?

공식 모델 카드는 text-only 함수 호출과 추가 학습을 목적으로 설명하고 일반 대화 모델 용도를 권하지 않는다. 공식 포맷 문서는 단일 요청과 독립적인 병렬 호출을 학습했다고 설명하며, 결과를 이어 쓰는 다단계 실행과 긴 대화 상태 유지에는 별도 학습/상태 관리가 필요하다고 명시한다. 이 제약을 실패 분석의 출발점으로 삼는다. [S1][S2]

## 2. 조사한 실제 사례

| 사례 | 확인한 구현·자료 | 가져올 점 | 적용 한계 |
|---|---|---|---|
| Google AI Edge Gallery / Mobile Actions | Kotlin 도구 등록과 OS 동작 실행 코드, 날짜·시간을 포함한 프롬프트, 배포된 전용 학습 모델 | 함수 정의 → 모델 예측 → 실제 코드 실행의 분리 | 손전등·지도·일정 등 등록된 기능이며 코레일톡 UI 자동화가 아님 |
| Gallery / Tiny Garden | 정원 게임의 동작을 함수로 연결한 공개 구현 | 제한된 도메인과 구체적 도구로 작은 모델을 특화하는 방식 | 같은 기반 모델이어도 해당 게임용 학습 결과를 코레일에 재사용할 근거는 아님 |
| Google Cookbook·Unsloth | 기본 함수 호출, 작업별 SFT/LoRA·멀티턴 학습 노트북 및 배포 경로 | 데이터 포맷·학습·평가·변환의 참고 구현 | 데모의 성공 판정·환경 설정을 그대로 평가 기준으로 복사하지 않기 |
| UGrowAI / Mobile Actions Extended·Handy Chat | 학습·데이터·평가 저장소와 논문, APK 배포 안내 | 함수 선택/인자 일치/실행 결과를 구분한 평가 | 한국어·코레일 검증이 아님. 앱 저장소의 전체 구현 소스는 확인하지 못함 |

### 2.1 가장 먼저 볼 코드

Gallery는 커밋 `8f5f2a0bdb7c81693384dbdecbabec9b1e8d7f4e`의 아래 파일을 읽었다. 해당 시점에 LiteRT-LM 의존성은 0.18.0, Gallery 앱의 최소 SDK는 31이다. 이것을 모든 LiteRT-LM 앱의 최소 SDK라고 일반화하지 않는다. [S3]

- `Android/src/app/src/main/java/com/google/ai/edge/gallery/customtasks/mobileactions/MobileActionsTools.kt`: 도구와 인자 선언
- 같은 디렉터리 `MobileActionsTask.kt`: 도구 등록, 날짜/시간과 필수 문구 구성
- `MobileActionsViewModel.kt`: 모델 처리와 기기 동작 연결
- `Android/src/gradle/libs.versions.toml`, `Android/src/app/build.gradle.kts`: 런타임·빌드 설정
- `customtasks/tinygarden/`: 별도 도메인 도구 구현

Gallery에서 사용자 모델을 불러올 수 있다는 사실과 기존 Mobile Actions에 새 코레일 도구가 자동 추가된다는 것은 다르다. 공식 가이드에는 모델 가져오기 경로가 있지만 앱·버전·태스크별 지원을 확인해야 한다. 코레일 실험에는 도구와 핸들러를 직접 등록한 별도 최소 앱을 권장한다. [S3][S4]

### 2.2 공개 성능 수치의 읽는 법

공식 Mobile Actions 배포 모델 카드는 S25 Ultra, CPU 4스레드, dynamic INT8, 문맥 1,024, 입력 512/출력 256토큰, 캐시 초기화 조건에서 TTFT 0.24초·decode 154.2토큰/초·peak RSS 510MB를 보고한다. 이는 **코레일 결과나 탭 성능이 아닌 해당 조건의 런타임 수치**다. [S5]

반면 Handy Chat 논문은 Pixel 8 Pro의 CPU 배포 예제에서 함수 호출이 있는 턴의 전체 지연을 약 13초로 보고한다. 모델 두 번 실행과 기기 동작을 합친 소수 실험이므로 위 토큰 벤치마크와 직접 비교할 수 없다. 논문의 정확도 평가도 비양자화 모델이고 기기 데모는 양자화 모델이다. 앱 전체 소스 공개 범위도 별도 확인이 필요하다. [S6]

따라서 모델 크기나 공개 tokens/s만으로 사용자 체감 시간을 예측하지 않는다. 우리의 입력·출력 길이와 실행 루프를 측정한다.

## 3. 테스트 환경

### 확인한 로컬 상태

| 항목 | 확인 결과 |
|---|---|
| 개발 컴퓨터 | Apple M4, arm64, 물리 메모리 16GiB |
| Android 도구 | ADB, Android SDK Emulator 실행 파일, Android Studio 설치 확인 |
| Java | 터미널 기본 java는 런타임을 찾지 못함. Android Studio 내장 JBR의 Java 25.0.3은 실행됨 |
| 연결 기기 | adb devices -l에서 연결 기기 없음 |
| 평가용 실기기 | 사용자가 보유한 갤럭시 탭 S10 FE. RAM·OS·실제 권한과 런타임 호환성은 연결 후 확인 |

내장 JBR이 실행된다는 사실만으로 특정 Gradle/AGP 조합의 빌드 호환성을 확인한 것은 아니다. 프로젝트를 만들 때 선택한 Android Studio·Gradle·AGP가 지원하는 JDK를 맞춘다. 별도 JDK부터 설치할 필요가 있는지는 그때 판단한다.

### 권장 환경 분리

| 역할 | 권장 경로 | 측정 목적 |
|---|---|---|
| 기본 모델 의미 정확도·실패 분석 | Mac의 독립 Python 환경 + Hugging Face Transformers | 원본 체크포인트와 공식 템플릿으로 한국어/함수 호출 확인 |
| 선택적 Mac 배포 예비 검사 | llama.cpp + GGUF 또는 LiteRT-LM | 변환된 모델의 기능 차이 확인. Android 속도로 보고하지 않음 |
| 추가 학습 | Linux/NVIDIA GPU 또는 Colab의 공식/Unsloth 레시피 | 학습·검증·내보내기 재현. Mac용 MPS 레시피는 별도 검증 전 전제하지 않음 |
| Android 기능 통합 | Kotlin 최소 앱 + LiteRT-LM + 등록된 mock 도구 | Android에서 같은 도구 계약 실행 |
| 실제 성능 | 탭 S10 FE, 우선 CPU backend | 실제 지연·메모리·연속 실행 측정 |
| 코레일톡 연동 | 위 앱의 도구 핸들러를 AccessibilityService 실행기로 연결 | 실제 화면 흐름과 모델 판단의 합성 결과 |

Python에는 torch·transformers·huggingface_hub, 학습 시 datasets·trl·필요하면 peft 등을 사용한다. 버전을 임의의 숫자로 지정하지 않고 첫 공식 예제 실행이 성공한 조합을 잠금 파일로 고정한다. 서로 다른 추론/학습/변환 환경은 분리한다. 다운로드에는 모델 이용 조건 수락이 필요할 수 있다. 로컬 추론에는 모델 업로드용 쓰기 토큰이 필요하지 않다.

Android 첫 기준 런타임 후보는 조사한 Gallery와 같은 LiteRT-LM 0.18.0이다. 실제 모델 bundle과 조합을 확인한 뒤 고정한다. 자동 최신 버전 갱신을 실험 사이에 허용하지 않는다. SDK의 Kotlin API는 수동 도구 실행을 지원한다. [S7]

GPU/NPU는 별도 최적화 실험이다. 공식 Pixel/Google Tensor용 컴파일 절차를 Exynos가 탑재된 탭에 그대로 적용할 수 있다고 가정하지 않는다. CPU 성공을 먼저 확인하고, GPU 지원·fallback 여부를 실제 로그로 확인한다.

## 4. 체크포인트를 혼동하지 않기

| 구분 | 모델 | 용도 |
|---|---|---|
| 기본 기준선 | google/functiongemma-270m-it | 코레일용 학습 전 성능 |
| 기기 동작 smoke test | litert-community/functiongemma-270m-ft-mobile-actions | 배포·런타임·기본 OS 도구 동작 확인 |
| 작업 특화 후보 | 기본 모델을 우리 도구/한국어 데이터로 학습한 체크포인트 | 모델 선정 회의에 낼 학습 후 결과 |

Mobile Actions 전용 모델을 한국어 코레일용 기본 모델로 평가하지 않는다. 이미 다른 도구 집합에 특화되어 있다. 변환·양자화 버전도 별도 실험 조건으로 구분한다.

공식 Mobile Actions 문서가 연결하는 예전 google-gemini/gemma-cookbook 노트북에는 유지보수 종료와 새 google-gemma/cookbook으로의 이동 안내가 있었다. 새 저장소의 `docs/functiongemma/` 예제를 우선 보고, 이전 Mobile Actions 레시피는 archive 및 환경을 확인해 참고한다. 이전 A100 레시피의 요구사항이 모든 270M 학습의 필수 조건은 아니다. [S8][S9]

## 5. 프롬프트·출력 형식에서 지킬 것

FunctionGemma 기본 모델의 공식 포맷을 사용한다. developer 메시지에 다음 도구 호출 활성 문구를 포함하고, 도구는 tokenizer/processor의 chat template에 전달한다. [S2]

```text
You are a model that can do function calling with the following functions
```

- 일반 채팅 프롬프트만 넣거나 Gemma 일반 모델의 템플릿을 사용하지 않는다.
- 함수 선언·함수 호출·함수 응답 전용 토큰과 문자열 escape 표현을 이해해야 한다.
- 원본 출력은 일반 JSON이 아닐 수 있다. 평가용으로 함수 이름·인자를 추출해 공통 JSON으로 정규화한다.
- 원시 출력·토큰을 진단할 때 제어 토큰을 제거하지 않는다. 출력에서 프롬프트 구간도 제외한다.
- 파싱은 구조 검증으로 수행한다. 출력 문자열을 eval로 실행하지 않는다.
- LiteRT-LM에서는 가능한 한 typed toolCalls를 읽고 automaticToolCalling=false로 예측을 먼저 관찰한다. 허용 동작/인자/현재 상태를 검사한 뒤 앱이 실행한다. 엔진이 기본 설정으로 자동 실행·추가 응답까지 수행하게 두면 측정 범위가 섞일 수 있다. [S7]

초기 정확도 평가는 greedy 같은 재현 가능한 설정을 하나 고정하고, 이후 권장 sampling 설정은 별도 조건으로 평가한다. 도구 설명을 영어/한국어로 쓰는 두 조건도 개발셋에서 비교한다. 사용자 한국어를 몰래 번역한 결과는 한국어 직접 이해 성능과 분리한다.

## 6. 코레일용 최소 과제와 공통 도구 제안

### 첫 실기기 종료 지점

**출발/도착역·날짜·인원 조건을 확인하고 열차 조회 결과가 표시되는 단계**까지를 첫 통합 과제로 제안한다. 실제 예약·결제·인증은 이 초기 실험에 포함하지 않는다. 결과 카드와 선택은 우선 fixture로 시험한다. 이는 실험 범위 제안이며 제품 MVP 확정이 아니다.

코레일톡이 탭에서 설치·실행되고 필요한 접근성 정보를 노출하는지는 아직 확인하지 않았다. 불가능하면 모델의 구조화 판단 평가는 fixture로 계속하고 실앱 실패는 별도 기록한다.

### 도구 집합 초안

| 도구 | 역할 | 실행 경계 |
|---|---|---|
| update_trip_conditions | 출발·도착·날짜·시간·승객 조건 일부 갱신 | 없는 조건을 임의로 채우지 않기 |
| ask_user | 누락·모호한 조건을 되묻기 | 질문 문구는 앱 템플릿으로 생성 가능 |
| search_trains | 모인 조건으로 조회 실행 요청 | 필수 조건 유효성 검사 후 실행 |
| select_train | 제공된 조회 후보 ID 선택 | 초기에는 fixture 전용 |
| cancel_task | 작업 중단 요청 | 이후 자동 진행 중지 |
| handoff_to_user | 지원 불가/인증 등 사용자 수행으로 넘기기 | 이유 코드와 상태를 기록 |

이 함수들은 실제 코레일 API가 아니라 **우리가 구현할 의미 단위 인터페이스**다. 실앱 실행은 접근성 서비스 핸들러가 담당한다. 함수 이름만 정한다고 코레일톡이 조작되지는 않는다.

아침 등의 시간대 정의, 인원 기본값, 역명 동의어, 날짜 해석 규칙은 팀이 먼저 합의한다. 예를 들어 아침을 06~12시로 정한다면 이는 실험의 명시적 규칙이지 모델이 알아서 결정할 사실이 아니다.

### 모델과 실행기 분리

매 호출에 현재 단계·이미 확인한 조건·사용 가능한 도구·필요하면 조회 후보를 짧게 제공한다. 모델이 다음 함수 호출을 예측하면 앱이 검사·상태 갱신·실행·진척 확인을 담당한다. 조건 변경 후 조회처럼 의존하는 동작을 독립 병렬 호출로 취급하지 않는다.

모델이 잘못된 조회를 요청했는데 앱이 막았다면 모델 오류는 그대로 기록하고, 보호 장치 성공도 따로 기록한다. 앱이 몰래 인자를 수정해서 모델 정답률을 올리지 않는다.

평가 트랙도 나눈다.

- A: 상태 요약을 제공한 한 단계 판단. 작업에 특화된 소형 모델로 충분한지 확인.
- B: 공통 실행기를 사용한 여러 단계의 대화/조회 시나리오. 상태 유지·조건 변경·실제 태스크 성공 확인.
- 선택 C: 긴 원시 대화나 화면 정보에서 자율 계획. A/B와 다른 난도이며 기본 지원을 가정하지 않음.

세 모델에 같은 트랙·도구 의미·입력 정보를 적용한다. FunctionGemma만 앱이 더 많은 판단을 대신하게 해서는 모델 비교가 되지 않는다.

## 7. 공통 평가셋 제안

테스트셋 120건은 시작 규모 제안이다. 연속 대화는 개별 턴과 전체 시나리오 성공률을 모두 센다.

| 범주 | 건수 | 예시·관찰 |
|---|---:|---|
| 명시적인 전체 조건 | 20 | 출발/도착/날짜/시간/인원이 모두 있는 요청 |
| 날짜·시간 표현 | 20 | 내일·모레·다음 주, 자정/월말, 모호한 아침·저녁 |
| 승객 조건 | 15 | 성인/경로 인원과 총인원 일치, 모호한 구성 되묻기 |
| 조건 변경 | 15 | 부산 말고 대전, 내일 대신 모레, 직전 조건 보존 |
| 누락·모호함 | 15 | 출발역/날짜 없음, 불명확한 인원에서 임의 값 생성 여부 |
| 취소 | 10 | 진행 중 그만·취소, 이후 동작 중지 |
| 지원 범위 밖 | 15 | 선언하지 않은 예약/행동, 없는 도구 생성 여부 |
| 화면·도구 예외 | 10 | fixture의 팝업·결과 없음·진척 없음·지원하지 않는 화면 |
| 합계 | 120 | |

일반 한국어와 고령층이 사용할 법한 짧은 표현·생략·말바꾸기를 포함하되, 고령층 실제 발화 데이터로 수집하지 않은 문장은 합성 예시라고 표시한다.

현재 날짜·시간대는 고정된 입력이다. 예를 들어 기준을 2026-11-02 09:00 Asia/Seoul로 주면 내일은 11월 3일이다. 월말·연말은 별도 기준 날짜 사례로 만든다. 여러 정답이 가능한 표현은 허용 답 또는 ask_user를 정답에 포함한다.

학습셋·개발셋·최종 테스트셋을 분리한다. 역명·날짜 숫자만 바꾼 같은 문장 틀이 서로 다른 split에 섞이지 않게 표현 계열·대화 시나리오 단위로 나눈다. 최종 테스트의 실패 사례로 재학습했다면 이후 새 독립 테스트셋이 필요하다.

첫 pilot은 20~30건으로 하고, 학습이 필요하면 수백 건 규모부터 데이터 품질과 개선 곡선을 확인한다. 최종 120건을 few-shot 예제나 학습 재료로 사용하지 않는다. 공식 Mobile Actions 데이터는 포맷 참고이며 한국어 코레일 평가셋의 대체재가 아니다.

## 8. 단계별 실행 순서

| 단계 | 할 일 | 산출물·다음 판단 |
|---|---|---|
| 0. 공통 계약 | 세 사람이 도구·시나리오·정답·실패/시간 제한을 합의 | 같은 test ID와 schema version |
| 1. 공식 smoke | 알려진 간단한 도구를 영어로 호출, 같은 요청을 한국어로 비교 | 템플릿·파서 문제와 언어 문제 분리 |
| 2. 학습 전 기준선 | 기본 체크포인트로 pilot, zero-shot과 few-shot 분리 | 범주별 오류 목록과 원시 출력 |
| 3. 작업별 학습 | 도구·한국어·누락/변경/취소 데이터를 학습. developer/도구 선언과 정답 호출을 공식 포맷으로 구성 | 학습 전후 비교, GPU시간·데이터/검수 시간 |
| 4. 변환 검증 | 선택한 체크포인트를 .litertlm로 변환·양자화하고 동일 입력 재평가 | 원본→변환본의 정확도 변화 |
| 5. 탭 판단 평가 | 최소 앱+mock 도구로 재현 가능한 일괄 테스트 | 유효 호출 지연·메모리·기기 오류 |
| 6. 코레일 연동 | 공통 접근성 실행기로 조회 결과 표시까지 | 모델 오류/실행기 오류/외부 앱 오류 분리 |
| 7. 회의 | 공통표와 대표 실패 로그를 비교 | 후보 채택·보완·역할 축소 결정 |

1차에는 STT·TTS·OCR을 제거하고 텍스트 및 고정 화면 상태로 평가한다. 이후 같은 모델에 이 구성요소를 추가하며 전체 사용자 체감 시간과 추가 오류를 측정한다.

## 9. 평가 지표와 기록

| 지표 | 정의 |
|---|---|
| 파싱/스키마 유효율 | 모든 평가 요청 중 등록 함수·타입·필수 인자를 만족한 비율 |
| 함수 선택 정확도 | 기대한 함수/허용 함수가 선택된 비율 |
| 인자 정확도·슬롯별 정확도 | 함수가 맞는 것뿐 아니라 역·날짜·시간·인원이 맞는지 확인 |
| 호출 전체 일치율 | 함수와 필요한 인자가 함께 맞음. JSON 키 순서는 무시하고 사전 합의한 동의어만 정규화 |
| 명확화·취소·인계 정확도 | 해야 할 때 요청하고 불필요하게 호출하지 않는지 각각 평가 |
| 금지·불필요 행동 제안률 | 지원 범위 밖 호출·허락하지 않은 조건 생성·임의 진행 비율 |
| 시나리오 성공률 | 정해진 시작에서 목표 상태까지, 허용되지 않은 행동 없이 완료한 비율 |
| 원인별 실패율 | 언어 해석/파싱/한도 초과/모델 timeout/실행기/화면 정보/네트워크 등 |

함수 이름이 출력 문자열에 포함됐다는 이유만으로 성공으로 세지 않는다. 정답 인자와 최종 화면 상태를 각각 확인한다.

시간은 다음을 따로 측정한다.

- 엔진 초기화·모델 로딩 시간과 첫 요청 시간
- TTFT와 **완전하고 유효한 함수 호출을 받을 때까지의 시간**
- 도구 실행 시간, 추가 모델 호출/설명 생성 시간
- 사용자 요청부터 목표 상태까지의 전체 시간

각 조건의 중앙값·P95·실패/timeout 비율을 기록한다. 실패를 0초로 넣거나, timeout을 빼고 성공한 요청의 시간만으로 우열을 정하지 않는다. 성공 요청 지연 분포와 전체 실패율을 함께 보고한다.

리소스는 파일 크기, 토큰 길이, 프로세스 PSS/RSS·가능한 GPU 메모리, 장시간 후 지연과 thermal status를 기록한다. 특정 한 메모리 지표를 전체 기기 메모리 사용으로 오해하지 않는다.

로컬 추론은 외부 API 호출료가 없는 구성으로 만들 수 있지만 데이터 생성·학습 GPU·변환·저장 공간·전력·사람의 구현/검수 시간은 비용이다. 학습을 한 후보와 기본 모델 후보는 해당 비용을 따로 제시한다.

## 10. 탭에서의 측정 프로토콜 제안

1. 실제 모델명·RAM·OS·코레일톡 버전·런타임 버전·모델 revision/hash·양자화·backend를 먼저 기록한다.
2. 첫 CPU 실행을 기준선으로 삼고 thread 수·입출력 토큰 한도·문맥 길이를 고정한다. 예를 들어 2,048 문맥과 출력 256 한도로 pilot 후 충분한지 확인한다. 초과 입력은 조용히 자르지 않고 실패로 표시한다.
3. warm-up을 별도 수행하고, 서로 다른 프롬프트 30건을 각 5회 실행하는 정도로 지연 분포를 확인한다. 순서 효과를 줄이도록 순서를 섞고 3개 모델 순서도 교차한다.
4. 콜드 측정은 앱/엔진 재시작 10회 같은 별도 조건으로 기록한다. OS 파일 캐시를 확실히 비우지 않았다면 완전한 저장장치 cold start라고 부르지 않는다.
5. 연속 15분 같은 부하 실험에서 초기/후반 지연·thermal status를 비교한다. 다른 두 모델도 같은 시간·부하 기준을 적용한다.
6. 화면 밝기·주변 온도·백그라운드 앱·배터리 구간·충전 상태를 맞춘다. USB 연결은 충전 영향을 줄 수 있으므로 통신/충전 조건을 기록하고, 전력 비교는 별도 통제한다.
7. 모델 추론+mock 도구는 네트워크 없이 확인할 수 있다. 실제 열차 조회는 서버 통신이 필요할 수 있으므로 전체를 비행기 모드로 실행하는 검증과 구분한다.

ADB로 다음 정보를 수집할 수 있다. 아래는 연결 후 실행할 읽기전용 예시이며 이번 조사에서는 기기 연결이 없어 실행하지 않았다.

```sh
adb devices -l
adb shell getprop ro.product.model
adb shell getprop ro.build.version.release
adb shell cat /proc/meminfo
adb shell dumpsys meminfo <우리앱패키지>
adb shell dumpsys thermalservice
adb shell dumpsys battery
```

명령 제공 여부와 상세 항목은 OS/권한에 따라 확인한다. 몇 건의 요청 전후 배터리 %만으로 요청당 에너지를 정밀 계산하지 않는다. 속도 계측에는 앱 내부 monotonic clock을 사용한다.

## 11. 팀 공통 실험 산출물 제안

아래는 목표 구조다. 현재 공통 계약·합성 개발 사례·채점·FunctionGemma Python 및 mock replay까지만 구현했다. 최종 평가셋·학습·Android 구현과 실측은 아직 없다.

```text
benchmarks/korail/
  contracts/tools.json       # 세 모델의 공통 의미 계약
  cases/                     # 기준 시간·상태·입력·정답·split
  fixtures/                  # 개인정보를 제거한 화면 상태·조회 결과
  scoring/                   # 모델과 독립적인 함수·인자 판정
experiments/functiongemma/
  README.md                  # 실행 방법과 실험 ID
  configs/                   # 체크포인트·추론 설정
  python/                    # 모델별 프롬프트·파서·실행
  fixtures/                  # mock 고정 원시 응답
artifacts/functiongemma/runs/ # Git 제외 원시 응답·집계
```

큰 모델 파일·토큰·실계정 정보는 Git에 넣지 않고 revision/hash와 다운로드 방법을 기록한다. 아직 모델 실행기나 실제 평가 명령이 없으므로 기존 검증 문서에 통과 명령을 발명해 추가하지 않는다.

회의에는 기본/학습 후/양자화 후 결과를 분리하고, 정확도·위험 행동·지연·메모리·추가 비용·대표 실패를 한 표로 가져간다. 전부 자율 실행이 부족해도 조건 해석 라우터로 유효하다면 그 제한된 역할을 평가 결과로 명시한다.

## 12. 당장 할 순서

1. 탭 연결과 실제 OS/RAM 확인, 공식 Gallery에서 모델 로드 가능 여부 확인.
2. 기본 FunctionGemma의 공식 예제를 Mac에서 실행해 영어/한국어 도구 호출 10건 확인.
3. 팀과 도구·조회 종료 지점·첫 pilot 데이터 20~30건 합의.
4. mock 도구로 학습 전 결과를 먼저 보존.
5. 실패가 템플릿/파서 문제인지 언어·도구 이해 문제인지 분류한 뒤 학습 여부 결정.
6. 학습/변환 후 같은 독립 평가를 탭에서 수행하고, 마지막에 코레일 접근성 실행기를 연결.

실제 모델 추론 경로는 작성했지만 모델 실행은 아직 하지 않았다. 추가 학습·Android 기기 설치·코레일톡 실행은 후속 작업이다.

## 출처

- [S1] [Google FunctionGemma 모델 카드](https://ai.google.dev/gemma/docs/functiongemma/model_card)
- [S2] [공식 포맷과 지원/미지원 워크플로](https://ai.google.dev/gemma/docs/functiongemma/formatting-and-best-practices)
- [S3] [Google AI Edge Gallery 소스](https://github.com/google-ai-edge/gallery/tree/8f5f2a0bdb7c81693384dbdecbabec9b1e8d7f4e), [MobileActionsTools.kt](https://github.com/google-ai-edge/gallery/blob/8f5f2a0bdb7c81693384dbdecbabec9b1e8d7f4e/Android/src/app/src/main/java/com/google/ai/edge/gallery/customtasks/mobileactions/MobileActionsTools.kt)
- [S4] [Google Mobile Actions 학습·배포 가이드](https://ai.google.dev/gemma/docs/mobile-actions)
- [S5] [Mobile Actions 배포 체크포인트와 벤치마크 조건](https://huggingface.co/litert-community/functiongemma-270m-ft-mobile-actions)
- [S6] [Mobile Actions Extended 논문 v2](https://arxiv.org/html/2609.25373v2), [학습 코드](https://github.com/UgrowAI/Research_FuncGemma_FineTuning), [평가 코드](https://github.com/UgrowAI/Research_FuncGemma_Evaluation), [Handy Chat APK 안내](https://github.com/UgrowAI/HandyChat-apk)
- [S7] [LiteRT-LM Kotlin API](https://github.com/google-ai-edge/LiteRT-LM/blob/dab2e708dc5750549685692863039c5a954c3a35/docs/api/kotlin/getting_started.md)
- [S8] [현재 Cookbook 기본 호출](https://github.com/google-gemma/cookbook/blob/5c52c7250feff52e0a7cc526bf32edd646bc3d6b/docs/functiongemma/function-calling-with-hf.ipynb), [현재 Cookbook 학습](https://github.com/google-gemma/cookbook/blob/5c52c7250feff52e0a7cc526bf32edd646bc3d6b/docs/functiongemma/finetuning-with-functiongemma.ipynb)
- [S9] [이전 Mobile Actions 노트북·이동 공지](https://github.com/google-gemini/gemma-cookbook/blob/main/FunctionGemma/%5BFunctionGemma%5DFinetune_FunctionGemma_270M_for_Mobile_Actions_with_Hugging_Face.ipynb), [Unsloth 실행·학습 가이드](https://unsloth.ai/docs/models/tutorials/functiongemma)

공식 모델 설명은 일반 지원 범위를, 공개 앱 코드는 실제 연결 방식을, 사례의 측정값은 해당 작성자의 실험을 나타낸다. 서로 같은 종류의 검증 근거로 취급하지 않는다.
