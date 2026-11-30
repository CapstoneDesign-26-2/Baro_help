"""요청 해석 LoRA 학습용 합성 데이터 생성기.

정답 조건을 먼저 뽑고 그 조건으로 문장을 조립하므로 정답이 문장과 어긋나지 않는다.
출력 한 줄: {text, reference, previous, answeringField, target, kind}
렌더링(시스템 프롬프트·날짜표·이전 해석 붙이기)과 평가 세트 겹침 검사는 TripEvalPcTest.renderTraining이 한다.
실행: python tools/lora/gen_data.py --out artifacts/lora/train-requests.jsonl --n 2000 --seed 1
"""
import argparse
import datetime as dt
import json
import random
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
STATIONS_FILE = ROOT / "android/app/src/main/resources/com/barohelp/app/ai/korail-stations.txt"
HUBS = [
    "서울", "용산", "수서", "부산", "동대구", "대전", "광주송정", "목포", "여수엑스포", "강릉", "전주", "익산",
    "천안아산", "오송", "울산", "포항", "경주", "진주", "창원중앙", "마산", "순천", "청량리", "안동", "영등포",
    "수원", "평택", "김천구미", "신경주", "정동진", "춘천", "원주", "제천", "구미", "밀양", "공주", "정읍", "광명",
]
WEEKDAYS = ["월", "화", "수", "목", "금", "토", "일"]
NUM_KO = {1: "한", 2: "두", 3: "세", 4: "네", 5: "다섯", 6: "여섯", 7: "일곱", 8: "여덟", 9: "아홉", 10: "열", 11: "열한", 12: "열두"}
NUM_PLAIN = {1: "하나", 2: "둘", 3: "셋", 4: "넷"}
KEY_ORDER = ["departureStation", "arrivalStation", "travelDate", "departureAfter", "passengers",
             "trainType", "trainNumber", "cabinClass", "seatPosition", "seatDirection"]
PASSENGER_ORDER = ["adult", "child", "infant", "senior", "severeDisability", "mildDisability"]


def batchim(word):
    """마지막 글자의 받침 번호(0=없음, 8=ㄹ). 한글이 아니면 숫자·영문 발음을 대충 본다."""
    ch = word.strip()[-1]
    if "가" <= ch <= "힣":
        return (ord(ch) - 0xAC00) % 28
    return 0 if ch in "2459AEIOUaeiou" else 1


def ro(word):
    b = batchim(word)
    return word + ("로" if b in (0, 8) else "으로")


def yo(word):
    return word + ("요" if batchim(word) == 0 else "이요")


def load_stations():
    lines = STATIONS_FILE.read_text(encoding="utf-8").splitlines()
    return [s.strip() for s in lines if s.strip() and not s.startswith("#")]


class Gen:
    def __init__(self, rng: random.Random):
        self.r = rng
        self.all_stations = load_stations()
        self.hubs = [s for s in HUBS if s in self.all_stations]

    # ---------- 기본 조각 ----------
    def station(self, exclude=()):
        while True:
            s = self.r.choice(self.hubs) if self.r.random() < 0.6 else self.r.choice(self.all_stations)
            if s not in exclude:
                return s

    def station_word(self, s):
        return s + "역" if self.r.random() < 0.15 else s

    def reference(self):
        day = dt.date(2026, 1, 1) + dt.timedelta(days=self.r.randrange(0, 540))
        hour = self.r.randrange(6, 22)
        minute = self.r.choice([0, 0, 10, 20, 30, 45])
        return day, f"{day.isoformat()}T{hour:02d}:{minute:02d}:00+09:00"

    def date_expr(self, today: dt.date):
        dow = today.weekday()
        kind = self.r.choices(["오늘", "내일", "모레", "내일모레", "이번주", "다음주", "월일"], [1, 4, 2, 1, 2, 3, 3])[0]
        if kind == "오늘":
            return "오늘", today
        if kind == "내일":
            return "내일", today + dt.timedelta(1)
        if kind in ("모레", "내일모레"):
            return kind, today + dt.timedelta(2)
        if kind == "이번주" and dow < 6:
            i = self.r.randrange(dow + 1, 7)
            return f"이번 주 {WEEKDAYS[i]}요일", today + dt.timedelta(i - dow)
        if kind == "다음주":
            i = self.r.randrange(0, 7)
            return f"다음 주 {WEEKDAYS[i]}요일", today + dt.timedelta(7 - dow + i)
        d = today + dt.timedelta(self.r.randrange(3, 50))
        return f"{d.month}월 {d.day}일", d

    def hour_word(self, h):
        return f"{NUM_KO[h]} 시" if self.r.random() < 0.6 else f"{h}시"

    def time_expr(self, after=None):
        """(표현, HH:mm). 오전·오후를 말하지 않으면 7~11시는 오전, 12시, 1~6시는 오후로 본다(앱 규칙)."""
        kind = self.r.choices(["오전", "오후", "맨숫자", "반", "정오", "아침", "저녁", "열차"], [3, 4, 2, 2, 1, 2, 2, 2])[0]
        if after is not None and kind == "열차":
            kind = "오후"
        after = after or self.r.choice(["이후", "이후로", "넘어서", "부터", "지나서"])
        if kind == "오전":
            h = self.r.randrange(5, 12)
            return f"오전 {self.hour_word(h)} {after}", f"{h:02d}:00"
        if kind == "오후":
            h = self.r.randrange(1, 12)
            return f"오후 {self.hour_word(h)} {after}", f"{h + 12:02d}:00"
        if kind == "맨숫자":
            h = self.r.choice([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12])
            hh = h + 12 if 1 <= h <= 6 else h
            return f"{self.hour_word(h)} {after}", f"{hh:02d}:00"
        if kind == "반":
            h = self.r.randrange(1, 12)
            if self.r.random() < 0.5:
                return f"오후 {NUM_KO[h]} 시 반 {after}", f"{h + 12:02d}:30"
            h = self.r.randrange(5, 12)
            return f"오전 {NUM_KO[h]} 시 반 {after}", f"{h:02d}:30"
        if kind == "정오":
            return f"정오 {after}", "12:00"
        if kind == "아침":
            h = self.r.randrange(5, 10)
            return f"아침 {self.hour_word(h)} {after}", f"{h:02d}:00"
        if kind == "저녁":
            h = self.r.randrange(5, 10)
            return f"저녁 {self.hour_word(h)} {after}", f"{h + 12:02d}:00"
        h = self.r.choice([7, 8, 9, 10, 11, 12, 1, 2, 3])
        hh = h + 12 if 1 <= h <= 6 else h
        return f"{self.hour_word(h)} 열차", f"{hh:02d}:00"

    def count_word(self, n, unit):
        if unit == "분":
            return f"{NUM_KO[n]} 분"
        style = self.r.random()
        if style < 0.55:
            return f"{NUM_KO[n]} 명"
        if style < 0.8:
            return f"{n}명"
        return NUM_PLAIN.get(n, f"{NUM_KO[n]} 명")

    def passengers_expr(self):
        types = self.r.choices([["adult"], ["senior"], ["adult", "child"], ["adult", "senior"], ["child"],
                                ["adult", "infant"], ["severeDisability"], ["mildDisability"], ["senior", "child"]],
                               [6, 5, 3, 2, 1, 1, 1, 1, 1])[0]
        words = {
            "adult": ["어른", "성인", "어른"],
            "senior": ["경로", "어르신", "노인", "만 65세 이상"],
            "child": ["어린이", "아이"],
            "infant": ["유아"],
            "severeDisability": ["중증 장애인"],
            "mildDisability": ["경증 장애인"],
        }
        parts, counts = [], {}
        for t in types:
            n = self.r.choice([1, 1, 2, 2, 3]) if t not in ("infant", "severeDisability", "mildDisability") else 1
            w = self.r.choice(words[t])
            unit = "분" if t == "senior" and w == "어르신" and self.r.random() < 0.6 else "명"
            parts.append(f"{w} {self.count_word(n, unit)}")
            counts[t] = n
        if types == ["senior"] and self.r.random() < 0.25:
            who = self.r.choice(["할머니", "할아버지"])
            return f"{who} 한 분", {"senior": 1}
        return " ".join(parts), counts

    def unresolved_expr(self):
        kind = self.r.choices(["전에", "쯤", "오후쯤", "인원", "환승", "유아동반석", "좌석번호"], [3, 2, 2, 4, 1, 1, 1])[0]
        if kind == "전에":
            h = self.r.randrange(1, 12)
            return self.r.choice([f"오후 {NUM_KO[h]} 시 전에", f"{NUM_KO[h]} 시 전에", f"오전 {h}시 전에"]), "time"
        if kind == "쯤":
            h = self.r.randrange(1, 12)
            return f"{NUM_KO[h]} 시쯤", "time"
        if kind == "오후쯤":
            return self.r.choice(["오후쯤", "저녁쯤", "아침 일찍"]), "time"
        if kind == "인원":
            return self.r.choice(["두 명", "세 명", "둘이요", "혼자", "네 명", "2명", "우리 셋"]), "passengers"
        if kind == "환승":
            return self.r.choice(["환승해도 돼요", "갈아타는 거 괜찮아요"]), None
        if kind == "유아동반석":
            return "유아동반석", None
        car, seat = self.r.randrange(1, 18), self.r.randrange(1, 20)
        return f"{car}호차 {seat}{self.r.choice(['A', 'B', 'C', 'D'])}석", None

    def train_expr(self):
        return self.r.choice([
            ("KTX", "KTX"), ("케이티엑스", "KTX"), ("새마을호", "SAEMAEUL_ITX"), ("ITX-마음", "SAEMAEUL_ITX"),
            ("무궁화호", "MUGUNGHWA"), ("무궁화", "MUGUNGHWA"), ("ITX-청춘", "ITX_CHEONGCHUN"),
            ("기차 종류는 아무거나", "ALL"), ("열차 종류 상관없이", "ALL"),
        ])

    def cabin_expr(self):
        return self.r.choice([("일반실", "STANDARD"), ("특실", "SPECIAL"), ("우등실", "SUPERIOR"), ("객실은 상관없어요", "ANY")])

    def seat_expr(self):
        return self.r.choice([("창가 자리", "WINDOW"), ("창측으로", "WINDOW"), ("통로 쪽", "AISLE"), ("내측 좌석", "AISLE"),
                              ("창가든 통로든 상관없어요", "ANY")])

    def direction_expr(self):
        return self.r.choice([("순방향", "FORWARD"), ("역방향", "BACKWARD"), ("방향은 상관없어요", "ANY")])

    # ---------- 문장 조립 ----------
    def route(self):
        """(조각 목록, 조건). 출발·도착 중 하나 또는 둘."""
        dep, arr = self.station(), None
        arr = self.station(exclude=(dep,))
        d, a = self.station_word(dep), self.station_word(arr)
        form = self.r.choices(["둘", "도착만", "출발만"], [7, 2, 1])[0]
        if form == "둘":
            pat = self.r.choice([f"{d}에서 {a}", f"{d}에서 {a} 가는", f"{d}서 {a}", f"{d} 출발 {a} 도착",
                                 f"{d}에서 {a}까지", f"{d}에서 {ro(a)}", f"{a} 가는데 {d}에서 출발"])
            return [pat], {"departureStation": dep, "arrivalStation": arr}
        if form == "도착만":
            return [self.r.choice([f"{a} 가는", f"{a}까지", f"{ro(a)} 가는"])], {"arrivalStation": arr}
        return [self.r.choice([f"{d}에서 출발하는", f"{d} 출발"])], {"departureStation": dep}

    def endings(self):
        return self.r.choice(["", "", " 표 끊어 줘", " 기차표 예매해 주세요", " 표 부탁해요", " 열차 있어요?", " 좀 알아봐 줘요",
                              " 예매해 줘", " 표 주세요", " 표 하나 끊어 주세요", " 가고 싶어요"])

    def prefix(self):
        return self.r.choice(["", "", "", "저기 ", "음 ", "있잖아 ", "기차표 좀 ", "예매 좀 하려는데 "])

    def single(self, today):
        parts, cond, unresolved = [], {}, []
        rp, rc = self.route()
        cond.update(rc)
        extras = []
        if self.r.random() < 0.6:
            w, d = self.date_expr(today)
            extras.append(w)
            cond["travelDate"] = d.isoformat()
        time_slot = None
        if self.r.random() < 0.45:
            w, t = self.time_expr()
            extras.append(w)
            cond["departureAfter"] = t
            time_slot = "time"
        elif self.r.random() < 0.08:
            extras.append(self.r.choice(["시간은 상관없어", "아무 때나"]))
            cond["departureAfter"] = "00:00"
            time_slot = "time"
        pax_slot = None
        if self.r.random() < 0.4:
            w, p = self.passengers_expr()
            extras.append(w)
            cond["passengers"] = p
            pax_slot = "passengers"
        for p, fn, key in [(0.12, self.train_expr, "trainType"), (0.1, self.cabin_expr, "cabinClass"),
                           (0.12, self.seat_expr, "seatPosition"), (0.06, self.direction_expr, "seatDirection")]:
            if self.r.random() < p:
                w, v = fn()
                extras.append(w)
                cond[key] = v
        if self.r.random() < 0.05:
            n = str(self.r.randrange(100, 1800))
            extras.append(f"{n}번 열차")
            cond["trainNumber"] = n
        if self.r.random() < 0.25:
            w, slot = self.unresolved_expr()
            if slot is None or (slot == "time" and time_slot is None) or (slot == "passengers" and pax_slot is None):
                extras.append(w)
                unresolved.append(w)
        self.r.shuffle(extras)
        if self.r.random() < 0.5:
            parts = extras[: self.r.randrange(0, len(extras) + 1)]
            parts = parts + rp + [x for x in extras if x not in parts]
        else:
            parts = rp + extras
        sep = self.r.choice([" ", " ", ", "])
        text = self.prefix() + sep.join(parts) + self.endings()
        return " ".join(text.split()), cond, unresolved

    def full_previous(self, today):
        cond = {}
        dep = self.station()
        cond["departureStation"] = dep
        cond["arrivalStation"] = self.station(exclude=(dep,))
        if self.r.random() < 0.7:
            cond["travelDate"] = self.date_expr(today)[1].isoformat()
        if self.r.random() < 0.5:
            cond["departureAfter"] = self.time_expr()[1]
        if self.r.random() < 0.4:
            cond["passengers"] = self.passengers_expr()[1]
        return cond

    def follow_up(self, today):
        """(text, previous_cond, previous_unresolved, answeringField, target_cond, target_unresolved, kind)."""
        prev = self.full_previous(today)
        kind = self.r.choices(["answer", "correct", "unresolved"], [5, 3, 2])[0]
        if kind == "answer":
            field = self.r.choice(["departureStation", "arrivalStation", "travelDate", "departureAfter", "passengers"])
            prev.pop(field, None)
            if field in ("departureStation", "arrivalStation"):
                s = self.station(exclude=tuple(v for k, v in prev.items() if k.endswith("Station")))
                w = self.station_word(s)
                text = self.r.choice([yo(w), yo(w), f"{w}",
                                      f"{w}에서요" if field == "departureStation" else f"{w}까지요",
                                      f"{w}에서 출발해요" if field == "departureStation" else f"{ro(w)} 가요"])
                return text, prev, [], field, {field: s}, [], "answer"
            if field == "travelDate":
                w, d = self.date_expr(today)
                return self.r.choice([yo(w), f"{w}에 갈 거예요", w]), prev, [], field, {field: d.isoformat()}, [], "answer"
            if field == "departureAfter":
                w, t = self.time_expr(after=self.r.choice(["이후", "넘어서", "부터"]))
                return self.r.choice([yo(w), w, f"{w}면 돼요"]), prev, [], field, {field: t}, [], "answer"
            w, p = self.passengers_expr()
            return self.r.choice([yo(w), w]), prev, [], field, {field: p}, [], "answer"
        if kind == "correct":
            field = self.r.choice(["arrivalStation", "departureStation", "travelDate", "departureAfter", "passengers", "seatPosition"])
            lead = self.r.choice(["아 ", "아니 ", "잠깐만 ", "그거 말고 ", ""])
            if field in ("departureStation", "arrivalStation"):
                s = self.station(exclude=tuple(v for k, v in prev.items() if k.endswith("Station")))
                label = "출발" if field == "departureStation" else "도착"
                text = self.r.choice([f"{lead}{label}은 {ro(s)} 바꿔 주세요", f"{lead}{label}역을 {ro(s)} 해 줘",
                                      f"{lead}{s}에서 출발할게요" if label == "출발" else f"{lead}{ro(s)} 갈게요"])
                return text, prev, [], None, {field: s}, [], "correct"
            if field == "travelDate":
                w, d = self.date_expr(today)
                return f"{lead}날짜를 {ro(w)} 바꿔 주세요", prev, [], None, {field: d.isoformat()}, [], "correct"
            if field == "departureAfter":
                w, t = self.time_expr(after="이후")
                return f"{lead}시간은 {ro(w)} 해 주세요", prev, [], None, {field: t}, [], "correct"
            if field == "passengers":
                w, p = self.passengers_expr()
                return f"{lead}인원은 {ro(w)} 바꿔 줘", prev, [], None, {field: p}, [], "correct"
            w, v = self.seat_expr()
            return f"{lead}{ro(w)} 해 주세요", prev, [], None, {field: v}, [], "correct"
        # 이전 unresolved가 이번 발화로 풀리거나 남는 경우
        pending = self.r.choice(["두 명", "세 명", "둘이요", "혼자", "오후쯤", "세 시 전에"])
        prev.pop("passengers", None)
        if pending in ("두 명", "세 명", "둘이요", "혼자") and self.r.random() < 0.6:
            n = {"두 명": 2, "세 명": 3, "둘이요": 2, "혼자": 1}[pending]
            t = self.r.choice(["adult", "senior"])
            word = {"adult": "어른", "senior": "경로"}[t]
            text = self.r.choice([f"{word} {NUM_KO[n]} 명이에요", f"{word}이에요", f"다 {word}예요"])
            return text, prev, [pending], None, {"passengers": {t: n}}, [], "unresolved-resolved"
        w, d = self.date_expr(today)
        return f"{ro(w)} 해 주세요", prev, [pending], None, {"travelDate": d.isoformat()}, [pending], "unresolved-kept"


def to_json(cond, unresolved):
    ordered = {}
    for k in KEY_ORDER:
        if k in cond:
            v = cond[k]
            if k == "passengers":
                v = {pk: v[pk] for pk in PASSENGER_ORDER if pk in v}
            ordered[k] = v
    return json.dumps({"conditions": ordered, "unresolved": unresolved}, ensure_ascii=False, separators=(",", ":"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--n", type=int, default=2000)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--multi", type=float, default=0.3, help="멀티턴 비율")
    args = ap.parse_args()
    g = Gen(random.Random(args.seed))
    seen = set()
    rows = []
    while len(rows) < args.n:
        today, ref = g.reference()
        if g.r.random() < args.multi:
            text, prev, prev_u, field, tc, tu, kind = g.follow_up(today)
            row = {"text": text, "reference": ref, "previous": to_json(prev, prev_u), "answeringField": field or "",
                   "target": to_json(tc, tu), "kind": kind}
        else:
            text, cond, unresolved = g.single(today)
            row = {"text": text, "reference": ref, "previous": "", "answeringField": "",
                   "target": to_json(cond, unresolved), "kind": "single"}
        key = (row["text"], row["previous"])
        if key in seen:
            continue
        seen.add(key)
        rows.append(row)
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        for row in rows:
            f.write(json.dumps(row, ensure_ascii=False) + "\n")
    kinds = {}
    for r in rows:
        kinds[r["kind"]] = kinds.get(r["kind"], 0) + 1
    print("rows", len(rows), kinds)


if __name__ == "__main__":
    main()
