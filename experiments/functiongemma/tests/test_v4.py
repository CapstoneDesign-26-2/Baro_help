"""4차 테스트의 규칙·잡음·채점 검사. 모델·서버는 쓰지 않는다."""
import unittest

from experiments.functiongemma.v4 import noise, rules
from experiments.functiongemma.v4.run import format_args, mcnemar, normalize, parse, score, state_variants, wilson
from benchmarks.korail.scoring.evaluator import tool_map
from experiments.functiongemma.device.run import device_contract

CLOCK = "2026-11-02T09:00:00+09:00"


def case(user, state=None, expected=None):
    return {"id": "t", "category": "t", "clock": CLOCK, "user": user, "state": state or {"phase": "collecting", "conditions": {}},
            "allowed_tools": [t["function"]["name"] for t in device_contract()["tools"]], "expected": [[expected]] if expected else [[]]}


class RuleTests(unittest.TestCase):
    def test_longest_station_and_roles(self):
        self.assertEqual(rules.stations("김천구미에서 동대구로 가요"), {"departure": "김천구미", "arrival": "동대구"})
        self.assertEqual(rules.stations("부산 말고 대전으로 바꿔 줘", {"conditions": {"arrival": "부산"}}), {"arrival": "대전"})
        self.assertEqual(rules.stations("서울, 아니 수원에서 출발해"), {"departure": "수원"})

    def test_dates_times_counts(self):
        self.assertEqual(rules.parse_date("모레 갈래", CLOCK), "2026-11-04")
        self.assertEqual(rules.parse_date("11월 20일에", CLOCK), "2026-11-20")
        self.assertEqual(rules.parse_date("다음 주 화요일", CLOCK), "2026-11-10")
        self.assertEqual(rules.parse_time("저녁 여섯 시 반 이후"), "18:30")
        self.assertEqual(rules.parse_passengers("어른 두 명, 경로 한 명"), {"adults": 2, "seniors": 1})

    def test_decide_uses_state_for_lookup(self):
        call, confident = rules.decide(case("조회해 줘", {"phase": "collecting", "conditions": {"departure": "서울"}}))
        self.assertEqual(call, {"name": "ask_user", "arguments": {"fields": ["arrival", "date", "adults"]}})
        self.assertTrue(confident)
        full = {"departure": "서울", "arrival": "부산", "date": "2026-11-05", "adults": 1}
        self.assertEqual(rules.decide(case("조회해 줘", {"phase": "ready", "conditions": full}))[0]["name"], "search_trains")

    def test_postprocess_returns_new_call(self):
        original = {"name": "update_trip_conditions", "arguments": {"arrival": "여수"}}
        fixed = rules.postprocess(original, case("여수엑스포로 가요"))
        self.assertEqual(fixed["arguments"]["arrival"], "여수엑스포")
        self.assertEqual(original["arguments"]["arrival"], "여수")


class NoiseAndScoreTests(unittest.TestCase):
    def test_noise_is_reproducible_and_keeps_stations(self):
        text = "내일 아침 9시 이후 김천구미에서 부산으로 어른 2명 가요."
        for level in (1, 2, 3):
            self.assertEqual(noise.apply(text, level, "x"), noise.apply(text, level, "x"))
        self.assertIn("부산", noise.apply(text, 1, "x"))

    def test_state_variants_change_expected_with_state(self):
        base = case("조회해 줘", {"phase": "ready", "conditions": {"departure": "서울", "arrival": "부산", "date": "2026-11-05", "adults": 1}},
                    {"name": "search_trains", "arguments": {}})
        variants = state_variants([base])
        self.assertEqual(variants[0]["expected"][0][0]["name"], "search_trains")
        self.assertEqual(variants[-1]["expected"][0][0], {"name": "ask_user", "arguments": {"fields": ["departure", "arrival", "date"]}})
        self.assertTrue(all(v["state"]["phase"] == "collecting" for v in variants))

    def test_score_separates_harmful_and_safe(self):
        functions = tool_map(device_contract())
        expected = {"name": "update_trip_conditions", "arguments": {"arrival": "부산"}}
        c = case("부산으로", expected=expected)
        self.assertEqual(score(c, [{"name": "update_trip_conditions", "arguments": {"arrival": "부산역"}}], None, functions)["risk"], "none")
        self.assertEqual(score(c, [{"name": "update_trip_conditions", "arguments": {"arrival": "대전"}}], None, functions)["risk"], "harmful")
        self.assertEqual(score(c, [{"name": "ask_user", "arguments": {"fields": ["arrival"]}}], None, functions)["risk"], "safe")
        self.assertEqual(score(c, None, "parse_error", functions)["risk"], "format")
        self.assertEqual(normalize({"name": "ask_user", "arguments": {"fields": ["date", "adults"]}})["arguments"]["fields"], ["adults", "date"])

    def test_format_args_round_trips_through_parser(self):
        call = {"name": "update_trip_conditions", "arguments": {"departure": "서울", "adults": 2}}
        raw = f"<start_function_call>call:{call['name']}{format_args(call['arguments'])}<end_function_call>"
        self.assertEqual(parse({"raw": raw})[0], [call])

    def test_statistics(self):
        low, high = wilson(65, 88)
        self.assertTrue(low < 65 / 88 < high)
        self.assertEqual(mcnemar([True, True, False], [True, False, False])["only_a"], 1)


if __name__ == "__main__":
    unittest.main()
