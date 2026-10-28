# FunctionGemma 1차 LoRA 준비·평가

2026-10-29 사용자 로컬 로그인 후 `train-01` 학습, PC 보류 평가, 탭의 코레일톡 route/search 시험을 실행했다. 결과는 [2026-10-29 보고서](../../../docs/reports/2026-10-29.md)에 있다. 탭 holdout suite 비교는 아직 실행하지 않았다. 기존 Q8_0 실측을 학습 후 결과로 재사용하지 않는다.

## 환경과 로그인

Windows Python 3.14.0 CPU 경로를 별도 환경에서 준비했다. NVIDIA CUDA나 AMD GPU 학습을 자동 설정하지 않는다.

```powershell
python -m venv .venv-functiongemma-train
.venv-functiongemma-train\Scripts\python.exe -m pip install torch==2.14.1+cpu --index-url https://download.pytorch.org/whl/cpu
.venv-functiongemma-train\Scripts\python.exe -m pip install -r experiments/functiongemma/requirements-train.txt
```

[공식 원본 모델](https://huggingface.co/google/functiongemma-270m-it)의 이용 조건·접근 권한을 본인 계정으로 확인한 뒤 터미널에서 로그인한다. 토큰을 명령 인자·채팅·Git에 붙이지 않는다.

```powershell
.venv-functiongemma-train\Scripts\hf.exe auth login
```

다운로드·학습·평가는 로컬에서 수행하며 모델을 HF에 업로드하지 않는다. 실제 확인한 직접 패키지는 requirements-train.txt, 전체 설치 버전은 Git 제외 `artifacts/functiongemma/tuning-v1/environment.txt`에 보존했다.

## 데이터와 학습

다음 경로의 데이터는 이미 생성했다. 재실행하려면 새 출력 폴더를 사용한다. manifest와 분할을 임의 수정하지 않는다.

```powershell
$env:PYTHONUTF8='1'
.venv-functiongemma-train\Scripts\python.exe -m experiments.functiongemma.training.data --output artifacts/functiongemma/tuning-v1/data
.venv-functiongemma-train\Scripts\python.exe -m experiments.functiongemma.training.train --data artifacts/functiongemma/tuning-v1/data --output artifacts/functiongemma/tuning-v1/train-01
```

학습 160·검증 20·보류 40건이다. 기존 공통 case.schema.json의 dev 전용 계약은 변경하지 않고 실험의 partition 필드를 별도 검증한다. 도구 이름·인자는 공통 채점기로 검증한다.

공식 assistant tool_calls 템플릿을 사용하고 추론 프롬프트가 학습 문장의 접두사인지 검사한다. 최대 1,024토큰을 넘으면 자르지 않고 실패한다. 마지막 정답 길이의 logits만 생성해 다음 정답 토큰에 cross entropy를 적용한다. 프롬프트 토큰은 loss에서 제외한다. LoRA q/v adapter만 갱신하며 holdout은 학습 실행기에서 열지 않는다.

산출물은 다음과 같다. 모두 Git 제외다.

- `metadata.json`: 설정·원본 revision·패키지·데이터 hash·상태. training_completed가 true여야 완료다.
- `base/`: 변환 전후를 비교할 동결 원본과 tokenizer.
- `steps.jsonl`, `history.json`: 진행 손실·학습 시간과 epoch별 validation 손실.
- `adapter-epoch-*/`: epoch별 adapter. 보류 정답이 아닌 validation 손실로 선택한다.
- `merged/`: 선택한 adapter를 병합한 모델. `train-01`에서 epoch 1 adapter를 병합해 생성했다.
- `setup-or-training-error.json`: 접근/설치/학습 실패 표시. `access-check/`에 401로 실패한 기록이 있으며 덮어쓰지 않는다.

## PC 평가

학습에 쓰지 않은 동일 보류셋으로 저장한 원본과 merged 모델을 각각 평가한다. `train-01`에서 아래 명령으로 실행했다.

```powershell
.venv-functiongemma-train\Scripts\python.exe -m experiments.functiongemma.training.evaluate --model artifacts/functiongemma/tuning-v1/train-01/base --cases artifacts/functiongemma/tuning-v1/data/holdout.jsonl --output artifacts/functiongemma/tuning-v1/pc-before
.venv-functiongemma-train\Scripts\python.exe -m experiments.functiongemma.training.evaluate --model artifacts/functiongemma/tuning-v1/train-01/merged --cases artifacts/functiongemma/tuning-v1/data/holdout.jsonl --output artifacts/functiongemma/tuning-v1/pc-after
```

PC float32 성능·시간은 갤럭시 Q8_0 결과와 분리한다. 파서 오류·모델 오류·timeout도 전체 분모에 남긴다.

## 탭 재시험

PC용 llama-quantize가 없어 고정 커밋의 `artifacts/device-eval/llama.cpp/convert_hf_to_gguf.py --outtype q8_0`으로 base와 merged를 같은 방식으로 변환했다. 변환한 base의 텐서는 1차 공개 GGUF와 바이트 단위로 같았지만 토크나이저 `token_type`·`clean_spaces`, `rope.freq_base_swa` 메타데이터가 달랐다. 그래서 1차 GGUF를 복사하고 merged 변환본과 데이터가 다른 텐서만 교체해 `tuned-v1.gguf`로 사용했다. 교체 대상은 `attn_q`/`attn_v` 36개다. 변환 결과를 그대로 쓰면 메타데이터 차이가 튜닝 효과와 섞인다.

기기의 `/data/local/tmp/baro-eval/`에 모델을 다른 이름으로 전송하면 CLI에서 선택할 수 있다. 기존 model.gguf는 보존한다. Git Bash에서 adb를 실행할 때는 `MSYS_NO_PATHCONV=1`을 설정한다. 설정하지 않으면 기기 경로가 Windows 경로로 바뀐다. 전송 후 기기에서 sha256을 확인한다.

1차 모델을 같은 명령으로 다시 실행해 prompt hash·입력 토큰·원문 출력이 1차 기록과 같은지 먼저 확인한다. 같으면 남은 차이는 모델 가중치다. 코레일톡 route/search는 `device/README.md`의 step 명령을 같은 요청·레시피로 실행한다.

```powershell
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> start --model-name base-v1.gguf --output artifacts/functiongemma/tuning-v1/start-before
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> suite --cases artifacts/functiongemma/tuning-v1/data/holdout.jsonl --partition holdout --output artifacts/functiongemma/tuning-v1/device-before
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.device.run --serial <실제-serial> stop
```

학습 모델 `tuned-v1.gguf`도 같은 명령·데이터로 별도 실행한다. 기기 예열·충전·실행 순서를 기록하고, 비교할 순서를 사전에 정한다. 결과가 좋아질 때까지 재측정한 실행만 고르지 않는다.

```powershell
.venv-functiongemma\Scripts\python.exe -m experiments.functiongemma.training.compare --before artifacts/functiongemma/tuning-v1/device-before --after artifacts/functiongemma/tuning-v1/device-after --output artifacts/functiongemma/tuning-v1/comparison.json
```

비교기는 사례·도구·실행기 hash·기기·양자화·템플릿·생성 기본 조건과 분모가 다르면 중지한다. 가중치 출처와 converter가 같은지는 별도 변환 기록으로도 확인해야 한다. raw 응답·오류 유형·범주별 정확도·생성 길이·시간·샘플 메모리/CPU를 비교한다.

## 검증

```powershell
$env:PYTHONUTF8='1'
.venv-functiongemma-train\Scripts\python.exe -m unittest discover -s experiments/functiongemma/tests -q
```

36개 검사에서 데이터 분리·생성 재현·정답 유출 방지·응답 전용 손실·작은 임의 Gemma의 LoRA 가중치 갱신·비교 조건·기존 회귀를 확인했다. 실제 FunctionGemma 학습·PC 보류 평가·탭 route/search 시험은 2026-10-29에 실행했다. 탭 holdout suite와 compare.py 비교는 미검증이다. [공식 함수 호출 학습 포맷](https://ai.google.dev/gemma/docs/functiongemma/finetuning-with-functiongemma)과 [PEFT LoRA](https://huggingface.co/docs/peft/developer_guides/lora)를 참고했다.
