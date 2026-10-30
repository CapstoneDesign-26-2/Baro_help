"""코레일+ 7.1.0의 실제 접근성 노드를 이용한 감독형 실행기.

원시 화면/트리는 파일에 남기지 않는다. 미관찰 단계는 조작하지 않는다.
"""
import hashlib
import re
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.korail.talk"
PAYMENT = re.compile(r"결제|발권|구매|지급")


def labels(root):
    return {n.get(k, "") for n in root.iter("node") for k in ("text", "content-desc") if n.get(k)}


def snapshot(adb):
    adb.shell("uiautomator", "dump", "/data/local/tmp/baro-window.xml", timeout=40)
    try:
        text = adb.shell("cat", "/data/local/tmp/baro-window.xml")
    finally:
        # 우리 실행기가 만든 단일 임시 트리만 제거한다. 계정 화면을 기기에 남기지 않는다.
        adb.shell("rm", "-f", "/data/local/tmp/baro-window.xml")
    root = ET.fromstring(text[text.index("<?xml"):])
    if not any(n.get("package") == PACKAGE for n in root.iter("node")):
        raise RuntimeError("코레일톡 화면이 전면에 있지 않습니다")
    return root


def fingerprint(root):
    return hashlib.sha256(ET.tostring(root)).hexdigest()


def center(bounds):
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
    if not match:
        raise ValueError("유효하지 않은 접근성 좌표")
    x1, y1, x2, y2 = map(int, match.groups())
    if x2 <= x1 or y2 <= y1:
        raise ValueError("화면에 표시되지 않은 노드")
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap(adb, selector, expected_after, timeout=12, scroll=False):
    """매 조작 직전에 새 노드를 찾고, 지정한 후속 화면을 확인한다.

    조회 결과 카드는 접근성 글자가 없어 {"result_card": 순서}로 고른다. 맞는 열차인지는 expected_after
    (카드를 누른 뒤 아래 시트의 열차 이름)로만 확인한다.
    """
    if set(selector) - {"text", "content-desc", "result_card"} or len(selector) != 1:
        raise ValueError("정확한 text·content-desc 또는 result_card 선택자 하나가 필요합니다")
    value = next(iter(selector.values()))
    if "result_card" in selector and not (isinstance(value, int) and value >= 1):
        raise ValueError("result_card는 1부터 세는 카드 순서입니다")
    if not value or isinstance(value, str) and PAYMENT.search(value):
        raise ValueError("결제·발권 관련 조작은 실행하지 않습니다")
    root = snapshot(adb)
    # 결제 화면에는 도달 확인만 허용한다. 다른 버튼도 자동 클릭하지 않는다.
    if any(PAYMENT.search(s) and ("하기" in s or "발권" in s or "결제금액" in s) for s in labels(root)):
        raise RuntimeError("결제 직전 화면 감지: 자동 조작 정지")
    def find(tree):
        if "result_card" in selector:
            # 글자 없는 클릭 노드 중 화면 폭의 80% 이상인 것을 위에서부터 센다. 헤더 아래 목록 카드만 남는다.
            nodes = [n for n in tree.iter("node") if n.get("package") == PACKAGE and n.get("clickable") == "true"
                     and not n.get("text") and not n.get("content-desc") and n.get("enabled") != "false"]
            boxes = [(n, list(map(int, re.findall(r"\d+", n.get("bounds", ""))))) for n in nodes]
            boxes = [(n, b) for n, b in boxes if len(b) == 4]
            widest = max((b[2] - b[0] for _, b in boxes), default=0)
            cards = sorted([(b[1], n) for n, b in boxes if b[2] - b[0] >= widest * .8 and b[1] > 450], key=lambda x: x[0])
            return [cards[selector["result_card"] - 1][1]] if len(cards) >= selector["result_card"] else []
        return [n for n in tree.iter("node") if n.get("package") == PACKAGE
                and n.get("enabled") != "false"
                and all(n.get(k) == v for k, v in selector.items())]
    matches = find(root)
    if scroll and not matches:
        for _ in range(16):
            containers = [n for n in root.iter("node") if n.get("scrollable") == "true" and n.get("package") == PACKAGE]
            if len(containers) != 1:
                raise RuntimeError("유일한 스크롤 목록이 없어 자동 탐색을 중지합니다")
            bounds = list(map(int, re.findall(r"\d+", containers[0].get("bounds", ""))))
            if len(bounds) != 4:
                raise RuntimeError("스크롤 영역 좌표를 확인하지 못했습니다")
            x1, y1, x2, y2 = bounds
            adb.shell("input", "swipe", (x1+x2)//2, int(y1+(y2-y1)*.85),
                      (x1+x2)//2, int(y1+(y2-y1)*.2), "400")
            root = snapshot(adb)
            matches = find(root)
            if matches:
                break
    bounds = {n.get("bounds", "") for n in matches}
    if len(bounds) != 1:
        raise RuntimeError(f"유일한 화면 요소를 찾지 못했습니다: {selector}")
    x, y = center(bounds.pop())
    adb.shell("input", "tap", str(x), str(y))
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        after = snapshot(adb)
        if all(any(n.get(k) == v for n in after.iter("node")) for k, v in expected_after.items()):
            return {"selector": selector, "effect_verified": True,
                    "before_sha256": fingerprint(root), "after_sha256": fingerprint(after)}
        time.sleep(.3)
    raise RuntimeError("조작 후 기대 화면을 확인하지 못했습니다. 재클릭하지 않습니다")


def execute(adb, call, recipe):
    """관찰해 작성한 단계만 실행한다. 예약에는 검토한 구체 조건이 필요하다."""
    if recipe.get("call") != call:
        raise ValueError("실행 레시피가 검증된 함수·인자와 일치하지 않습니다")
    if call["name"] in {"ask_user", "handoff_to_user", "cancel_task"}:
        return {"status": "handoff" if call["name"] != "cancel_task" else "cancelled",
                "effect_verified": True, "steps": []}
    if call["name"] == "reserve_train" and not recipe.get("reviewed_trip"):
        raise ValueError("예약에는 사용자 조건을 확인한 reviewed_trip이 필요합니다")
    if call["name"] == "reserve_train" and recipe.get("stop_before"):
        # 바로 예매를 누르면 좌석이 잡힌다. 버튼이 보이는지만 확인하고 누르지 않는다.
        root = snapshot(adb)
        present = any(all(n.get(k) == v for k, v in recipe["stop_before"].items()) for n in root.iter("node"))
        return {"status": "stopped_before_seat_hold" if present else "execution_error", "effect_verified": present,
                "steps": [], "scope": "예매 버튼 확인 후 정지. 누르지 않아 좌석을 잡지 않음"}
    steps = recipe.get("steps", [])
    if not steps or len(steps) > 40:
        raise ValueError("관찰된 화면의 실행 단계 1~40개가 필요합니다")
    if not recipe.get("final_expect"):
        raise ValueError("실행 완료 판정에는 final_expect 화면 조건이 필요합니다")
    for step in steps:
        if not step.get("expect") or not step.get("selector"):
            raise ValueError("모든 조작에 선택자와 후속 화면 조건이 필요합니다")
        if any(isinstance(v, str) and PAYMENT.search(v) for v in step["selector"].values()):
            raise ValueError("레시피에 결제·발권 조작이 포함되어 있습니다")
    initial = snapshot(adb)
    for assertion in recipe.get("pre_expect", []):
        if not all(any(n.get(k) == v for n in initial.iter("node")) for k, v in assertion.items()):
            raise RuntimeError("실제 화면이 레시피의 시작 조건과 다릅니다")
    started = time.perf_counter()
    events = []
    for index, step in enumerate(steps):
        if not step.get("expect"):
            raise ValueError("모든 조작에 후속 화면 조건이 필요합니다")
        try:
            events.append(tap(adb, step["selector"], step["expect"], scroll=step.get("scroll", False)))
        except Exception as error:
            return {"status": "execution_error", "effect_verified": False, "steps": events,
                    "failed_step_index": index, "error": str(error), "may_have_changed_screen": True,
                    "elapsed_seconds_with_ui_observation": time.perf_counter() - started}
    final = snapshot(adb)
    for assertion in recipe["final_expect"]:
        if not all(any(n.get(k) == v for n in final.iter("node")) for k, v in assertion.items()):
            return {"status": "execution_error", "effect_verified": False, "steps": events,
                    "error": "최종 화면 조건 미충족", "may_have_changed_screen": True}
    return {"status": "executed", "effect_verified": True, "steps": events,
            "elapsed_seconds_with_ui_observation": time.perf_counter() - started,
            "scope": "명시된 단계의 화면 변화 검증. 전체 예약 성공을 뜻하지 않음"}
