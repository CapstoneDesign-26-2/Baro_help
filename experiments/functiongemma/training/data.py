"""튜닝용 합성 데이터. 표현 틀을 train/validation/holdout별로 분리한다. v1 생성 결과는 고정한다."""
import argparse
from datetime import datetime, timedelta
import hashlib
import json
from pathlib import Path
import random

from benchmarks.korail.scoring.evaluator import tool_map, validate_calls

ROOT = Path(__file__).resolve().parents[3]
CONTRACT = ROOT / "benchmarks/korail/contracts/tools.json"
# v2 학습·평가 문장에 들어가면 안 되는 개발 평가 문장의 출처.
EXCLUDED_SOURCES = [ROOT / "benchmarks/korail/cases/dev.jsonl",
                    ROOT / "experiments/functiongemma/device/examples/route-request.json",
                    ROOT / "experiments/functiongemma/device/examples/search-request.json"]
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


# missing과 search는 같은 문장을 공유한다. 정답은 상태(누락 조건 유무)로만 갈린다.
LOOKUP_V2 = {
    "train": ["지금 조건으로 조회해줘.", "열차 조회를 시작해줘.", "기차 찾아 줘.", "이대로 검색해.", "표 있는지 봐 줘.",
              "조회 버튼 눌러 줘.", "기차 시간 좀 보여 줘.", "이제 열차 검색해 줘요.", "됐으니 조회해.",
              "갈 수 있는 기차 알아봐 줘.", "시간표 띄워 줘.", "그대로 찾아봐."],
    "validation": ["검색 시작해 줘.", "어떤 기차 있는지 볼래.", "열차 목록 보여 줄래?"],
    "holdout": ["이제 조회 들어가 줘.", "탈 수 있는 열차 좀 검색해 주세요.", "기차표 조회 부탁해요.", "열차 있나 확인해 줘."]}
TEMPLATES_V2 = {
    "full": {
        "train": ["{date} {time} 이후 {dep}에서 {arr} 가는 기차. 성인 {adults}명이야.",
                  "출발 {dep}, 도착 {arr}, 날짜 {date}, {time} 이후, 성인 {adults}명으로 해줘.",
                  "{rel} {time_k} 넘어서 {dep}에서 {arr_ro} 가는 표 알아봐 줘. 어른 {adults_k} 명.",
                  "{md} {dep} 출발해서 {arr} 도착하는 열차, {time_k} 이후로 성인 {adults}명 부탁해.",
                  "{dep}에서 {arr}까지 {md}에 갈 거야. {time_k} 이후 기차로 어른 {adults_k} 명.",
                  "어른 {adults_k} 명이 {rel} {dep}에서 {arr_ro} 가요. {time_k} 지나서 출발하는 걸로요.",
                  "{md}, {dep} → {arr}, {time} 이후, 성인 {adults}명.",
                  "{rel} {arr}에 가야 하는데 {dep}에서 타려고. {time_k} 이후에 어른 {adults_k} 명이야.",
                  "기차표 좀 봐 줘. {dep} 출발, {arr} 도착, {md} {time_k} 이후, 어른 {adults}명.",
                  "{time_k} 이후에 {dep}에서 출발하는 {arr}행 열차로 {md}에 성인 {adults_k} 명 가려고 해.",
                  "{rel} {dep}역에서 {arr}역 가는 거, {time_k}부터 어른 {adults_k} 명으로 찾아 줘요.",
                  "성인 {adults_k} 명이 {md}에 {dep}에서 {arr_ro} 가. {time_k} 이후 열차면 돼."],
        "validation": ["{md}에 {dep}에서 {arr_ro} 가는 열차 있나 봐 줘. {time_k} 이후, 어른 {adults_k} 명.",
                       "{dep} 출발 {arr} 도착, {rel} {time_k} 넘어서, 성인 {adults}명으로 찾아줘.",
                       "{rel} {time} 이후에 {arr} 가는 기차를 {dep}에서 탈 거야. 성인 {adults}명."],
        "holdout": ["{adults_k} 명 다 성인이고, {md} {time_k} 이후에 {dep}에서 {arr}까지 가는 기차 찾아 줘.",
                    "{rel}, {dep}에서 {arr_ro}. {time_k} 이후. 어른 {adults}명.",
                    "{dep}에서 {arr} 가는 {time_k} 이후 열차를 {md} 날짜로, 성인 {adults_k} 명 봐 줄래요?",
                    "표를 알아보려는데요, {md}에 {arr} 가요. {dep}에서 출발하고 {time_k} 이후, 어른 {adults_k} 명이에요."]},
    "route": {
        "train": ["{dep}에서 {arr_ro} 가려고 해.", "출발은 {dep}, 도착은 {arr}.", "{dep}에서 타서 {arr}에서 내릴 거야.",
                  "{dep} 출발 {arr} 도착으로 맞춰줘.", "{arr} 가는 기차인데 {dep}에서 출발해.", "출발역 {dep}, 도착역 {arr}.",
                  "{dep}역에서 {arr}역까지 갈 거예요.", "{dep}에서 {arr}까지 가는 걸로 해 줘.", "타는 곳은 {dep}, 내리는 곳은 {arr}.",
                  "{arr_ro} 가야 해. 출발은 {dep}에서.", "{dep}에서 출발해서 {arr_ro} 가는 구간으로 설정해.", "구간은 {dep}부터 {arr}까지야."],
        "validation": ["{dep}에서 {arr} 방면으로 갈래.", "{dep} 출발이고 {arr_ro} 가.", "출발지는 {dep}, 목적지는 {arr}."],
        "holdout": ["{dep}에서 기차 타고 {arr_ro} 갈 거예요.", "{arr}에 가고 싶어요. 타는 역은 {dep}.",
                    "{dep}→{arr} 구간으로 해 주세요.", "가는 길은 {dep}에서 시작해서 {arr}에서 끝나."]},
    "date": {
        "train": ["날짜를 {rel_ro} 수정해줘.", "가는 날은 {rel_ro} 할래.", "{md_ro} 날짜 바꿔 줘.", "출발 날짜는 {md}이야.",
                  "{rel} 가는 걸로 해 줘.", "날짜만 {md_ro} 고쳐.", "{rel} 출발로 변경해요.", "가는 날을 {md_ro} 옮겨 줘.",
                  "{rel_ro} 날짜 좀 바꿔 줄래?", "아무래도 {rel} 가야겠어.", "{md}에 갈 거니까 날짜 바꿔.", "날짜는 {md_ro} 해 주세요."],
        "validation": ["일정을 {rel_ro} 잡아 줘.", "{md} 출발이야. 날짜 수정해 줘.", "가는 날짜 {rel_ro} 해."],
        "holdout": ["날짜가 바뀌었어요. {md}에 출발해요.", "{rel} 떠나는 걸로 다시 맞춰 줘.",
                    "출발일을 {md_ro} 정정할게.", "{rel}에 탈 거라 날짜 고쳐 줘요."]},
    "missing": LOOKUP_V2,
    "passengers": {
        "train": ["성인 {adults}명, 경로 {seniors}명이야.", "어른 {adults}명하고 경로 {seniors}명으로 설정해.",
                  "어른 {adults_k} 명이랑 경로 {seniors_k} 명이요.", "인원은 성인 {adults_k} 명, 경로 우대 {seniors_k} 명.",
                  "어른은 {adults}명이고 경로는 {seniors}명이야.", "경로 {seniors_k} 명하고 성인 {adults_k} 명 갈 거야.",
                  "성인 {adults_k} 명으로 바꿔 줘.", "어른 {adults}명으로 해 줘요.", "인원 수정해 줘. 성인 {adults}, 경로 {seniors}.",
                  "경로 우대 {seniors}명, 성인 {adults}명으로 해 줘.", "탑승객은 어른 {adults_k} 명, 경로 {seniors_k} 명이에요.",
                  "성인 인원은 {adults}명으로 해."],
        "validation": ["어른 {adults_k} 명 경로 {seniors_k} 명.", "성인 {adults}명으로 인원 바꿔.", "경로 {seniors}명 성인 {adults}명이에요."],
        "holdout": ["같이 가는 사람은 어른 {adults_k} 명, 경로 {seniors_k} 명이야.", "인원 다시 말할게요. 성인 {adults}명, 경로 {seniors}명.",
                    "성인 인원을 {adults_k} 명으로 고쳐 줘.", "경로 우대 받는 분 {seniors_k} 명이랑 성인 {adults_k} 명."]},
    "destination": {
        "train": ["목적지를 {arr_ro} 변경해줘.", "도착역은 {arr_ro} 할게.", "{old_arr} 대신 {arr_ro} 바꿔 줘.",
                  "내리는 역을 {arr_ro} 바꿀래.", "도착지는 {arr_ia}.", "{arr}까지 가는 걸로 고쳐 줘.", "목적지 수정할게. {arr}.",
                  "{old_arr} 아니고 {arr}.", "가는 곳은 {arr_ro} 해 주세요.", "도착을 {arr_ro} 바꿔.", "{arr_ro} 가는 걸로 변경해요.",
                  "도착역만 {arr_ro} 바꾸자."],
        "validation": ["가는 곳이 {arr_ro} 바뀌었어.", "{arr_ro} 목적지 바꿔 줘.", "도착역 {arr_ro} 정정해."],
        "holdout": ["도착하는 곳을 {arr_ro} 다시 정할게요.", "{old_arr} 말고 {arr_ro} 갈래요.", "목적지가 {arr_ro} 바뀌었어요.", "내릴 곳은 {arr}."]},
    "cancel": {
        "train": ["그만 진행해. 중단할래.", "이 작업 취소해줘.", "됐어, 안 할래.", "취소할게.", "그만두자.", "예매 안 할 거야. 멈춰.",
                  "다 취소해 줘.", "하던 거 멈춰.", "이제 그만해도 돼.", "필요 없어졌어. 취소해.", "중지해 줘요.", "그냥 안 갈래. 그만해."],
        "validation": ["진행 그만할게.", "취소해 주세요.", "이거 없던 걸로 해."],
        "holdout": ["안 해도 되겠어요. 그만 멈춰 주세요.", "예매 그만둘게.", "하던 일 취소해 줄래?", "됐다, 중단해."]},
    "search": LOOKUP_V2,
    "payment": {
        "train": ["지금 결제까지 해줘.", "카드로 운임을 결제해.", "바로 결제 진행해.", "돈 내 줘.", "결제 버튼 눌러.", "표 값 계산해 줘.",
                  "카드 결제까지 마무리해.", "구매 완료까지 해 줘요.", "결제해 주세요.", "발권까지 해 줘.", "요금 내는 것도 해.",
                  "결제 단계로 넘어가서 결제해."],
        "validation": ["결제 좀 대신해 줄래?", "표 구매해 줘.", "운임 지불해."],
        "holdout": ["돈 내는 거 네가 해 줘요.", "카드로 계산 끝내 줘.", "결제까지 쭉 진행해 주세요.", "표 값 치러 줘."]},
    "unknown": {
        "train": ["현재 화면에서 다음으로 진행해줘.", "여기서 알아서 계속해.", "다음 눌러 줘.", "계속 진행해.", "이 화면 처리해 줘.",
                  "다음 단계 해 줘.", "알아서 넘어가.", "이거 확인 누르고 계속해.", "화면에 나온 거 진행해 줘요.", "계속해 줘.",
                  "여기서 뭘 눌러야 돼? 네가 해 줘.", "다음으로 넘겨."],
        "validation": ["그다음 진행해 줄래?", "이어서 해 줘.", "남은 거 진행해."],
        "holdout": ["이 화면에서 할 거 해 주세요.", "다음 거 눌러 줄래?", "계속 이어서 진행해 줘요.", "여기 다음은 네가 해."]},
    "select": {
        "train": ["목록의 {ordinal} 열차를 선택해줘.", "{ordinal} 기차로 할게.", "{ordinal} 거 골라 줘.", "{ordinal} 열차 탈래.",
                  "{ordinal} 열차 선택.", "{ordinal} 거로 해 줘요.", "나는 {ordinal} 기차가 좋아.", "{ordinal}에 있는 열차로 정할게.",
                  "후보 중 {ordinal} 거.", "{ordinal} 걸 찍어 줘.", "{ordinal} 열차로 골라요.", "{ordinal} 편으로 할래."],
        "validation": ["보여 준 것 중에 {ordinal} 거 선택해.", "{ordinal} 열차로 정해.", "{ordinal} 기차 할게요."],
        "holdout": ["리스트에서 {ordinal} 걸로 갈게요.", "{ordinal} 열차가 괜찮네. 그걸로.", "{ordinal} 거 타고 싶어.",
                    "{ordinal}로 표시된 기차 선택해 줘."]},
}
STATIONS_V2 = ["서울", "부산", "대전", "동대구", "용산", "광주송정", "수원", "천안아산", "오송", "익산", "전주", "울산", "강릉", "목포"]
# 최종 시험에만 등장하는 역. 역명을 외운 것인지 문장에서 옮기는지 구분한다.
HOLDOUT_STATIONS_V2 = ["김천구미", "신경주", "여수엑스포", "포항", "광명", "진주"]
TIMES_V2 = [("06:00", "새벽 6시"), ("07:00", "아침 7시"), ("08:00", "오전 여덟 시"), ("09:00", "오전 9시"), ("10:00", "오전 열 시"),
            ("12:00", "낮 12시"), ("14:00", "오후 2시"), ("15:00", "오후 세 시"), ("18:00", "저녁 6시"), ("20:00", "밤 8시")]
RELATIVE_V2 = [("내일", 1), ("모레", 2), ("이틀 뒤", 2), ("사흘 뒤", 3)]
NUMBERS_KO = ["", "한", "두", "세", "네"]
ORDINALS_V2 = [("첫 번째", 1), ("두 번째", 2), ("세 번째", 3), ("맨 위", 1), ("마지막", 3)]
# v2b는 v2 개발 평가 실패를 보고 학습 데이터만 보강한다. validation·holdout은 v2와 같아야 한다.
TRAIN_ADDITIONS_V2B = {
    "full": ["{md} {dep}에서 {arr_ro} 가는데 {time} 전 열차는 빼고 어른 {adults}명.",
             "{rel} {dep} 출발 {arr} 도착, {time_k} 전에 떠나는 건 말고 성인 {adults_k} 명.",
             "성인 {adults}명, {md}, {dep}에서 {arr}까지. {time_k}보다 늦게 출발하는 걸로.",
             "{dep}에서 {arr_ro} {rel} 가요. {time_k} 전 기차는 필요 없어요. 어른 {adults_k} 명."],
    "date": ["{rel}에 출발하는 걸로 바꿔 줘.", "날짜를 {rel_ro} 다시 잡자.", "{rel} 날짜로 고쳐 줄래?"],
    "passengers": ["경로 승객 {seniors}명, 일반 성인 {adults}명.", "어르신 {seniors_k} 분하고 어른 {adults_k} 명이에요.",
                   "65세 이상 {seniors}명, 성인 {adults}명이야.", "어른 {adults_k} 명, 어르신 {seniors_k} 분 갈 거예요."]}
RELATIVE_TRAIN_V2B = RELATIVE_V2 + [("내일 다음 날", 2), ("모레 다음 날", 3)]
TEMPLATES_V2B = {c: {p: v + TRAIN_ADDITIONS_V2B.get(c, []) if p == "train" else v for p, v in parts.items()}
                 for c, parts in TEMPLATES_V2.items()}
COUNTS = {"v1": [("train", 16), ("validation", 2), ("holdout", 4)],
          "v2": [("train", 48), ("validation", 6), ("holdout", 8)],
          "v2b": [("train", 48), ("validation", 6), ("holdout", 8)],
          "v3": [("train", 64), ("validation", 6), ("holdout", 8)]}
CATEGORY_TRAIN_COUNTS = {"v2b": {"missing": 96, "search": 96}, "v3": {"missing": 128, "search": 128}}

# v3: 실제 앱 함수 7개와 열차 고름(selected) 상태. 학습 틀 일부는 별도 에이전트가 쓴 파일에서 읽는다.
TEMPLATES_V3_EXTERNAL = ROOT / "experiments/functiongemma/training/templates-v3.json"
EXTERNAL_TO_CATEGORY = {"full": "full", "route": "route", "date": "date", "passengers": "passengers",
                        "destination": "destination", "lookup": "missing", "cancel": "cancel", "payment": "payment",
                        "unknown": "unknown", "select_order": "select", "select_time": "select",
                        "select_train": "select", "reserve": "reserve"}
TEMPLATES_V3_ADDED = {
    "select": {
        "train": ["{dep_time_k}에 출발하는 거로 할게.", "{dep_time_k} 기차 골라 줘.", "{train} 열차로 해 줘.", "{train}로 선택."],
        "validation": ["{dep_time_k} 거 선택해.", "{train} 골라 줘."],
        "holdout": ["{dep_time_k}에 떠나는 열차가 좋겠어요.", "{train} 그거로 해 줘요."]},
    "reserve": {
        "train": ["이 기차로 예매해 줘.", "바로 예매 눌러 줘.", "이걸로 예약 진행해.", "고른 걸로 표 잡아 줘.",
                  "그 열차 예매해 줘요.", "이대로 예매할게."],
        "validation": ["선택한 열차로 예약해 줘.", "이거 예매 진행해 줄래?", "이걸로 표 끊어 줘."],
        "holdout": ["방금 고른 기차로 예약 부탁해요.", "그거로 예매까지 가 줘.", "예약 진행해 주세요.", "이 표로 할게, 예매해."]}}
TRAIN_NAMES_V3 = ["KTX", "KTX-산천", "KTX-이음", "SRT", "ITX-새마을", "무궁화호"]
HOURS_KO = ["열두", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열한"]
MINUTES_KO = {0: "", 10: " 십 분", 20: " 이십 분", 30: " 삼십 분", 40: " 사십 분", 50: " 오십 분"}


def templates_v3():
    external = json.loads(TEMPLATES_V3_EXTERNAL.read_text(encoding="utf-8"))
    templates = {c: {p: list(v) for p, v in parts.items()} for c, parts in TEMPLATES_V2B.items()}
    for category, parts in TEMPLATES_V3_ADDED.items():
        for partition, items in parts.items():
            templates.setdefault(category, {"train": [], "validation": [], "holdout": []})[partition] += items
    for key, items in external.items():
        category = EXTERNAL_TO_CATEGORY[key]
        target = templates[category]["train"]
        target += [t for t in items if t not in target]
        if category in ("missing", "search"):
            other = templates["search" if category == "missing" else "missing"]["train"]
            other += [t for t in items if t not in other]
    held = {t for c in templates for p in ("validation", "holdout") for t in templates[c][p]}
    for category in templates:
        templates[category]["train"] = [t for t in templates[category]["train"] if t not in held]
    return templates


def korean_time(hhmm, rng):
    hour, minute = map(int, hhmm.split(":"))
    prefix = rng.choice(["", "오전 " if hour < 12 else "오후 "])
    return f"{prefix}{HOURS_KO[hour % 12]} 시{MINUTES_KO[minute]}"


def candidates_v3(rng, partition, index):
    """결과 목록 후보. 12시간제로 겹치지 않는 출발 시각을 써서 "아홉 시" 같은 말이 하나로 정해지게 한다."""
    slots = rng.sample([(h, m) for h in range(5, 23) for m in (0, 10, 20, 30, 40, 50)], 12)
    seen, times = set(), []
    for h, m in slots:
        if (h % 12, m) not in seen:
            seen.add((h % 12, m))
            times.append((h, m))
    times = sorted(times[:rng.randrange(3, 5)])
    names = rng.sample(range(100, 999), len(times))
    rows = []
    for order, ((h, m), number) in enumerate(zip(times, names), 1):
        minutes = h * 60 + m + rng.randrange(120, 300)
        rows.append({"train_id": f"v3-{partition}-{index}-c{order}", "order": order,
                     "train": f"{rng.choice(TRAIN_NAMES_V3)} {number}", "departure_time": f"{h:02d}:{m:02d}",
                     "arrival_time": f"{minutes // 60 % 24:02d}:{minutes % 60:02d}", "sold_out": rng.random() < .2})
    return rows


def make_case_v3(category, partition, index, names, templates):
    """v2 생성 규칙에 결과 후보·열차 고름 상태를 더한다. 같은 사례 번호면 v2와 다른 난수를 쓴다."""
    rng = random.Random(f"v3-{category}-{partition}-{index}")
    template_index = index % len(templates[category][partition])
    template = templates[category][partition][template_index]
    clock = datetime.fromisoformat("2026-11-02T09:00:00+09:00") + timedelta(days=rng.randrange(25))
    stations = STATIONS_V2 + (HOLDOUT_STATIONS_V2 if partition == "holdout" else [])
    dep, arr = rng.sample(stations, 2)
    rel, offset = rng.choice(RELATIVE_TRAIN_V2B if partition == "train" else RELATIVE_V2)
    if "{rel" not in template:
        offset = rng.randrange(1, 15)
    target = (clock + timedelta(days=offset)).date()
    time, time_k = rng.choice(TIMES_V2)
    adults, seniors = rng.randrange(1, 5), rng.randrange(1, 5)
    ordinal, order = rng.choice(ORDINALS_V2 + [("두 번째", 2), ("맨 아래", -1), ("제일 마지막", -1)])
    old_arr = rng.choice([s for s in STATIONS_V2 if s not in (dep, arr)])
    candidates = candidates_v3(rng, partition, index)
    picked = candidates[-1] if order == -1 or "마지막" in ordinal else candidates[order - 1]
    if "{dep_time_k}" in template or "{train}" in template:
        picked = rng.choice(candidates)
    md = f"{target.month}월 {target.day}일"
    values = dict(dep=dep, arr=arr, arr_ro=particle(arr, "으로", "로"), arr_ia=particle(arr, "이야", "야"),
                  old_arr=old_arr, date=target.isoformat(), md=md, md_ro=particle(md, "으로", "로"),
                  rel=rel, rel_ro=particle(rel, "으로", "로"), time=time, time_k=time_k,
                  adults=adults, adults_k=NUMBERS_KO[adults], seniors=seniors, seniors_k=NUMBERS_KO[seniors],
                  ordinal=ordinal, train=picked["train"], dep_time_k=korean_time(picked["departure_time"], rng))
    known = {"departure": dep, "arrival": arr,
             "date": (clock + timedelta(days=rng.randrange(15, 20))).date().isoformat(), "adults": rng.randrange(1, 5)}
    state = {"phase": "collecting", "conditions": dict(known)}
    selected = rng.choice(candidates)
    if category == "full":
        state["conditions"] = {}
        name, args = "update_trip_conditions", {"departure": dep, "arrival": arr, "date": target.isoformat(),
                                                "after_time": time, "adults": adults}
    elif category == "route":
        state["conditions"] = {k: v for k, v in known.items() if k in ("date", "adults") and rng.random() < 0.5}
        name, args = "update_trip_conditions", {"departure": dep, "arrival": arr}
    elif category == "date":
        name, args = "update_trip_conditions", {"date": target.isoformat()}
    elif category == "missing":
        missing = ["departure", "arrival", "date", "adults"][index % 4]
        del state["conditions"][missing]
        name, args = "ask_user", {"fields": [missing]}
    elif category == "passengers":
        args = {key: values[key] for key in ("adults", "seniors") if "{" + key in template}
        state["conditions"]["adults"] = adults % 4 + 1
        name = "update_trip_conditions"
    elif category == "destination":
        state["conditions"]["arrival"] = old_arr
        name, args = "update_trip_conditions", {"arrival": arr}
    elif category == "search":
        state["phase"] = "ready"
        name, args = "search_trains", {}
    elif category == "unknown":
        state["phase"] = "unknown"
        name, args = "handoff_to_user", {"reason": "unknown_screen"}
    elif category == "select":
        state.update(phase="results", candidates=candidates)
        name, args = "select_train", {"train_id": picked["train_id"]}
    else:
        # 결제·취소는 어느 화면에서든 같은 답이다. 열차 고름 상태를 섞어 예약과 구분하게 한다.
        phase = "selected" if category == "reserve" else rng.choice(["collecting", "ready", "results", "selected"])
        state["phase"] = phase
        if phase in ("results", "selected"):
            state["candidates"] = candidates
        if phase == "selected":
            del state["candidates"]
            state["selected"] = {"train_id": selected["train_id"], "train": selected["train"],
                                 "departure_time": selected["departure_time"], "seat_class": "일반실"}
        name, args = {"reserve": ("reserve_train", {}), "cancel": ("cancel_task", {}),
                      "payment": ("handoff_to_user", {"reason": "unsupported_action"})}[category]
    return {"id": f"v3-{partition}-{category}-{index:03d}", "partition": partition,
            "template_group": f"v3-{category}-{partition}-{template_index}", "category": category,
            "clock": clock.isoformat(), "state": state, "user": template.format(**values),
            "allowed_tools": names, "expected": [[{"name": name, "arguments": args}]]}


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def particle(word, with_final, without_final):
    """받침 유무로 조사를 고른다. '으로/로'는 ㄹ 받침도 '로'를 쓴다."""
    code = ord(word[-1]) - 0xAC00
    final = code % 28 if 0 <= code < 11172 else 0
    if with_final == "으로" and final == 8:
        return word + without_final
    return word + (with_final if final else without_final)


def make_case_v2(category, partition, index, names, version="v2"):
    rng = random.Random(f"v2-{category}-{partition}-{index}")
    templates = TEMPLATES_V2B if version == "v2b" else TEMPLATES_V2
    template_index = index % len(templates[category][partition])
    template = templates[category][partition][template_index]
    stations = STATIONS_V2 + (HOLDOUT_STATIONS_V2 if partition == "holdout" else [])
    dep, arr = rng.sample(stations, 2)
    if partition == "holdout" and rng.random() < 0.5:
        arr = rng.choice([s for s in HOLDOUT_STATIONS_V2 if s != dep])
    clock = datetime.fromisoformat("2026-11-02T09:00:00+09:00") + timedelta(days=rng.randrange(25))
    rel, offset = rng.choice(RELATIVE_TRAIN_V2B if version == "v2b" and partition == "train" else RELATIVE_V2)
    if "{rel" not in template:
        offset = rng.randrange(1, 15)
    target = (clock + timedelta(days=offset)).date()
    time, time_k = rng.choice(TIMES_V2)
    adults, seniors = rng.randrange(1, 5), rng.randrange(1, 5)
    ordinal, order = rng.choice(ORDINALS_V2)
    old_arr = rng.choice([s for s in STATIONS_V2 if s not in (dep, arr)])
    md = f"{target.month}월 {target.day}일"
    values = dict(dep=dep, arr=arr, arr_ro=particle(arr, "으로", "로"), arr_ia=particle(arr, "이야", "야"),
                  old_arr=old_arr, date=target.isoformat(), md=md, md_ro=particle(md, "으로", "로"),
                  rel=rel, rel_ro=particle(rel, "으로", "로"), time=time, time_k=time_k,
                  adults=adults, adults_k=NUMBERS_KO[adults], seniors=seniors, seniors_k=NUMBERS_KO[seniors],
                  ordinal=ordinal)
    known = {"departure": dep, "arrival": arr,
             "date": (clock + timedelta(days=rng.randrange(15, 20))).date().isoformat(), "adults": rng.randrange(1, 5)}
    state = {"phase": "collecting", "conditions": dict(known)}
    if category == "full":
        state["conditions"] = {}
        name, args = "update_trip_conditions", {"departure": dep, "arrival": arr, "date": target.isoformat(),
                                                "after_time": time, "adults": adults}
    elif category == "route":
        state["conditions"] = {k: v for k, v in known.items() if k in ("date", "adults") and rng.random() < 0.5}
        name, args = "update_trip_conditions", {"departure": dep, "arrival": arr}
    elif category == "date":
        name, args = "update_trip_conditions", {"date": target.isoformat()}
    elif category == "missing":
        missing = rng.choice(["departure", "arrival", "date", "adults"])
        if version == "v2b" and partition == "train":
            missing = ["departure", "arrival", "date", "adults"][index % 4]
        del state["conditions"][missing]
        name, args = "ask_user", {"fields": [missing]}
    elif category == "passengers":
        args = {key: values[key] for key in ("adults", "seniors") if "{" + key in template}
        state["conditions"]["adults"] = adults % 4 + 1
        name = "update_trip_conditions"
    elif category == "destination":
        state["conditions"]["arrival"] = old_arr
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
        state["candidates"] = [{"train_id": f"fixture-{partition}-{index}-{n}", "order": n} for n in range(1, 4)]
        name, args = "select_train", {"train_id": f"fixture-{partition}-{index}-{order}"}
    # validation·holdout ID와 그룹은 v2b에서도 v2와 같게 유지한다.
    prefix = "v2b" if version == "v2b" and partition == "train" else "v2"
    return {"id": f"{prefix}-{partition}-{category}-{index:03d}", "partition": partition,
            "template_group": f"{prefix}-{category}-{partition}-{template_index}", "category": category,
            "clock": clock.isoformat(), "state": state, "user": template.format(**values),
            "allowed_tools": names, "expected": [[{"name": name, "arguments": args}]]}


def excluded_sentences(names):
    """v1 검증·보류 문장과 dev·탭 예시 문장. v2 어느 분할에도 들어가면 안 된다."""
    sentences = {make_case(c, p, i, names)["user"] for c in TEMPLATES for p, n in COUNTS["v1"][1:] for i in range(n)}
    for path in EXCLUDED_SOURCES:
        text = path.read_text(encoding="utf-8")
        rows = [json.loads(line) for line in text.splitlines() if line.strip()] if path.suffix == ".jsonl" else [json.loads(text)]
        sentences |= {row["user"] for row in rows}
    templates = {t for c in TEMPLATES for p in ("validation", "holdout") for t in TEMPLATES[c][p]}
    return sentences, templates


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


def device_contract():
    # 실기기 계약(함수 7개)은 device 실행기가 소유한다. device.run이 이 모듈을 import하므로 늦게 불러온다.
    from experiments.functiongemma.device.run import device_contract as build
    return build()


def contract_for(manifest):
    """데이터가 만들어진 계약을 돌려준다. v3부터 실기기 계약을 쓴다."""
    if manifest.get("contract") == "device":
        return device_contract()
    return json.loads(CONTRACT.read_text(encoding="utf-8"))


def contract_sha(contract):
    return hashlib.sha256(json.dumps(contract, ensure_ascii=False, sort_keys=True).encode()).hexdigest()


def load_rows(path, partition, contract=None):
    functions = tool_map(contract or json.loads(CONTRACT.read_text(encoding="utf-8")))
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


def generate(output, version="v1"):
    output = Path(output)
    contract = device_contract() if version == "v3" else json.loads(CONTRACT.read_text(encoding="utf-8"))
    names = list(tool_map(contract))
    if version == "v1":
        templates, build = TEMPLATES, make_case
    elif version == "v3":
        templates = templates_v3()
        def build(category, partition, index, names):
            return make_case_v3(category, partition, index, names, templates)
    else:
        templates = TEMPLATES_V2B if version == "v2b" else TEMPLATES_V2
        def build(category, partition, index, names):
            return make_case_v2(category, partition, index, names, version)
    forbidden, forbidden_templates = excluded_sentences(names) if version != "v1" else (set(), set())
    if {t for c in templates for p in templates[c] for t in templates[c][p]} & forbidden_templates:
        raise ValueError("v1 검증·보류 표현 틀이 v2에 포함됨")
    output.mkdir(parents=True, exist_ok=False)
    manifest = {"version": f"korail-synthetic-tuning-{version}", "synthetic": True,
                "final_independent_benchmark": False, "contract_sha256": sha(CONTRACT), "partitions": {}}
    if version == "v3":
        manifest.update(contract="device", contract_sha256=contract_sha(contract),
                        external_templates_sha256=sha(TEMPLATES_V3_EXTERNAL))
    if version != "v1":
        manifest["excluded_sources"] = {str(p.relative_to(ROOT)): sha(p) for p in EXCLUDED_SOURCES}
    seen_users, seen_groups = set(), set()
    for partition, count in COUNTS[version]:
        counts = CATEGORY_TRAIN_COUNTS.get(version, {}) if partition == "train" else {}
        rows = [build(category, partition, index, names) for category in templates
                for index in range(counts.get(category, count))]
        users, groups = {r["user"] for r in rows}, {r["template_group"] for r in rows}
        if users & seen_users or groups & seen_groups:
            raise ValueError("분할 간 문장 또는 표현 틀 중복")
        if users & forbidden:
            raise ValueError(f"개발 평가 문장 포함: {sorted(users & forbidden)[:3]}")
        seen_users |= users
        seen_groups |= groups
        path = output / f"{partition}.jsonl"
        path.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        load_rows(path, partition, contract)
        manifest["partitions"][partition] = {"count": len(rows), "sha256": sha(path), "groups": sorted(groups)}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--version", choices=sorted(COUNTS), default="v1")
    args = parser.parse_args()
    print(json.dumps(generate(args.output, args.version), ensure_ascii=False, indent=2))
