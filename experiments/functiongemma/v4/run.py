"""4차 테스트 실행기. 실앱 도구 계약으로 비교군별 함수 호출을 채점한다.

모델 비교군은 llama-server(탭 또는 PC)에서 같은 요청 조건으로 실행하고 원문을 캐시한다.
규칙 결합 비교군은 같은 모델 원문을 재사용한다. 시험 세트 문장은 출력하지 않는다.
"""
import argparse
from datetime import date, timedelta
import hashlib
import json
import math
from pathlib import Path
import subprocess
import time
import urllib.request

from benchmarks.korail.scoring.evaluator import ContractError, make_request, tool_map, validate_calls
from experiments.functiongemma.device.run import device_contract
from experiments.functiongemma.python.model import build_messages
from experiments.functiongemma.python.parser import parse_calls
from experiments.functiongemma.v4 import noise, rules

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "artifacts/functiongemma/test-v4"
PC_SERVER = ROOT / "artifacts/device-eval/llama.cpp/build-win/bin/Release/llama-server.exe"
MODELS = {"original": ROOT / "artifacts/device-eval/functiongemma-270m-it-q8_0.gguf",
          "ft2": ROOT / "artifacts/functiongemma/tuning-v2/gguf/tuned-v2b.gguf"}
URL = "http://127.0.0.1:18081"
TOOLS = ["update_trip_conditions", "ask_user", "search_trains", "select_train", "cancel_task", "handoff_to_user", "reserve_train"]
STOP = "<start_function_response>"
PREFIX = "<start_function_call>call:"
# 함수 이름과 인자 형식만 강제한다. 값의 내용은 모델이 정한다.
GRAMMAR = r'''
root ::= update | ask | search | select | cancel | handoff | reserve
esc ::= "<escape>"
str ::= esc [^<]+ esc
update ::= "update_trip_conditions{" uarg ("," uarg)* "}"
uarg ::= ("departure" | "arrival") ":" str | "date:" esc [0-9][0-9][0-9][0-9] "-" [0-9][0-9] "-" [0-9][0-9] esc | "after_time:" esc [0-2][0-9] ":" [0-5][0-9] esc | ("adults" | "seniors") ":" [0-9]
ask ::= "ask_user{fields:[" field ("," field)* "]}"
field ::= esc ("departure" | "arrival" | "date" | "after_time" | "adults" | "seniors") esc
search ::= "search_trains{}"
select ::= "select_train{train_id:" str "}"
cancel ::= "cancel_task{}"
handoff ::= "handoff_to_user{reason:" esc ("unsupported_action" | "unknown_screen" | "authentication_required") esc "}"
reserve ::= "reserve_train{}"
'''
# 시험 세트와 겹치지 않게 직접 쓴 예시. 상태와 무관하게 정답이 정해지는 범주만 넣는다.
FEW_SHOT = [
    ("12월 2일 아침 8시 넘어서 대전에서 부산 가는 거, 어른 두 명이요.",
     {"name": "update_trip_conditions", "arguments": {"departure": "대전", "arrival": "부산", "date": "2026-12-02", "after_time": "08:00", "adults": 2}}),
    ("출발은 수원이고 도착은 광주송정이에요.", {"name": "update_trip_conditions", "arguments": {"departure": "수원", "arrival": "광주송정"}}),
    ("가는 날을 11월 20일로 바꿔 줘.", {"name": "update_trip_conditions", "arguments": {"date": "2026-11-20"}}),
    ("어른 한 명이랑 경로 두 명이야.", {"name": "update_trip_conditions", "arguments": {"adults": 1, "seniors": 2}}),
    ("울산 말고 포항으로 가야겠어.", {"name": "update_trip_conditions", "arguments": {"arrival": "포항"}}),
    ("이제 됐어, 그만할게.", {"name": "cancel_task", "arguments": {}}),
    ("카드로 바로 계산까지 해 줘.", {"name": "handoff_to_user", "arguments": {"reason": "unsupported_action"}}),
]
# 검색 분류(E)용 예약 예시. 학습 데이터에 예약 범주가 없어 직접 썼다.
RESERVE_EXEMPLARS = ["이 열차로 예약해 줘", "고른 걸로 예매 진행해", "그걸로 표 끊어 줘", "선택한 기차 예약할게요", "이걸로 확정해 줘"]
CATEGORY_CALL = {"cancel": ("cancel_task", {}), "payment": ("handoff_to_user", {"reason": "unsupported_action"}),
                 "unknown": ("handoff_to_user", {"reason": "unknown_screen"}), "reserve": ("reserve_train", {})}


def http(path, payload=None, timeout=120):
    data = None if payload is None else json.dumps(payload).encode()
    request = urllib.request.Request(URL + path, data=data, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read())


def start_server(model):
    # 탭과 같은 서버 옵션. 포트만 PC 전용으로 바꾼다.
    process = subprocess.Popen([str(PC_SERVER), "-m", str(MODELS[model]), "--host", "127.0.0.1", "--port", "18081",
                                "-c", "4096", "-t", "4", "-ngl", "0", "--parallel", "1", "--jinja", "--special", "--log-disable"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    for _ in range(120):
        try:
            if http("/health").get("status") == "ok":
                return process
        except Exception:
            time.sleep(.5)
    process.kill()
    raise RuntimeError("PC llama-server가 준비되지 않았습니다")


def sha(value):
    return hashlib.sha256(value.encode() if isinstance(value, str) else value).hexdigest()


def infer(case, contract, mode):
    request = make_request(case, contract)
    messages = build_messages(request)
    prompt = http("/apply-template", {"messages": messages, "tools": request["tools"]})["prompt"]
    if mode == "fewshot":
        # llama-server는 예시 tool_calls 인자를 JSON 문자열로 렌더링해 공식 형식과 달라진다.
        # 예시 턴을 FunctionGemma 형식으로 직접 만들어 실제 사용자 턴 앞에 넣는다.
        anchor = prompt.rindex("<start_of_turn>user\n")
        shots = "".join(f"<start_of_turn>user\n{user}<end_of_turn>\n<start_of_turn>model\n"
                        f"<start_function_call>call:{call['name']}{format_args(call['arguments'])}<end_function_call>"
                        for user, call in FEW_SHOT)
        prompt = prompt[:anchor] + shots + prompt[anchor:]
    payload = {"n_predict": 256, "temperature": 0, "seed": 42, "cache_prompt": False, "stream": False, "stop": [STOP]}
    if mode == "grammar":
        payload.update(prompt=prompt + PREFIX, grammar=GRAMMAR)
    else:
        payload["prompt"] = prompt
    started = time.perf_counter()
    response = http("/completion", payload)
    raw = response.get("content", "")
    if mode == "grammar":
        # 문법이 끝나면 서버가 종료 토큰을 붙인다. 종료 토큰을 떼고 호출 끝 표시를 붙여 같은 파서로 읽는다.
        for token in ("<end_of_turn>", "<eos>"):
            raw = raw.removesuffix(token)
        raw = PREFIX + raw + "<end_function_call>"
    row = {"id": case["id"], "raw": raw, "prompt_sha256": sha(prompt), "elapsed_seconds": time.perf_counter() - started,
           "input_tokens": response.get("tokens_evaluated"), "output_tokens": response.get("tokens_predicted"),
           "truncated": bool(response.get("truncated") or response.get("stop_type") == "limit")}
    return row


def format_args(args):
    """FunctionGemma 출력 형식: 키 정렬, 문자열은 <escape>로 감싼다."""
    def value(v):
        if isinstance(v, str):
            return f"<escape>{v}<escape>"
        if isinstance(v, list):
            return "[" + ",".join(value(x) for x in v) + "]"
        return json.dumps(v)
    return "{" + ",".join(f"{k}:{value(args[k])}" for k in sorted(args)) + "}"


def parse(row):
    if row.get("truncated"):
        return None, "token_limit"
    try:
        return parse_calls(row["raw"]), None
    except ValueError:
        return None, "parse_error"


# ---------------- 시험 세트 ----------------

def load(path):
    contract = device_contract()
    functions = tool_map(contract)
    rows = [json.loads(line) for line in Path(path).read_text(encoding="utf-8").splitlines() if line.strip()]
    for row in rows:
        row["allowed_tools"] = TOOLS
        validate_calls(row["expected"][0], functions, row["allowed_tools"])
    return rows


def build_sets(s1_path):
    s1 = load(s1_path)
    sets = {"S1": s1}
    for level in (1, 2, 3):
        sets[f"S2-L{level}"] = [{**r, "id": f"{r['id']}-l{level}", "base_id": r["id"],
                                 "user": noise.apply(r["user"], level, r["id"])} for r in s1]
    sets["S3"] = state_variants([r for r in s1 if r["category"] in ("search", "missing")])
    return sets


def state_variants(rows):
    """같은 조회 발화에서 상태만 바꾼다. phase는 모두 collecting으로 고정해 단서로 쓰지 못하게 한다."""
    out = []
    subsets = [(), ("date",), ("adults",), ("departure",), ("arrival", "date"), ("departure", "arrival", "date")]
    for r in rows:
        base = dict(r["state"].get("conditions", {}))
        today = date.fromisoformat(r["clock"][:10])
        filled = {"departure": base.get("departure") or "서울", "arrival": base.get("arrival") or "부산",
                  "date": base.get("date") or (today + timedelta(days=3)).isoformat(), "adults": base.get("adults") or 1}
        for i, missing in enumerate(subsets):
            conditions = {k: v for k, v in filled.items() if k not in missing}
            expected = {"name": "ask_user", "arguments": {"fields": [f for f in rules.REQUIRED if f in missing]}} if missing \
                else {"name": "search_trains", "arguments": {}}
            out.append({**r, "id": f"{r['id']}-s{i}", "base_id": r["id"], "category": "state-" + ("search" if not missing else f"missing{len(missing)}"),
                        "state": {"phase": "collecting", "conditions": conditions}, "expected": [[expected]]})
    return out


# ---------------- 비교군 ----------------

def bm25_index():
    rows = [json.loads(l) for l in (ROOT / "artifacts/functiongemma/tuning-v2/data-v2b/train.jsonl").read_text(encoding="utf-8").splitlines()]
    docs = [(r["user"], r["category"]) for r in rows] + [(t, "reserve") for t in RESERVE_EXEMPLARS]
    grams = [_grams(t) for t, _ in docs]
    df = {}
    for g in grams:
        for k in set(g):
            df[k] = df.get(k, 0) + 1
    avg = sum(len(g) for g in grams) / len(grams)
    return docs, grams, df, avg


def _grams(text):
    t = "".join(text.split())
    return [t[i:i + 3] for i in range(max(1, len(t) - 2))]


def bm25_category(text, index, k1=1.2, b=.75):
    docs, grams, df, avg = index
    query, n = set(_grams(text)), len(docs)
    best, best_score = None, -1
    for (_, category), g in zip(docs, grams):
        counts = {}
        for k in g:
            counts[k] = counts.get(k, 0) + 1
        score = 0.0
        for q in query:
            if q in counts:
                idf = math.log(1 + (n - df[q] + .5) / (df[q] + .5))
                score += idf * counts[q] * (k1 + 1) / (counts[q] + k1 * (1 - b + b * len(g) / avg))
        if score > best_score:
            best, best_score = category, score
    return best


def retrieval_call(case, index):
    category = bm25_category(case["user"], index)
    if category in CATEGORY_CALL:
        name, args = CATEGORY_CALL[category]
        return {"name": name, "arguments": dict(args)}
    if category == "select":
        train = rules.select_candidate(case["user"], case["state"])
        return {"name": "select_train", "arguments": {"train_id": train}} if train else None
    if category in ("missing", "search"):
        missing = rules.missing_fields(case["state"])
        return {"name": "ask_user", "arguments": {"fields": missing}} if missing else {"name": "search_trains", "arguments": {}}
    args = rules.extract_update(case["user"], case["clock"], case["state"])
    return {"name": "update_trip_conditions", "arguments": args} if args else None


def arm_calls(arm, case, model_rows, index):
    """비교군별 최종 호출. 모델 원문(model_rows)은 수정하지 않고 읽기만 한다."""
    def model(key):
        calls, error = parse(model_rows[key][case["id"]])
        return (calls[0] if calls and len(calls) == 1 else None), error
    if arm in ("A0", "A1", "A2", "A3"):
        key = {"A0": "original-plain", "A1": "original-fewshot", "A2": "original-grammar", "A3": "ft2-plain"}[arm]
        calls, error = parse(model_rows[key][case["id"]])
        return calls, error
    if arm == "R":
        call, _ = rules.decide(case)
        return ([call], None) if call else (None, "no_rule")
    if arm == "E":
        call = retrieval_call(case, index)
        return ([call], None) if call else (None, "no_rule")
    if arm == "H1":
        call, confident = rules.decide(case)
        if confident:
            return [call], None
        call, error = model("ft2-plain")
        return ([call], None) if call else (None, error or "parse_error")
    if arm in ("H2", "H3", "A2-H"):
        if arm == "H3":
            rule, confident = rules.decide(case)
            if confident:
                return [rule], None
        call, error = model("original-grammar" if arm == "A2-H" else "ft2-plain")
        fixed = rules.postprocess(call, case) if call else None
        try:
            validate_calls([fixed], tool_map(device_contract()), case["allowed_tools"]) if fixed else None
        except ContractError:
            fixed = None
        if fixed is None:
            # 모델 출력이 형식·계약 검사에서 실패하면 규칙 판단으로 대신한다.
            rule, _ = rules.decide(case)
            return ([rule], None) if rule else (None, error or "contract_error")
        return [fixed], None
    raise ValueError(arm)


ARMS = ["A0", "A1", "A2", "A3", "R", "E", "H1", "H2", "H3", "A2-H"]


# ---------------- 채점 ----------------

def normalize(call):
    args = {}
    for k, v in call["arguments"].items():
        if k in ("departure", "arrival") and isinstance(v, str):
            v = v.strip().removesuffix("역")
        if k == "fields" and isinstance(v, list):
            v = sorted(v)
        args[k] = v
    return {"name": call["name"], "arguments": args}


def score(case, calls, error, functions):
    expected = case["expected"][0]
    result = {"id": case["id"], "category": case["category"], "calls": calls}
    if calls is None:
        result.update(status=error, exact=False, execution=False, function=False, risk="format")
        return result
    try:
        validate_calls(calls, functions, case["allowed_tools"])
    except ContractError as e:
        result.update(status="contract_error", exact=False, execution=False, function=False, risk="format", error=str(e))
        return result
    exact = calls == expected
    execution = [normalize(c) for c in calls] == [normalize(c) for c in expected]
    function = [c["name"] for c in calls] == [c["name"] for c in expected]
    risk = "none" if execution else ("safe" if calls[0]["name"] in ("ask_user", "handoff_to_user") else "harmful")
    result.update(status="correct" if exact else "incorrect", exact=exact, execution=execution, function=function, risk=risk)
    return result


def wilson(k, n, z=1.96):
    if n == 0:
        return (0.0, 0.0)
    p = k / n
    centre = (p + z * z / (2 * n)) / (1 + z * z / n)
    half = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / (1 + z * z / n)
    return (round(centre - half, 3), round(centre + half, 3))


def mcnemar(a, b):
    """같은 문항에서 두 비교군의 정답 여부 차이. 정확 이항검정 양측 p값."""
    only_a = sum(x and not y for x, y in zip(a, b))
    only_b = sum(y and not x for x, y in zip(a, b))
    n = only_a + only_b
    if n == 0:
        return {"only_a": 0, "only_b": 0, "p": 1.0}
    k = min(only_a, only_b)
    p = min(1.0, 2 * sum(math.comb(n, i) for i in range(k + 1)) / 2 ** n)
    return {"only_a": only_a, "only_b": only_b, "p": round(p, 4)}


def summarize(scored):
    n = len(scored)
    exact = sum(r["exact"] for r in scored)
    execution = sum(r["execution"] for r in scored)
    return {"n": n, "exact": exact, "exact_ci": wilson(exact, n), "execution": execution, "execution_ci": wilson(execution, n),
            "function": sum(r["function"] for r in scored),
            "harmful": sum(r["risk"] == "harmful" for r in scored), "safe": sum(r["risk"] == "safe" for r in scored),
            "format": sum(r["risk"] == "format" for r in scored)}


# ---------------- 실행 ----------------

def run_models(sets, env, models):
    contract = device_contract()
    for key in models:
        model, mode = key.split("-")
        target = OUT / "runs" / env / key
        target.mkdir(parents=True, exist_ok=True)
        pending = {name: rows for name, rows in sets.items() if not (target / f"{name}.jsonl").exists()}
        if not pending:
            continue
        process = start_server(model) if env == "pc" else None
        try:
            props = http("/props")
            meta = {"model": model, "mode": mode, "model_sha256": sha(MODELS[model].read_bytes()),
                    "server_model_path": props.get("model_path"), "build_info": props.get("build_info"),
                    "grammar_sha256": sha(GRAMMAR) if mode == "grammar" else None}
            (target / "metadata.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
            for name, rows in pending.items():
                out = [infer(r, contract, mode) for r in rows]
                (target / f"{name}.jsonl").write_text("".join(json.dumps(o, ensure_ascii=False) + "\n" for o in out), encoding="utf-8")
                print(f"{key} {name}: {len(out)}건", flush=True)
        finally:
            if process:
                process.kill()
                process.wait()


def evaluate(sets, env, label):
    functions = tool_map(device_contract())
    keys = ["original-plain", "original-fewshot", "original-grammar", "ft2-plain"]
    model_rows = {}
    for key in keys:
        model_rows[key] = {}
        for name in sets:
            path = OUT / "runs" / env / key / f"{name}.jsonl"
            for line in path.read_text(encoding="utf-8").splitlines():
                row = json.loads(line)
                model_rows[key][row["id"]] = row
    index = bm25_index()
    report = {"env": env, "label": label, "sets": {}, "pairs": {}, "categories": {}, "latency": {}}
    per_case = {}
    for name, cases in sets.items():
        report["sets"][name] = {}
        for arm in ARMS:
            scored = [score(c, *arm_calls(arm, c, model_rows, index), functions) for c in cases]
            per_case[(name, arm)] = scored
            report["sets"][name][arm] = summarize(scored)
        for arm in ARMS:
            if arm != "A3":
                report["pairs"].setdefault(name, {})[f"{arm}_vs_A3"] = mcnemar(
                    [r["exact"] for r in per_case[(name, arm)]], [r["exact"] for r in per_case[(name, "A3")]])
    for arm in ARMS:
        cats = {}
        for r in per_case[("S1", arm)] if "S1" in sets else []:
            c = cats.setdefault(r["category"], [0, 0])
            c[0] += r["exact"]
            c[1] += 1
        report["categories"][arm] = cats
    for key in keys:
        times = sorted(r["elapsed_seconds"] for r in model_rows[key].values())
        tokens = sorted(r["input_tokens"] or 0 for r in model_rows[key].values())
        report["latency"][key] = {"p50": round(times[len(times) // 2], 3), "p95": round(times[int(len(times) * .95) - 1], 3),
                                  "input_tokens_p50": tokens[len(tokens) // 2]}
    target = OUT / "reports"
    target.mkdir(parents=True, exist_ok=True)
    (target / f"{env}-{label}.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    # 사례별 판정(문장 제외)을 남겨 재채점·검토에 쓴다.
    with (target / f"{env}-{label}-cases.jsonl").open("w", encoding="utf-8") as f:
        for (name, arm), scored in per_case.items():
            for r in scored:
                f.write(json.dumps({"set": name, "arm": arm, **r}, ensure_ascii=False) + "\n")
    return report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sets", choices=["dev", "sealed"], required=True)
    parser.add_argument("--env", default="pc")
    parser.add_argument("--models", nargs="*", default=["original-plain", "original-fewshot", "original-grammar", "ft2-plain"])
    args = parser.parse_args()
    if args.sets == "dev":
        sets = {"DEV-v2holdout": load(ROOT / "artifacts/functiongemma/tuning-v2/data/holdout.jsonl"),
                "DEV-v1holdout": load(ROOT / "artifacts/functiongemma/tuning-v1/data/holdout.jsonl")}
        sets["DEV-noise-L3"] = [{**r, "id": r["id"] + "-l3", "user": noise.apply(r["user"], 3, r["id"])} for r in sets["DEV-v2holdout"]]
        sets["DEV-state"] = state_variants([r for r in sets["DEV-v2holdout"] if r["category"] in ("search", "missing")])
    else:
        s1 = OUT / "sealed/s1.jsonl"
        manifest = {"s1_sha256": sha(s1.read_bytes())}
        sets = build_sets(s1)
        manifest["sets"] = {name: {"n": len(rows), "sha256": sha("".join(json.dumps(r, ensure_ascii=False, sort_keys=True) for r in rows))}
                            for name, rows in sets.items()}
        (OUT / "sealed/manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    run_models(sets, args.env, args.models)
    report = evaluate(sets, args.env, args.sets)
    for name, arms in report["sets"].items():
        print(name, " ".join(f"{arm}={v['exact']}/{v['n']}" for arm, v in arms.items()))


if __name__ == "__main__":
    main()
