# 갤럭시 내부 FunctionGemma 1차 평가

Windows PC + ADB + Android ARM64 네이티브 llama.cpp 경로다. 추론은 실제 탭 CPU에서 실행된다. PC Transformers, mock, LiteRT-LM 결과와 별도 조건으로 비교한다. 학습·자동 튜닝·결제는 실행하지 않는다.

## 준비

사용자가 USB 디버깅을 직접 허용해야 한다. `adb devices -l`에 표시되는 실제 serial을 사용한다. offline 에뮬레이터를 선택하지 않는다. 기기 serial은 설정 파일에 저장하지 않는다.

저장소 루트에서 PowerShell로 실행한다. SDK에 CMake 3.22.1과 NDK 28.2.13676358이 설치된 Windows 환경을 기준으로 검증했다. 다른 경로는 `-Sdk`로 지정한다.

```powershell
python -m venv .venv-functiongemma
.venv-functiongemma\Scripts\python.exe -m pip install -r benchmarks/korail/requirements.txt
adb devices -l
.\experiments\functiongemma\device\setup-device.ps1 -Serial <실제-serial>
```

setup은 고정된 llama.cpp 소스와 GGUF 모델을 내려받아 Android용 서버를 빌드·전송한다. 모델·빌드는 Git 제외 `artifacts/device-eval/`에 둔다. 모델은 약 278MiB이고, 빌드 산출물은 더 크다. 기존 소스 revision 불일치·모델 hash 불일치·실행 중인 서버가 있으면 덮어쓰지 않고 중지한다. 모델 이용 조건은 [모델 저장소](https://huggingface.co/ggml-org/functiongemma-270m-it-GGUF)를 확인한다. 원격 저장소 코드를 모델 로더로 실행하지 않는다.

## 실행·종료

아래 `<실제-serial>`과 출력 경로를 실제 값으로 교체한다. 출력 폴더는 매번 새 경로여야 한다.

```powershell
$env:PYTHONUTF8='1'
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> start --output artifacts/device-eval/startup-01
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> doctor
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> smoke --output artifacts/device-eval/smoke-01
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> suite --output artifacts/device-eval/baseline-01
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> stop
```

`start`는 탭 내부 서버를 시작하고 ready 시간을 측정한다. 루프백 `127.0.0.1:18080`에만 바인딩하고 ADB 포트 포워딩을 사용한다. LAN/클라우드 모델 호출은 없다. `stop`은 PID의 실제 실행 경로가 이번 실험 서버인지 확인한 뒤 종료한다. 파일은 지우지 않는다.

`smoke`는 영어 취소 요청·영어 도구 설명으로 함수 호출 경로를 검사한다. 한국어 성능으로 집계하지 않는다. `suite`는 기존 합성 개발 사례 10개를 독립적으로 평가한다. 정답·범주는 모델 입력에서 제외한다. 입력 최대 2,048토큰·출력 256토큰·greedy·seed 42·프롬프트 캐시 비활성이다. 런타임 문맥은 4,096토큰이며 자동 입력 잘림은 오류로 처리한다.

튜닝 비교를 위한 `start --model-name <파일명.gguf>`는 기기 실험 폴더의 모델을 선택한다. `suite --cases <파일> --partition holdout`으로 별도 보류 데이터를 사용할 수 있다. 실제 서버 model_path의 파일 hash와 사례 분모를 기록한다. 준비 상태와 비교 절차는 [training 안내](../training/README.md)를 따른다.

`metadata.json`에 기기·앱 버전·실제 모델/실행기 hash·런타임 props·참조 설정을 기록한다. `contract.json`은 해당 실행에 사용한 계약이다. `prediction-*.json`에는 원문·판정·CPU/RSS 샘플·전후 PSS/발열이 있고 `summary.json`은 집계다. 요청 실패도 분모에 남긴다. summary가 없는 실행은 완료된 시험으로 세지 않는다.

## 실제 코레일톡 감독형 조작

현재 예시는 서울·부산이 이미 선택된 코레일+ 7.1.0 홈에서 역 선택 과정을 재검증하고, 2026-11-03 09시 이후·어른 1명의 조회를 확인한다. 미래 날짜가 아니거나 화면이 다르면 수정·재관찰이 필요하다. 일반 목적의 자율 예매 프로그램이 아니다.

```powershell
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> step --request experiments/functiongemma/device/examples/route-request.json --recipe experiments/functiongemma/device/examples/route-recipe.json --output artifacts/device-eval/route-01
```

모델이 기대 함수·인자를 정확히 맞힌 경우에만 레시피를 실행한다. 실패했을 때 운영자가 대신 진행하려면 원래 prediction을 지정한다.

```powershell
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> operator --prediction artifacts/device-eval/route-01/prediction-00.json --recipe experiments/functiongemma/device/examples/route-recipe.json --reason '모델 오류를 보존하고 실행기를 별도로 확인'
```

별도 `prediction-00-operator.json`에 개입을 기록하며 원래 응답은 수정하지 않는다. 날짜·인원은 현재 감독형 예시가 자동 설정하지 않는다. 실제 앱에서 값을 맞추고 확인한 후 `search-request.json`과 `search-recipe.json`으로 같은 방식의 step/operator를 수행한다.

레시피는 실제 관찰한 정확한 text/content-desc와 전후 조건으로 작성한다. 공백이 포함된 실제 접근성 값도 그대로 사용한다. 원시 트리·화면은 로그에 저장하지 않고 화면 hash만 남긴다. 접근성에 노출되지 않는 열차 카드의 선택은 현재 실행기가 자동 처리하지 않는다. 로그인·인증정보를 request나 레시피에 넣지 않는다.

실기기 계약은 기존 도구에 `reserve_train`을 추가한 `korail-device-v0.1` 확장이지만 예약 레시피는 아직 없다. 사용자 조건을 확인한 `reviewed_trip`과 검증한 화면 단계가 필요하다. 결제·발권 관련 버튼 및 감지된 결제 화면에서의 추가 조작은 차단한다. 예약·결제 직전 전체 흐름은 아직 미검증이다.

## 검증

```powershell
$env:PYTHONUTF8='1'
.venv-functiongemma\Scripts\python.exe -m unittest discover -s experiments/functiongemma/tests -v
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.python.run_eval --backend mock
git diff --check
```

측정 지표의 정의와 제한은 [실기기 평가 개념](../../../docs/projects/baro-help/guide/device-evaluation.md)을 따른다.
