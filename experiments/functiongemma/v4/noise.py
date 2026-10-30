"""입력 잡음 단계. S1을 보기 전에 규칙을 고정했다. 정답(함수·인자)이 바뀌지 않는 변형만 쓴다.

L1 표기: 띄어쓰기·조사·받침 오타. L2 = L1 + 음성 인식형 표기(숫자 표기 전환·역명 띄어쓰기·"역" 덧붙임·조사 탈락).
L3 = L2 + 구어체(군말·딴소리·같은 말 반복·다른 역을 말했다가 바로잡기).
"""
import random
import re

from experiments.functiongemma.v4.rules import STATIONS, station_spans

DIGIT_TO_KOREAN_COUNT = {1: "한", 2: "두", 3: "세", 4: "네", 5: "다섯", 6: "여섯", 7: "일곱", 8: "여덟", 9: "아홉"}
DIGIT_TO_KOREAN_HOUR = {**DIGIT_TO_KOREAN_COUNT, 10: "열", 11: "열한", 12: "열두"}
KOREAN_TO_DIGIT = {"한": 1, "두": 2, "세": 3, "네": 4, "다섯": 5, "여섯": 6, "일곱": 7, "여덟": 8, "아홉": 9,
                   "열한": 11, "열두": 12, "열": 10}
FILLERS = ["음", "어", "저기", "그 뭐냐", "아이고", "있잖아", "그러니까"]
ASIDES = ["우리 손주가 그러는데", "요즘 무릎이 안 좋아서", "내가 이런 거 잘 몰라서 그런데", "아까도 말했는데",
          "딸이 해 주던 건데", "눈이 침침해서 그래"]
SPLITS = {"천안아산": "천안 아산", "김천구미": "김천 구미", "광주송정": "광주 송정", "동대구": "동 대구",
          "여수엑스포": "여수 엑스포", "평택지제": "평택 지제", "신경주": "신 경주", "창원중앙": "창원 중앙"}


def _protected(text):
    """역명·숫자 위치는 L1 오타 대상에서 뺀다. 오타로 정답 역명이 다른 단어가 되면 정답이 바뀐다."""
    mask = [False] * len(text)
    for s, e, _ in station_spans(text):
        for i in range(s, e):
            mask[i] = True
    # 숫자와 수 단어("한 명", "세 시")도 보호한다. "한"→"하"처럼 바뀌면 사람도 인원을 알 수 없다.
    for m in re.finditer(r"\d+|(다섯|여섯|일곱|여덟|아홉|열한|열두|열|한|두|세|네)(?=\s*(명|분|시|번|사람))", text):
        for i in range(*m.span()):
            mask[i] = True
    return mask


def _batchim_typo(ch, rng):
    code = ord(ch) - 0xAC00
    if not 0 <= code < 11172:
        return ch
    base, final = code - code % 28, code % 28
    if final:
        return chr(0xAC00 + base)
    return chr(0xAC00 + base + rng.choice([4, 8, 16]))


def level1(text, rng):
    text = re.sub(r"으로", lambda m: rng.choice(["으로", "로"]), text)
    text = re.sub(r"에서", lambda m: rng.choice(["에서", "서", "에서"]), text)
    mask = _protected(text)
    chars = list(text)
    candidates = [i for i, c in enumerate(chars) if not mask[i] and "가" <= c <= "힣"]
    for i in rng.sample(candidates, min(len(candidates), max(1, len(candidates) // 15))):
        chars[i] = _batchim_typo(chars[i], rng)
    text = "".join(chars)
    if rng.random() < .5:
        text = re.sub(r"\s+", lambda m: "" if rng.random() < .6 else " ", text)
    else:
        text = re.sub(r"(?<=[가-힣])(?=[가-힣])", lambda m: " " if rng.random() < .08 else "", text)
    return text


def level2(text, rng):
    text = level1(text, rng)
    def swap_count(m):
        n = int(m[1])
        return f"{DIGIT_TO_KOREAN_COUNT[n]} {m[2]}" if n in DIGIT_TO_KOREAN_COUNT and rng.random() < .7 else m[0]
    text = re.sub(r"(\d)\s*(명|분)", swap_count, text)
    def swap_korean_count(m):
        return f"{KOREAN_TO_DIGIT[m[1]]}{m[2]}" if rng.random() < .7 else m[0]
    text = re.sub(r"(다섯|여섯|일곱|여덟|아홉|한|두|세|네)\s*(명|분)", swap_korean_count, text)
    def swap_hour(m):
        n = int(m[1])
        return f"{DIGIT_TO_KOREAN_HOUR[n]} 시" if n in DIGIT_TO_KOREAN_HOUR and rng.random() < .6 else m[0]
    text = re.sub(r"(?<!\d)(\d{1,2})\s*시", swap_hour, text)
    # "역"을 먼저 붙이고 나중에 띄어 쓴다. 띄어 쓴 조각("김천", "구미")에 "역"이 붙어 다른 역명이 되지 않게 한다.
    spans = station_spans(text)
    for s, e, name in reversed(spans):
        if text[e:e + 1] != "역" and rng.random() < .4:
            text = text[:e] + "역" + text[e:]
    for name, split in SPLITS.items():
        if name in text and rng.random() < .5:
            text = text.replace(name, split)
    text = re.sub(r"[.,!?~]", "", text) if rng.random() < .6 else text
    text = re.sub(r"(을|를|은|는)(?=\s)", lambda m: "" if rng.random() < .3 else m[0], text)
    return text


def level3(text, rng):
    # 다른 역을 말했다가 바로잡는 말은 잡음 전 원문에 넣는다. 띄어 쓴 역명 조각 사이에 끼어들지 않게 한다.
    spans = station_spans(text)
    corrected = False
    if spans and rng.random() < .5:
        s, e, name = rng.choice(spans)
        decoy = rng.choice([n for n in STATIONS if n != name and len(n) >= 2 and n not in name and name not in n])
        text = text[:s] + f"{decoy}, 아니 " + text[s:]
        corrected = True
    text = level2(text, rng)
    if rng.random() < .7:
        text = f"{rng.choice(FILLERS)} {text}"
    if rng.random() < .6:
        text = f"{rng.choice(ASIDES)} {text}"
    if not corrected and rng.random() < .5:
        words = text.split()
        if len(words) > 2:
            i = rng.randrange(len(words))
            words.insert(i, words[i])
            text = " ".join(words)
    if rng.random() < .4:
        text = f"{text} {rng.choice(['그거 좀 해 줘', '부탁해요', '알았지', '응'])}"
    return text


LEVELS = {1: level1, 2: level2, 3: level3}


def apply(text, level, seed_key):
    if level == 0:
        return text
    return LEVELS[level](text, random.Random(f"noise-v4-{level}-{seed_key}"))
