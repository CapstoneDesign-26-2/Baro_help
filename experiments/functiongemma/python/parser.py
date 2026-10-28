"""FunctionGemma 전용 호출 포맷 파서. 출력 문자열을 실행하지 않는다."""
import json
import math
import re


class ParseError(ValueError):
    pass


class _Reader:
    def __init__(self, text):
        if len(text) > 100_000:
            raise ParseError("출력 크기 한도 초과")
        self.text, self.pos = text, 0

    def space(self):
        while self.pos < len(self.text) and self.text[self.pos].isspace():
            self.pos += 1

    def take(self, token):
        self.space()
        if not self.text.startswith(token, self.pos):
            raise ParseError(f"위치 {self.pos}: {token} 필요")
        self.pos += len(token)

    def identifier(self):
        self.space()
        match = re.match(r"[A-Za-z_][A-Za-z0-9_]*", self.text[self.pos:])
        if not match:
            raise ParseError(f"위치 {self.pos}: 식별자 필요")
        self.pos += len(match[0])
        return match[0]

    def value(self, depth=0):
        if depth > 16:
            raise ParseError("중첩 한도 초과")
        self.space()
        if self.text.startswith("<escape>", self.pos):
            self.pos += len("<escape>")
            end = self.text.find("<escape>", self.pos)
            if end < 0:
                raise ParseError("닫히지 않은 문자열")
            value = self.text[self.pos:end]
            self.pos = end + len("<escape>")
            return value
        if self.text.startswith("{", self.pos):
            self.pos += 1
            result = {}
            self.space()
            if self.text.startswith("}", self.pos):
                self.pos += 1
                return result
            while True:
                key = self.identifier()
                if key in result:
                    raise ParseError(f"중복 인자: {key}")
                self.take(":")
                result[key] = self.value(depth + 1)
                self.space()
                if self.text.startswith("}", self.pos):
                    self.pos += 1
                    return result
                self.take(",")
        if self.text.startswith("[", self.pos):
            self.pos += 1
            result = []
            self.space()
            if self.text.startswith("]", self.pos):
                self.pos += 1
                return result
            while True:
                result.append(self.value(depth + 1))
                self.space()
                if self.text.startswith("]", self.pos):
                    self.pos += 1
                    return result
                self.take(",")
        match = re.match(r"(?:true|false|null|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?)", self.text[self.pos:])
        if not match:
            raise ParseError(f"위치 {self.pos}: 지원하지 않는 값")
        self.pos += len(match[0])
        value = json.loads(match[0])
        if isinstance(value, float) and not math.isfinite(value):
            raise ParseError("유한하지 않은 숫자")
        return value


def parse_calls(raw):
    reader = _Reader(raw)
    calls = []
    while True:
        reader.space()
        if not reader.text.startswith("<start_function_call>", reader.pos):
            break
        reader.take("<start_function_call>")
        reader.take("call:")
        name = reader.identifier()
        arguments = reader.value()
        if not isinstance(arguments, dict):
            raise ParseError("인자는 객체여야 함")
        reader.take("<end_function_call>")
        calls.append({"name": name, "arguments": arguments})
    # 전송 종료 토큰 외의 설명·추가 텍스트를 조용히 버리지 않는다.
    while True:
        reader.space()
        token = next((t for t in ("<end_of_turn>", "<eos>", "<start_function_response>") if raw.startswith(t, reader.pos)), None)
        if token is None:
            break
        reader.take(token)
    reader.space()
    if not calls or reader.pos != len(raw):
        raise ParseError("함수 호출 없음 또는 호출 바깥에 예상하지 않은 텍스트")
    return calls
