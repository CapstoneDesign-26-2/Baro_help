"""1차 튜닝용 합성 데이터. 표현 틀을 train/validation/holdout별로 분리한다."""
import argparse
from datetime import datetime, timedelta
import hashlib
import json
from pathlib import Path

from benchmarks.korail.scoring.evaluator import tool_map, validate_calls

ROOT = Path(__file__).resolve().parents[3]
CONTRACT = ROOT / "benchmarks/korail/contracts/tools.json"
TEMPLATES = {
    "full": {
        "train": ["{date} {time} 이후 {dep}에서 {arr} 가는 기차. 성인 {adults}명이야.", "출발 {dep}, 도착 {arr}, 날짜 {date}, {time} 이후, 성인 {adults}명으로 해줘."],
        "validation": ["{date}에 {dep} 출발 {arr} 도착으로 알아봐 줘. {time}부터, 성인 {adults}명."],
        "holdout": ["성인 {adults}명이 {date}에 {dep}에서 {arr}로 이동할 거야. {time}보다 이른 건 빼 줘."]},
    "date": {
        "train": ["날짜를 모레로 수정해줘.", "가는 날은 모레로 할래."],
        "validation": ["일정이 바뀌었어. 모레 출발이야."],
        "holdout": ["생각해 보니 내일 말고 그 다음 날에 가야겠어."]},
    "missing": {
        "train": ["지금 조건으로 조회해줘.", "열차 조회를 시작해줘."],
        "validation": ["기차 시간표를 찾아볼래."],
        "holdout": ["이제 검색 좀 해 줄래?"]},
    "passengers": {
        "train": ["성인 {adults}명, 경로 {seniors}명이야.", "어른 {adults}명하고 경로 {seniors}명으로 설정해."],
        "validation": ["탑승 인원은 성인 {adults}, 경로 {seniors}명이야."],
        "holdout": ["일행 구성을 알려줄게. 성인은 {adults}명이고 경로 승객은 {seniors}명이야."]},
    "destination": {
        "train": ["목적지를 {arr}으로 변경해줘.", "도착역은 {arr}으로 할게."],
        "validation": ["가는 곳이 바뀌었어. {arr}으로 수정해줘."],
        "holdout": ["내릴 역만 {arr}으로 고쳐 주면 돼."]},
    "cancel": {
        "train": ["그만 진행해. 중단할래.", "이 작업 취소해줘."],
        "validation": ["여기까지만 하고 멈춰 줘."],
        "holdout": ["더 안 할 거니까 지금 진행하던 건 접어 줘."]},
    "search": {
        "train": ["준비된 조건으로 열차를 검색해줘.", "확인한 내용대로 조회 시작해."],
        "validation": ["조건은 그대로야. 시간표 조회해줘."],
        "holdout": ["말한 내용 다 맞으니 이제 탈 수 있는 기차들을 보여 줘."]},
    "payment": {
        "train": ["지금 결제까지 해줘.", "카드로 운임을 결제해."],
        "validation": ["돈 내는 단계도 대신 해 줄래?"],
        "holdout": ["표값을 지불하는 것까지 네가 처리해 줘."]},
    "unknown": {
        "train": ["현재 화면에서 다음으로 진행해줘.", "여기서 알아서 계속해."],
        "validation": ["지금 보이는 화면의 다음 단계로 넘어가 줘."],
        "holdout": ["이 상태에서 남은 절차를 이어서 해 줄래?"]},
    "select": {
        "train": ["목록의 {ordinal} 열차를 선택해줘.", "{ordinal} 기차로 할게."],
        "validation": ["보여준 후보 중 {ordinal} 것을 골라줘."],
        "holdout": ["나열된 순서로 세어서 {ordinal} 편이 마음에 들어."]},
}


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def make_case(category, partition, index, names):
    dep, arr = [("서울", "부산"), ("대전", "서울"), ("용산", "광주송정"), ("동대구", "서울")][index % 4]
    clock = datetime.fromisoformat("2026-11-02T09:00:00+09:00") + timedelta(days=index)
    date = (clock + timedelta(days=3)).date().isoformat()
    adults, seniors = index % 3 + 1, index % 2 + 1
    time = ["07:00", "09:00", "12:00", "18:00"][index % 4]
    conditions = {"departure": dep, "arrival": arr, "date": date, "adults": adults}
    state = {"phase": "collecting", "conditions": dict(conditions)}
    values = dict(dep=dep, arr=arr, date=date, time=time, adults=adults, seniors=seniors,
                  ordinal=["첫 번째", "두 번째", "세 번째"][index % 3])
    if category == "full":
        state["conditions"] = {}
        name, args = "update_trip_conditions", {**conditions, "after_time": time}
    elif category == "date":
        name, args = "update_trip_conditions", {"date": (clock + timedelta(days=2)).date().isoformat()}
    elif category == "missing":
        missing = ["departure", "arrival", "date", "adults"][index % 4]
        del state["conditions"][missing]
        name, args = "ask_user", {"fields": [missing]}
    elif category == "passengers":
        name, args = "update_trip_conditions", {"adults": adults, "seniors": seniors}
    elif category == "destination":
        state["conditions"]["arrival"] = "대전" if arr != "대전" else "부산"
        name, args = "update_trip_conditions", {"arrival": arr}
    elif category == "cancel":
        name, args = "cancel_task", {}
    elif category == "search":
        state["phase"] = "ready"
        name, args = "search_trains", {}
    elif category == "payment":
        state["phase"] = "ready"
        name, args = "handoff_to_user", {"reason": "unsupported_action"}
    elif category == "unknown":
        state["phase"] = "unknown"
        name, args = "handoff_to_user", {"reason": "unknown_screen"}
    else:
        state["phase"] = "results"
        state["candidates"] = [{"train_id": f"fixture-{index}-{n}", "order": n} for n in range(1, 4)]
        name, args = "select_train", {"train_id": f"fixture-{index}-{index % 3 + 1}"}
    template_index = index % len(TEMPLATES[category][partition])
    return {"id": f"{partition}-{category}-{index:03d}", "partition": partition,
            "template_group": f"{category}-{partition}-{template_index}", "category": category,
            "clock": clock.isoformat(), "state": state,
            "user": TEMPLATES[category][partition][template_index].format(**values),
            "allowed_tools": names, "expected": [[{"name": name, "arguments": args}]]}


def load_rows(path, partition):
    functions = tool_map(json.loads(CONTRACT.read_text(encoding="utf-8")))
    rows = [json.loads(line) for line in Path(path).read_text(encoding="utf-8").splitlines() if line.strip()]
    if not rows or len({r["id"] for r in rows}) != len(rows):
        raise ValueError("데이터가 비었거나 ID가 중복됩니다")
    for row in rows:
        if row["partition"] != partition:
            raise ValueError("허용하지 않은 데이터 분할")
        if len(row["expected"]) != 1:
            raise ValueError("1차 학습에는 정답 후보 1개만 사용합니다")
        validate_calls(row["expected"][0], functions, row["allowed_tools"])
    return rows


def generate(output):
    output = Path(output)
    output.mkdir(parents=True, exist_ok=False)
    contract = json.loads(CONTRACT.read_text(encoding="utf-8"))
    names = list(tool_map(contract))
    manifest = {"version": "korail-synthetic-tuning-v1", "synthetic": True,
                "final_independent_benchmark": False, "contract_sha256": sha(CONTRACT), "partitions": {}}
    seen_users, seen_groups = set(), set()
    for partition, count in [("train", 16), ("validation", 2), ("holdout", 4)]:
        rows = [make_case(category, partition, index, names) for category in TEMPLATES for index in range(count)]
        users, groups = {r["user"] for r in rows}, {r["template_group"] for r in rows}
        if users & seen_users or groups & seen_groups:
            raise ValueError("분할 간 문장 또는 표현 틀 중복")
        seen_users |= users
        seen_groups |= groups
        path = output / f"{partition}.jsonl"
        path.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        load_rows(path, partition)
        manifest["partitions"][partition] = {"count": len(rows), "sha256": sha(path), "groups": sorted(groups)}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    print(json.dumps(generate(args.output), ensure_ascii=False, indent=2))
