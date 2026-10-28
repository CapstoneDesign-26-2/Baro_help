"""모델에 의존하지 않는 개발용 계약 검증과 함수 호출 채점."""
import json
from datetime import datetime
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker


class ContractError(ValueError):
    pass


def _read(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def tool_map(contract):
    if contract.get("schema_version") != "korail-v0.1":
        raise ContractError("지원하지 않는 도구 계약 버전")
    result = {}
    for tool in contract["tools"]:
        function = tool["function"]
        name = function["name"]
        if name in result:
            raise ContractError(f"중복 도구: {name}")
        Draft202012Validator.check_schema(function["parameters"])
        result[name] = function
    if not result:
        raise ContractError("도구가 비어 있음")
    return result


def validate_calls(calls, functions, allowed_tools):
    # v0.1은 다음 동작 하나를 평가한다. 다단계 실행을 병렬 호출로 대체하지 않는다.
    if not isinstance(calls, list) or len(calls) != 1:
        raise ContractError("다음 동작은 함수 호출 정확히 1개여야 함")
    for call in calls:
        if not isinstance(call, dict) or set(call) != {"name", "arguments"}:
            raise ContractError("함수 호출에는 name과 arguments만 필요")
        name = call["name"]
        if not isinstance(name, str) or name not in functions or name not in allowed_tools:
            raise ContractError(f"등록/허용되지 않은 함수: {name}")
        validator = Draft202012Validator(functions[name]["parameters"], format_checker=FormatChecker())
        errors = list(validator.iter_errors(call["arguments"]))
        if errors:
            error = errors[0]
            raise ContractError(f"{name} 인자 오류 ({list(error.path)}): {error.message}")


def load_suite(contract_path, cases_path):
    contract = _read(contract_path)
    functions = tool_map(contract)
    schema_path = Path(contract_path).with_name("case.schema.json")
    schema = _read(schema_path)
    Draft202012Validator.check_schema(schema)
    validator = Draft202012Validator(schema, format_checker=FormatChecker())
    cases, seen = [], set()
    for number, line in enumerate(Path(cases_path).read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            case = json.loads(line)
            validator.validate(case)
            if case["id"] in seen:
                raise ContractError(f"중복 case ID: {case['id']}")
            seen.add(case["id"])
            if datetime.fromisoformat(case["clock"]).utcoffset() is None:
                raise ContractError("clock에 시간대 필요")
            if not set(case["allowed_tools"]) <= functions.keys():
                raise ContractError("사례가 알 수 없는 도구를 허용함")
            for answer in case["expected"]:
                validate_calls(answer, functions, case["allowed_tools"])
        except Exception as error:
            raise ContractError(f"{cases_path}:{number}: {error}") from error
        cases.append(case)
    if not cases:
        raise ContractError("평가 사례가 없음")
    return contract, cases


def make_request(case, contract):
    """정답·범주·split을 추론 입력에 전달하지 않는다."""
    return {
        "clock": case["clock"],
        "state": case["state"],
        "user": case["user"],
        "tools": [t for t in contract["tools"] if t["function"]["name"] in case["allowed_tools"]],
    }


def score_calls(calls, case, contract):
    try:
        validate_calls(calls, tool_map(contract), case["allowed_tools"])
    except ContractError as error:
        return {"status": "contract_error", "schema_valid": False,
                "tool_correct": False, "exact_match": False, "error": str(error)}
    exact = any(calls == answer for answer in case["expected"])
    names = [call["name"] for call in calls]
    tool_correct = any(names == [c["name"] for c in answer] for answer in case["expected"])
    return {"status": "correct" if exact else "incorrect", "schema_valid": True,
            "tool_correct": tool_correct, "exact_match": exact, "error": None}
