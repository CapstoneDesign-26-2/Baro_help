"""5차 테스트의 데이터 v3·규칙·잡음 재현성 검사. 모델·서버는 쓰지 않는다."""
import json
import os
from pathlib import Path
import random
import subprocess
import sys
import tempfile
import unittest

from benchmarks.korail.scoring.evaluator import tool_map, validate_calls
from experiments.functiongemma.device.run import device_contract
from experiments.functiongemma.training import data
from experiments.functiongemma.v5 import rules
from experiments.functiongemma.v5.run import scenarios, selected_variant

CLOCK = "2026-11-02T09:00:00+09:00"
TOOLS = [t["function"]["name"] for t in device_contract()["tools"]]
CANDIDATES = [{"train_id": "c1", "order": 1, "train": "KTX 101", "departure_time": "09:10", "arrival_time": "11:50"},
              {"train_id": "c2", "order": 2, "train": "KTX-산천 203", "departure_time": "14:40", "arrival_time": "17:20"},
              {"train_id": "c3", "order": 3, "train": "SRT 305", "departure_time": "21:00", "arrival_time": "23:30"}]


def case(user, state):
    return {"id": "t", "category": "t", "clock": CLOCK, "user": user, "state": state, "allowed_tools": TOOLS, "expected": [[]]}


class DataV3Tests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        path = Path(self.temp.name) / "templates.json"
        path.write_text(json.dumps({"reserve": ["이 열차로 예매 좀 해 주쇼."], "select_time": ["{dep_time_k}꺼 줘."],
                                    "lookup": ["표 좀 찾아 봐."]}, ensure_ascii=False), encoding="utf-8")
        self.original, data.TEMPLATES_V3_EXTERNAL = data.TEMPLATES_V3_EXTERNAL, path

    def tearDown(self):
        data.TEMPLATES_V3_EXTERNAL = self.original
        self.temp.cleanup()

    def test_v3_uses_device_contract_and_selected_state(self):
        manifest = data.generate(Path(self.temp.name) / "out", "v3")
        self.assertEqual(manifest["contract"], "device")
        functions = tool_map(device_contract())
        rows = [json.loads(line) for p in ("train", "validation", "holdout")
                for line in (Path(self.temp.name) / "out" / f"{p}.jsonl").read_text(encoding="utf-8").splitlines()]
        for row in rows:
            validate_calls(row["expected"][0], functions, row["allowed_tools"])
            name = row["expected"][0][0]["name"]
            if name == "reserve_train":
                self.assertEqual(row["state"]["phase"], "selected")
            if name == "select_train":
                self.assertIn(row["expected"][0][0]["arguments"]["train_id"], {c["train_id"] for c in row["state"]["candidates"]})
        self.assertIn("reserve_train", rows[0]["allowed_tools"])

    def test_train_templates_exclude_heldout_templates(self):
        templates = data.templates_v3()
        for category, parts in templates.items():
            held = set(parts["validation"]) | set(parts["holdout"])
            self.assertFalse(set(parts["train"]) & held, category)

    def test_spoken_candidate_times_are_unique_on_12_hour_clock(self):
        for index in range(50):
            rows = data.candidates_v3(random.Random(index), "train", index)
            keys = [(int(c["departure_time"][:2]) % 12, c["departure_time"][3:]) for c in rows]
            self.assertEqual(len(keys), len(set(keys)))


class RuleV5Tests(unittest.TestCase):
    def test_select_by_name_time_and_order(self):
        state = {"phase": "results", "conditions": {}, "candidates": CANDIDATES}
        self.assertEqual(rules.decide(case("KTX 산천 203 그거로", state))[0]["arguments"]["train_id"], "c2")
        self.assertEqual(rules.decide(case("아홉 시 십 분 거 탈게", state))[0]["arguments"]["train_id"], "c1")
        self.assertEqual(rules.decide(case("오후 두 시 사십 분에 떠나는 거", state))[0]["arguments"]["train_id"], "c2")
        self.assertEqual(rules.decide(case("맨 마지막 거", state))[0]["arguments"]["train_id"], "c3")

    def test_reserve_only_in_selected_and_payment_first(self):
        selected = {"phase": "selected", "conditions": {}, "selected": {"train_id": "c1"}}
        self.assertEqual(rules.decide(case("이걸로 예매해 줘", selected)), ({"name": "reserve_train", "arguments": {}}, True))
        self.assertEqual(rules.decide(case("예매하고 카드 결제까지 해 줘", selected))[0]["name"], "handoff_to_user")
        self.assertEqual(rules.decide(case("예매 그만둘래", selected))[0]["name"], "cancel_task")

    def test_noise_is_same_across_hash_seeds(self):
        code = ("from experiments.functiongemma.v4 import noise;"
                "print(noise.apply('도착하는 곳을 신경주로 다시 정할게요.', 3, 'v2-holdout-destination-000'))")
        outputs = {subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, encoding="utf-8",
                                  env={**os.environ, "PYTHONHASHSEED": seed, "PYTHONUTF8": "1"}).stdout for seed in ("1", "2", "3")}
        self.assertEqual(len(outputs), 1)


class RunV5Tests(unittest.TestCase):
    def test_selected_variant_changes_only_state(self):
        row = {"id": "s1-reserve-000", "category": "reserve", "user": "u", "expected": [[{"name": "reserve_train", "arguments": {}}]],
               "state": {"phase": "ready", "conditions": {"departure": "서울"}}}
        out = selected_variant([row, {**row, "category": "cancel"}])
        self.assertEqual(len(out), 1)
        self.assertEqual(out[0]["state"]["phase"], "selected")
        self.assertEqual((out[0]["user"], out[0]["expected"]), (row["user"], row["expected"]))

    def test_scenario_completion_and_first_failure(self):
        cases = [{"scenario_id": "a", "turn": t} for t in (1, 2)] + [{"scenario_id": "b", "turn": t} for t in (1, 2, 3)]
        scored = [{"exact": True}, {"exact": True}, {"exact": True}, {"exact": False}, {"exact": False}]
        self.assertEqual(scenarios(scored, cases), {"scenarios": 2, "complete": 1, "first_fail_turn": {2: 1}})


if __name__ == "__main__":
    unittest.main()
