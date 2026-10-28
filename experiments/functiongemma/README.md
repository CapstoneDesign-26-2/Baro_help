# FunctionGemma 평가

Python 기준선·고정 mock replay와 갤럭시 내부 네이티브 추론·계측·감독형 코레일톡 조작 경로가 있다. 실기기 실행은 [device 안내](device/README.md)를 따른다. 현재 실앱 검증은 역 선택·조회 결과 화면까지이며, 예약·결제 직전은 미검증이다. Android 제품 APK·모델 변환 코드는 없다. 공통 도구 계약과 평가 사례는 `benchmarks/korail/`에 있어 다른 모델에서도 재사용할 수 있다.

1차 LoRA 학습·보류 평가·전후 비교의 준비 코드는 [training 안내](training/README.md)에 있다. 2026-10-29 실제 학습·PC 보류 평가·탭 route/search 시험을 실행했다. 결과는 [2026-10-29 보고서](../../docs/reports/2026-10-29.md)에 있다.

## 모델 없이 실행

리포 루트에서 다음을 실행한다. Python 3.11+가 필요하다. 기초 검사·mock는 Python 3.14.8에서 검증했다. 시스템 Python에 패키지를 설치하지 않는다.

```sh
python3 -m venv .venv-functiongemma
.venv-functiongemma/bin/python -m pip install -r benchmarks/korail/requirements.txt
.venv-functiongemma/bin/python -m experiments.functiongemma.python.run_eval --backend mock
.venv-functiongemma/bin/python -m unittest discover -s experiments/functiongemma/tests -v
```

mock는 모델이 아니라 `fixtures/mock-predictions.json`의 고정된 원시 응답을 재생한다. 기대 정답과 일치하는 개발 예시를 포함하고, 결제 요청의 잘못된 조회와 잘못된 날짜라는 오답 2개도 의도적으로 넣었다. 결과는 10건 중 정답 8·오답 1·스키마 오류 1이다. 이 80%는 FunctionGemma 성능이 아니다. mock의 시간/토큰 지표는 null이며 `model_performance_evidence=false`다.

기본 종료 코드 0은 평가 실행을 끝냈다는 뜻이다. 모든 예시 정답을 요구하려면 `--fail-on-mismatch`를 사용한다. 현재 mock에는 오답이 있어 이 옵션에서는 종료 코드 1이다. 설정·초기화 실패는 2다.

## 실제 모델 실행 경로

실제 추론은 아직 실행하지 않았다. 다음 명령은 선택 의존성을 설치하고 Hugging Face에서 모델을 다운로드할 수 있으므로, 모델 이용 조건과 저장 공간을 확인한 뒤 사용한다. 학습용 환경과도 분리한다. 실제 HF 실행에는 Python 3.12/3.13 환경을 우선 권장하며, 각 버전의 torch wheel 제공 여부를 확인한다.

```sh
.venv-functiongemma/bin/python -m pip install -r experiments/functiongemma/requirements-hf.txt
.venv-functiongemma/bin/python -m experiments.functiongemma.python.run_eval --backend transformers
```

`configs/baseline.json`이 체크포인트·device·토큰·시간 한도를 관리한다. 기본은 CPU float32, greedy, 입력 2048토큰, 생성 256토큰이다. MPS/CUDA는 설정을 바꿔 선택하며 지원되지 않는 장치에서 자동 fallback하지 않는다. optional 라이브러리의 범위는 첫 설치용이며 결과에 설치 버전을 기록한다. 실제로 성공한 조합은 이후 잠금 파일로 고정한다.

model revision 기본값 main은 편의상 제공한 개발 설정이다. 팀 비교에서는 모델 commit SHA로 고정해야 하며, 결과의 requested/resolved revision을 확인한다. 인증은 Hugging Face의 로컬 인증 절차를 사용하고 토큰을 설정 파일이나 코드에 넣지 않는다. 모델 저장소의 원격 코드는 실행하지 않는다.

FunctionGemma 공식 developer 문구와 chat template을 사용하고 정답·범주·split을 추론 입력에서 제외한다. 원시 특수 토큰은 보존하며 `parser.py`에서 함수 이름·인자로 변환한다. 일반 JSON 출력이나 추가 설명을 임의 보정해 정답으로 만들지 않는다. 제어 토큰 문자열을 인자에 포함하는 등 지원하지 않는 포맷은 파싱 오류로 남길 수 있다.

`max_time`은 Transformers의 협력적 시간 제한이다. 현재 계산 단계가 끝나기 전 강제 중단하지 않으므로 엄격한 프로세스 timeout이 아니다. 요청 전체 경과 시간이 예산을 넘으면 timeout으로 기록한다. 종료 토큰 없이 생성 길이를 모두 사용한 응답은 token_limit 실패다. 긴 모델 로딩·다운로드는 이 요청 시간 예산과 별개다.

## 결과

기본 출력은 Git에서 제외되는 `artifacts/functiongemma/runs/<UTC 실행ID>/`다. `--output <새 경로>`로 변경할 수 있으며 기존 디렉터리는 덮어쓰지 않는다.

| 파일 | 내용 |
|---|---|
| metadata.json | 실행 설정·Python/패키지/플랫폼·모델 revision·데이터 hash·모델 로딩 정보 |
| predictions.jsonl | 사례별 원시 응답·정규화된 호출·시간·오류·채점. 각 사례 후 flush |
| summary.json | 전체 분모 기준 정확도와 상태별 집계·요청 시간 중앙값/P95 |
| setup-error.json | 선택 의존성·다운로드·모델 초기화 실패 시 오류. 이 경우 summary는 생성하지 않음 |

시간은 토큰화+생성+디코딩이며 모델 로딩·실행기·UI 시간은 제외한다. 로딩 시간은 다운로드가 필요한 경우 그것도 포함할 수 있어 metadata에 표시한다. 오류/timeout도 정확도 분모에 포함한다. 시간 분포는 결과에 기록된 모든 시도의 측정값을 대상으로 하며 실패율과 함께 읽는다. 10개 개발 예시의 P95로 제품 지연을 결론 내리지 않는다.

현재 TTFT·메모리·Android 속도·실기기 태스크 성공은 측정하지 않는다. Ctrl+C나 프로세스 종료 시 일부 JSONL은 남을 수 있지만 summary 없는 실행을 완료된 실험으로 집계하지 않는다.

## 다음 단계

1. mock로 환경·채점 흐름 확인.
2. 실제 기본 모델 실행 후 템플릿/파서 오류와 한국어 해석 오류 구분.
3. 팀과 공통 계약·평가 사례 검토. 현재 사례는 합성 개발 데이터로만 사용.
4. 필요 시 학습·변환을 별도 폴더/환경에 추가.
5. 기기 연결 후 Android 판단·메모리·실제 코레일 흐름 검증.

상세 배경: [평가 환경 조사](../../docs/projects/baro-help/reference/functiongemma-evaluation.md). 공식 형식: [FunctionGemma formatting](https://ai.google.dev/gemma/docs/functiongemma/formatting-and-best-practices).
