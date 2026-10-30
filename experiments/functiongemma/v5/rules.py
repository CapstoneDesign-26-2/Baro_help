"""5차 규칙. 4차 규칙에 열차 고름(selected) 상태와 시각·열차 이름으로 고르기를 더한다.

4차 규칙 파일은 4차 결과의 근거라 고치지 않고 이 파일에서 감싼다. 5차 시험 문장을 보기 전에 고정한다.
"""
import re

from experiments.functiongemma.v4 import rules as base

RESERVE = re.compile(r"예약|예매|표\s*(를\s*)?(잡|끊|사)|자리\s*(를\s*)?잡|발매\s*진행|이\s*(걸|거|기차|열차)로\s*(할|해|하|갈|가)|그\s*(걸|거|기차|열차)로\s*(할|해|하|갈|가)|진행해")
KOREAN_MINUTES = {"오십": 50, "사십오": 45, "사십": 40, "삼십오": 35, "삼십": 30, "이십오": 25, "이십": 20, "십오": 15, "십": 10, "오": 5}
TIME = re.compile(r"(새벽|아침|오전|낮|오후|저녁|밤)?\s*" + base.NUM + r"\s*시\s*(반|(\d{1,2})\s*분|(" + "|".join(KOREAN_MINUTES) + r")\s*분)?")


def spoken_time(text):
    """"아홉 시 십 분", "오후 두 시 반", "09:10"을 (시, 분, 오전·오후 명시 여부)로 읽는다."""
    m = re.search(r"(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)", text)
    if m:
        return int(m[1]), int(m[2]), True
    m = TIME.search(text)
    if not m:
        return None
    hour = base.number(m[2])
    if hour is None or hour > 24:
        return None
    if m[1] in ("오후", "저녁", "밤") and hour < 12:
        hour += 12
    minute = 30 if m[3] == "반" else int(m[4]) if m[4] else KOREAN_MINUTES[m[5]] if m[5] else 0
    return hour % 24, minute, bool(m[1])


def compact(value):
    return re.sub(r"[\s\-·]", "", value)


def select_candidate(text, state):
    candidates = sorted(state.get("candidates") or [], key=lambda c: c.get("order", 0))
    if not candidates:
        return None
    # 열차 이름("KTX 105", "105번")이 문장에 있으면 먼저 쓴다.
    flat = compact(text)
    for c in candidates:
        name = c.get("train") or ""
        number = re.search(r"\d+", name)
        if name and compact(name) in flat or number and re.search(number[0] + r"\s*(번|호|열차|기차)", text):
            return c["train_id"]
    spoken = spoken_time(text)
    if spoken:
        hour, minute, explicit = spoken
        exact = [c for c in candidates if c.get("departure_time") == f"{hour:02d}:{minute:02d}"]
        if exact:
            return exact[0]["train_id"]
        if not explicit:
            # 오전·오후를 말하지 않았으면 12시간제로 맞는 후보가 하나일 때만 고른다.
            loose = [c for c in candidates if (c.get("departure_time") or "").count(":")
                     and (int(c["departure_time"][:2]) % 12, int(c["departure_time"][3:])) == (hour % 12, minute)]
            if len(loose) == 1:
                return loose[0]["train_id"]
    return base.select_candidate(text, state)


def blocked(text):
    """4차 규칙이 먼저 판단할 취소·결제 문장. 예외 조건은 4차 decide와 같다."""
    cancel = base.CANCEL.search(text) and not re.search(
        r"취소\s*(표|된|하고\s*다시)|전\s*(기차|열차|차|건|거|것)\S*\s*(필요\s*없|빼|말고)", text)
    return cancel or base.PAYMENT.search(text)


def decide(case):
    """규칙 단독 판단. (호출, 확신 여부). 취소·결제는 4차 규칙이 먼저 판단한다."""
    text, state = case["user"], case["state"]
    phase = state.get("phase")
    if not blocked(text):
        if phase == "results":
            train = select_candidate(text, state)
            if train:
                return {"name": "select_train", "arguments": {"train_id": train}}, True
        if phase == "selected" and RESERVE.search(text):
            return {"name": "reserve_train", "arguments": {}}, True
    return base.decide(case)


def postprocess(call, case):
    """4차 후처리 + 결과 화면의 열차 ID 확인."""
    fixed = base.postprocess(call, case)
    state = case["state"]
    if fixed and fixed["name"] == "select_train":
        ids = {c.get("train_id") for c in state.get("candidates") or []}
        if fixed["arguments"].get("train_id") not in ids:
            train = select_candidate(case["user"], state)
            if train:
                return {"name": "select_train", "arguments": {"train_id": train}}
    return fixed
