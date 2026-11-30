# 요청 해석 LoRA 미세조정 (Gemma 4 E2B) — 실험 계획

- **브랜치:** `feat/ai-lora(junyoung)` (`feat/ai-long-context` 164f13d 위, LiteRT-LM 0.18.1·GPU FP32 기본)
- **결정(2026-11-28, AI 담당):** 관문 순서대로 진행, PC에서 먼저 평가, 오늘 안에 변환·폰 측정까지. 오늘 마감이라 plan skill 전체 절차 대신 이 문서로 고정한다.
- **의도:** 프롬프트+코드 확인으로 멈춘 일반화 정확도를 모델 능력으로 올린다. 앱 계약(`TripInterpretation`)과 후처리는 그대로 두고 모델 파일만 바꾼다.

## 관문

| 관문 | 내용 | 통과 / 중단 기준 |
|---|---|---|
| 0-A | 런타임 LoRA(공식 파일 유지) 가능성 | 0.20.0 AAR `EngineConfig`·`LoraConfig`에 rank 설정 없음 → **막힘, 병합 경로(A)로** (확인함) |
| 0 | 학습 없이 원본을 `.litertlm`으로 변환해 S25+에서 실행 | 중단: 실행 실패가 풀리지 않음 / holdout+fresh 정답이 공식 파일보다 5문항 넘게 낮음 / p50 5초 초과 |
| 1 | 합성 학습 데이터(정답 먼저 생성) + PC 평가 도구 | 정답 JSON 파싱 100%, 평가 세트와 같은 문장 0 |
| 2 | PC(WSL, RTX 4050) bf16 LoRA 학습, 학습 전후 PC 평가 | 중단: holdout+fresh 정답 +5%p 미만 |
| 3 | 병합 → 변환 → 폰 측정 | 변환 뒤에도 PC에서 오른 몫의 절반 이상 유지. 봉인 세트는 마지막에 한 번만 |

## 구성

- 데이터: `tools/lora/gen_data.py`(요청 생성) → `TripEvalPcTest.renderTraining`(앱과 같은 시스템 프롬프트·날짜표·이전 해석으로 렌더링, 평가 세트 겹침 제거).
- PC 평가: `TripEvalPcTest.exportPrompts` → `tools/lora/pc_eval.py`(greedy, litert-community 템플릿) → `TripEvalPcTest.scoreOutputs`(기기와 같은 `finishInterpretation`·`TripEvalScore`).
- 학습: `tools/lora/train.py`. PLE는 CPU, 나머지 GPU bf16. KV 공유층(뒤 20층)의 k·v는 대상에서 뺀다.
- 변환: WSL Ubuntu 24.04 + litert-torch 0.10.0(`litert-converter`가 Linux·Mac 전용). 템플릿은 litert-community 것으로.
- 기기 평가: `TripEvalDeviceTest -e model <파일>`로 공식 파일과 나란히 비교.

## 위험

- 변환 파일은 공식(2.59GB, QAT int2/int4)보다 크고(int4 약 4.7GB, int8 5GB 이상 보고) 느릴 수 있다. S23 메모리는 확인 필요.
- int4 병합은 학습 효과가 사라진다는 보고가 있어 int8을 기본으로 본다.
- PC(bf16 HF)와 폰(양자화·LiteRT) 점수는 다를 수 있다. 최종 판단은 폰 수치로 한다.

## 결과 (2026-11-28~30, S25+ GPU FP32, holdout 51 + fresh 47)

| 구성 | 정답 | p50 | PSS | 파일 |
|---|---|---|---|---|
| 폰 · 공식 파일(QAT) | 76/98 (42+34) | 2.3 / 2.7초 | 2.3GB | 2.59GB |
| 폰 · 원본 직접 변환(w8/emb4) | 81/98 (42+39) | 6.1 / 5.2초 | 4.4GB | 3.71GB |
| 폰 · LoRA v1 변환(w8/emb4) | 80/98 (44+36) | 6.1 / 5.1초 | 4.4GB | 3.71GB |
| PC · 원본 bf16 | 84/98 (45+39) | — | — | — |
| PC · 원본 + LoRA v1 | 82/98 (46+36) | — | — | — |

- 관문 0: 변환 파일은 폰 GPU에서 템플릿 오류 없이 돌았다. 정확도는 공식보다 높지만 속도·메모리 기준을 넘었다. AI 담당이 계속 진행을 택했다.
- 관문 2: LoRA v1(합성 1,984개 중 약 1,090개, 0.55 epoch, QLoRA r16)은 처음 보는 세트에서 효과가 없다(PC −2, 폰 −1). 중단 기준(+5%p)에 걸린다.
- 변환 손실: PC → 폰에서 원본 −3, LoRA −2로 비슷하다. 변환 경로 자체는 학습 효과를 지운다는 증거가 없다.
- 해석: 학습 손실은 0.01~0.02까지 내려갔으므로 합성 데이터 분포는 익혔다. 처음 보는 세트의 실패(경유·지원하지 않는 조건·드문 날짜 표현·상관없음의 다른 말)는 그 분포 밖이다.
