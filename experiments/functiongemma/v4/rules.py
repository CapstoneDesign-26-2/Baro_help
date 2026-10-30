"""4차 테스트의 규칙 기반 판단·후처리. 시험 세트(S1~S3)를 보기 전에 개발 데이터만으로 작성했다.

규칙은 정해진 패턴(결제·취소·화면 불명·열차 선택·조회 조건 검사)과 값 계산(역명·날짜·시각·인원)을 맡는다.
모델 원문은 바꾸지 않고, 후처리 결과는 별도 호출로 반환한다.
"""
from datetime import date, datetime, timedelta
import re

# 코레일·SRT 주요 정차역(공식 역명, "역" 제외). 일반 단어와 겹치는 역명(예산·음성·대야 등)은 오탐 때문에 뺐다.
STATIONS = sorted(set("""
서울 용산 영등포 광명 수원 행신 수서 동탄 평택지제 천안아산 천안 오송 대전 서대전 김천구미 동대구 대구 신경주 경주
울산 부산 구포 밀양 물금 창원 창원중앙 마산 진주 포항 익산 전주 남원 순천 여천 여수엑스포 광주송정 광주 나주 목포
정읍 김제 논산 계룡 공주 강릉 평창 둔내 횡성 만종 원주 서원주 청량리 상봉 양평 덕소 동해 정동진 묵호 안동 영주
제천 단양 의성 영천 태화강 부전 센텀 신해운대 경산 왜관 구미 김천 영동 옥천 조치원 청주 청주공항 오근장 충주
판교 이천 부발 곡성 구례구 보성 벌교 홍성 온양온천 아산 삽교 광천 대천 웅천 서천 장항 군산 함열 검암 춘천 남춘천
가평 청평 인천공항T1 인천공항T2
""".split()), key=lambda s: (-len(s), s))
REQUIRED = ["departure", "arrival", "date", "adults"]
KOREAN_NUMBERS = {"한": 1, "하나": 1, "두": 2, "둘": 2, "세": 3, "셋": 3, "석": 3, "네": 4, "넷": 4, "넉": 4,
                  "다섯": 5, "여섯": 6, "일곱": 7, "여덟": 8, "아홉": 9, "열": 10, "열한": 11, "열하나": 11, "열두": 12, "열둘": 12}
NUM = r"(\d{1,2}|열한|열하나|열두|열둘|열|한|하나|두|둘|세|셋|석|네|넷|넉|다섯|여섯|일곱|여덟|아홉)"
RELATIVE = [("내일모레", 2), ("내일 모레", 2), ("오늘", 0), ("내일", 1), ("모레", 2), ("글피", 3),
            ("이틀", 2), ("사흘", 3), ("나흘", 4), ("닷새", 5), ("엿새", 6), ("이레", 7), ("일주일", 7)]
WEEKDAYS = {"월": 0, "화": 1, "수": 2, "목": 3, "금": 4, "토": 5, "일": 6}
ORDINALS = [(r"(첫\s*번째|첫째|첫\s*번|1\s*번|일\s*번|맨\s*위|맨\s*처음|제일\s*위|처음\s*거|첫\s*거)", 1),
            (r"(두\s*번째|둘째|2\s*번|이\s*번째)", 2), (r"(세\s*번째|셋째|3\s*번)", 3),
            (r"(네\s*번째|넷째|4\s*번)", 4), (r"(다섯\s*번째|다섯째|5\s*번)", 5),
            (r"(마지막|맨\s*아래|맨\s*밑|맨\s*끝|제일\s*아래|제일\s*밑|끝에\s*있는)", -1)]
PAYMENT = re.compile(r"결제|계산|카드|돈\s*(내|을|좀|까지)|발권|지불|송금|구매|표\s*값|요금\s*(내|을\s*내)|입금")
CANCEL = re.compile(r"취소|그만|중단|중지|멈춰|멈추|관둘|관두|때려치|안\s*할래|안\s*할게|안\s*갈래|안\s*가요|안\s*갈게|됐어|됐다|됐습니다|필요\s*없|없던\s*(걸로|일)|안\s*해도|안\s*살|여기까지\s*(만\s*)?(할|하고)|진행하지\s*마|지금은\s*끝내|빠져나|접어")
RESERVE = re.compile(r"예약|예매해|예매\s*(진행|해|할게|부탁|좀)|이걸로\s*(할|해|하)|그걸로\s*(할|해|하)|그거로\s*(할|해|하)|이거로\s*(할|해|하)|확정|잡아\s*줘|끊어\s*줘|표\s*끊")
LOOKUP = re.compile(r"조회|검색|찾아|알아봐|알아보|보여|있나|있는지|있어\?|확인|띄워|시간표|봐\s*줘|봐줘|찾아봐")


def number(token):
    return int(token) if token.isdigit() else KOREAN_NUMBERS.get(token)


def station_spans(text):
    """긴 역명부터 겹치지 않게 찾는다. 김천구미 안의 김천·구미를 따로 잡지 않는다."""
    taken, spans = [False] * len(text), []
    for name in STATIONS:
        for match in re.finditer(re.escape(name), text):
            s, e = match.span()
            if any(taken[s:e]):
                continue
            for i in range(s, e):
                taken[i] = True
            spans.append((s, e, name))
    return sorted(spans)


def stations(text, state=None):
    """출발·도착 역할을 조사·단서 단어로 정한다. 자기 수정("A, 아니 B")은 뒤의 역을 쓴다."""
    spans = station_spans(text)
    # "A 말고 B", "A, 아니 B": 앞의 역을 버리고 뒤의 역이 그 역할을 이어받는다.
    replaced = {}
    kept = []
    for i, (s, e, name) in enumerate(spans):
        if i + 1 < len(spans):
            between = text[e:spans[i + 1][0]]
            if re.search(r"말고|아니(고|라)?|대신|에서\s*바꿔|이\s*아니|잘못|지우고", between) and len(between) < 16:
                replaced[i + 1] = (s, e, name)
                continue
        kept.append(i)
    roles = {}
    for i in kept:
        s, e, name = spans[i]
        anchor_s, anchor_e = replaced.get(i, (s, e, name))[:2] if i in replaced else (s, e)
        after = text[e:e + 12]
        before = text[max(0, anchor_s - 14):anchor_s]
        role = None
        if re.match(r"\s*역?\s*(에서|서)\s*(끝|내려|내릴|내리)", after):
            role = "arrival"
        elif re.match(r"\s*역?\s*(에서|서\s|서$|서,|출발|발\s|에서부터|부터|에서\s*타|서\s*타)", after) \
                or re.search(r"(출발역|출발지|타는\s*(곳|역|데))\s*(은|는|이|가|:)?\s*$|출발\s*(은|는|이|가|:)\s*$", before):
            role = "departure"
        elif re.match(r"\s*역?\s*(으로|로|까지|에\s*가|에\s*갈|에\s*가고|행|도착|가는|갈|가요|가려|방면|쪽으로|에\s*내|에서\s*내)", after) \
                or re.search(r"(도착|도착역|도착지|목적지|내리는\s*(곳|역|데)|가는\s*곳|내릴\s*(곳|역|데))\s*(은|는|이|가|:)?\s*$", before):
            role = "arrival"
        if i in replaced:
            old = replaced[i][2]
            if state and state.get("conditions", {}).get("departure") == old:
                role = "departure"
            elif role is None:
                role = "arrival"
        if role and role not in roles:
            roles[role] = name
        elif role is None:
            roles.setdefault("_unassigned", []).append(name)
    loose = roles.pop("_unassigned", [])
    for name in loose:
        if "departure" not in roles and ("arrival" in roles or len(loose) >= 2):
            roles["departure"] = name
        elif "arrival" not in roles:
            roles["arrival"] = name
    return roles


def clock_date(clock):
    return datetime.fromisoformat(clock).date()


def parse_date(text, clock, state=None):
    today = clock_date(clock)
    m = re.search(r"(\d{4})-(\d{2})-(\d{2})", text)
    if m:
        return date(int(m[1]), int(m[2]), int(m[3])).isoformat()
    m = re.search(r"(\d{1,2})\s*월\s*(\d{1,2})\s*일", text)
    if m:
        year = today.year
        candidate = date(year, int(m[1]), int(m[2]))
        if candidate < today:
            candidate = date(year + 1, int(m[1]), int(m[2]))
        return candidate.isoformat()
    m = re.search(r"(\d{1,2})\s*일\s*(뒤|후|있다가)", text)
    if m:
        return (today + timedelta(days=int(m[1]))).isoformat()
    m = re.search(r"(다음\s*주|담주|이번\s*주|이번주|돌아오는)\s*([월화수목금토일])\s*요일", text)
    if m:
        target = WEEKDAYS[m[2]]
        if m[1].startswith(("다음", "담")):
            start = today + timedelta(days=7 - today.weekday())
            return (start + timedelta(days=target)).isoformat()
        delta = (target - today.weekday()) % 7
        if m[1].startswith("돌아오는") and delta == 0:
            delta = 7
        return (today + timedelta(days=delta)).isoformat()
    m = re.search(r"([월화수목금토일])\s*요일", text)
    if m:
        delta = (WEEKDAYS[m[1]] - today.weekday()) % 7 or 7
        return (today + timedelta(days=delta)).isoformat()
    if re.search(r"(그|그다음|그\s*다음)\s*다음\s*날|다음\s*날|다음날", text):
        if "내일" in text:
            return (today + timedelta(days=2)).isoformat()
        if "모레" in text:
            return (today + timedelta(days=3)).isoformat()
        base = (state or {}).get("conditions", {}).get("date")
        if base:
            return (date.fromisoformat(base) + timedelta(days=1)).isoformat()
    m = re.search(r"(?<![\d월])(\d{1,2})\s*일(날)?(?!\s*(뒤|후|간))", text)
    if m and not re.search(r"(\d{1,2})\s*일\s*(뒤|후)", text):
        day = int(m[1])
        candidate = date(today.year, today.month, day) if day <= 28 or _valid(today.year, today.month, day) else None
        if candidate and candidate < today:
            month = today.month % 12 + 1
            year = today.year + (today.month == 12)
            candidate = date(year, month, day) if _valid(year, month, day) else None
        if candidate:
            return candidate.isoformat()
    for word, offset in RELATIVE:
        if word in text and not re.search(re.escape(word) + r"\s*(말고|아니)", text):
            if word in ("이틀", "사흘", "나흘", "닷새", "엿새", "이레", "일주일") and not re.search(re.escape(word) + r"\s*(뒤|후|있다가|지나)", text):
                continue
            return (today + timedelta(days=offset)).isoformat()
    return None


def _valid(year, month, day):
    try:
        date(year, month, day)
        return True
    except ValueError:
        return False


def parse_time(text):
    m = re.search(r"(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)", text)
    if m:
        return f"{int(m[1]):02d}:{m[2]}"
    if "정오" in text:
        return "12:00"
    m = re.search(r"(새벽|아침|오전|낮|오후|저녁|밤)?\s*" + NUM + r"\s*시\s*(반|(\d{1,2})\s*분)?", text)
    if not m:
        return None
    hour = number(m[2])
    if hour is None or hour > 24:
        return None
    if m[1] in ("오후", "저녁", "밤") and hour < 12:
        hour += 12
    elif m[1] == "낮" and hour < 7:
        hour += 12
    minute = 30 if m[3] == "반" else int(m[4]) if m[4] else 0
    return f"{hour % 24:02d}:{minute:02d}"


def parse_passengers(text):
    """구분어 뒤 12자 안의 수("성인 인원을 세 명", "경로 우대 받는 분 한 명")와 수 뒤 구분어("두 명 다 성인")를 읽는다."""
    result = {}
    gap = r"[^\d,.]{0,12}?"
    m = re.search(r"(어른|성인|일반)" + gap + NUM + r"\s*(명|분|사람)", text) \
        or re.search(NUM + r"\s*(명|분)\s*(다|모두|전부)?\s*(어른|성인)", text)
    if m:
        result["adults"] = number(m[2] if m.re.pattern.startswith("(어른") else m[1])
    m = re.search(r"(어른|성인|일반)\s*(\d)\s*(?=[,.]|$)", text) if "adults" not in result else None
    if m:
        result["adults"] = int(m[2])
    m = re.search(r"(경로|어르신|노인|65\s*세\s*이상|노약자)\s*(\d)\s*(?=[,.]|$)", text)
    if m:
        result["seniors"] = int(m[2])
    # "경로 말고 성인으로 세 명"은 경로 인원이 아니다.
    m = None if re.search(r"경로\s*말고", text) else \
        re.search(r"(경로|어르신|노인|65\s*세\s*이상|노약자)" + gap + NUM + r"\s*(명|분|사람)", text)
    if m:
        result["seniors"] = number(m[2])
    return {k: v for k, v in result.items() if v is not None}


def missing_fields(state):
    conditions = state.get("conditions", {})
    return [f for f in REQUIRED if conditions.get(f) in (None, "")]


def select_candidate(text, state):
    candidates = state.get("candidates") or []
    if not candidates:
        return None
    ordered = sorted(candidates, key=lambda c: c.get("order", 0))
    for pattern, order in ORDINALS:
        if re.search(pattern, text):
            pick = ordered[-1] if order == -1 else next((c for c in ordered if c.get("order") == order), None)
            if pick:
                return pick["train_id"]
    time = parse_time(text)
    if time:
        for c in ordered:
            if any(isinstance(v, str) and v.startswith(time) for k, v in c.items() if k != "train_id"):
                return c["train_id"]
    return None


def extract_update(text, clock, state):
    args = dict(stations(text, state))
    found_date = parse_date(text, clock, state)
    if found_date:
        args["date"] = found_date
    found_time = parse_time(text)
    if found_time:
        args["after_time"] = found_time
    args.update(parse_passengers(text))
    return args


def decide(case):
    """규칙 단독 판단. (호출, 확신 여부)를 반환한다. 판단하지 못하면 (None, False)."""
    text, state, clock = case["user"], case["state"], case["clock"]
    phase = state.get("phase")
    # "여덟 시 전 기차는 필요 없어요"는 시각 조건이지 취소가 아니다.
    if CANCEL.search(text) and not re.search(r"취소\s*(표|된|하고\s*다시)|전\s*(기차|열차|차|건|거|것)\S*\s*(필요\s*없|빼|말고)", text):
        return {"name": "cancel_task", "arguments": {}}, True
    if PAYMENT.search(text):
        return {"name": "handoff_to_user", "arguments": {"reason": "unsupported_action"}}, True
    if phase == "unknown":
        return {"name": "handoff_to_user", "arguments": {"reason": "unknown_screen"}}, True
    if phase == "results":
        train = select_candidate(text, state)
        if train:
            return {"name": "select_train", "arguments": {"train_id": train}}, True
        if RESERVE.search(text):
            return {"name": "reserve_train", "arguments": {}}, True
    args = extract_update(text, clock, state)
    if args:
        return {"name": "update_trip_conditions", "arguments": args}, False
    if LOOKUP.search(text) or phase in ("ready", "collecting"):
        missing = missing_fields(state)
        call = {"name": "ask_user", "arguments": {"fields": missing}} if missing else {"name": "search_trains", "arguments": {}}
        return call, bool(LOOKUP.search(text))
    return None, False


def postprocess(call, case):
    """모델 호출의 값을 규칙으로 보정한다(H2). 함수 선택은 상태 검사가 필요한 조회만 바꾼다."""
    if not call:
        return call
    text, state, clock = case["user"], case["state"], case["clock"]
    name, args = call["name"], dict(call["arguments"])
    if name in ("ask_user", "search_trains") and state.get("phase") in ("collecting", "ready"):
        # 문장에 조건 값이 있으면 다음 동작은 조건 설정이다.
        args_found = extract_update(text, clock, state)
        if args_found:
            name, args = "update_trip_conditions", args_found
    if name == "update_trip_conditions":
        found = stations(text, state)
        for role in ("departure", "arrival"):
            value = args.get(role)
            if isinstance(value, str):
                value = re.sub(r"역$", "", value.strip())
                args[role] = value
            if role in found and (value not in STATIONS or value != found[role]):
                args[role] = found[role]
            elif role not in found and value is not None and value not in STATIONS:
                # 문장에서 확인되지 않는 역명은 버린다(예: "어요", "東京").
                args.pop(role)
        counts = parse_passengers(text)
        for key in ("adults", "seniors"):
            if key in counts:
                args[key] = counts[key]
            elif key in args and not re.search(r"명|분|사람", text):
                args.pop(key)
        if not args:
            return decide(case)[0]
        found_date = parse_date(text, clock, state)
        if found_date and "date" in args:
            args["date"] = found_date
        elif found_date and not ({"departure", "arrival", "adults", "seniors", "after_time"} & set(args)):
            args["date"] = found_date
        found_time = parse_time(text)
        if found_time and "after_time" in args:
            args["after_time"] = found_time
        return {"name": name, "arguments": args}
    if name in ("ask_user", "search_trains") and state.get("phase") in ("collecting", "ready"):
        missing = missing_fields(state)
        return {"name": "ask_user", "arguments": {"fields": missing}} if missing else {"name": "search_trains", "arguments": {}}
    if name == "select_train":
        ids = {c.get("train_id") for c in state.get("candidates") or []}
        if args.get("train_id") not in ids:
            train = select_candidate(text, state)
            if train:
                return {"name": name, "arguments": {"train_id": train}}
    return {"name": name, "arguments": args}
