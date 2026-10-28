"""USB로 연결한 Android에서 실행 중인 llama.cpp를 호출하고 계측한다.

모델 추론은 탭에서 수행한다. PC는 프롬프트 구성·채점·기록만 담당한다.
"""
import hashlib
import json
import re
import shlex
import subprocess
import threading
import time
from pathlib import Path
from urllib.request import Request, urlopen

from experiments.functiongemma.python.model import build_messages
from experiments.functiongemma.python.parser import parse_calls

REMOTE = "/data/local/tmp/baro-eval"


class Adb:
    def __init__(self, serial):
        if not serial or not re.fullmatch(r"[A-Za-z0-9._:-]+", serial):
            raise ValueError("실제 기기의 serial을 명시해야 합니다")
        self.serial = serial

    def run(self, *args, timeout=30):
        result = subprocess.run(["adb", "-s", self.serial, *args], capture_output=True,
                                encoding="utf-8", errors="replace", timeout=timeout)
        if result.returncode:
            raise RuntimeError(result.stderr.strip() or result.stdout.strip())
        return result.stdout.strip()

    def shell(self, *args, timeout=30):
        return self.run("shell", shlex.join([str(a) for a in args]), timeout=timeout)

    def metadata(self):
        return {
            "model": self.shell("getprop", "ro.product.model"),
            "android": self.shell("getprop", "ro.build.version.release"),
            "abi": self.shell("getprop", "ro.product.cpu.abi"),
            "mem_total_kib": int(re.search(r"MemTotal:\s+(\d+)", self.shell("cat", "/proc/meminfo"))[1]),
            "korail_package": "com.korail.talk",
            "korail_version": re.search(r"versionName=(\S+)", self.shell("dumpsys", "package", "com.korail.talk"))[1],
        }


def http(path, payload=None, timeout=120):
    data = None if payload is None else json.dumps(payload, ensure_ascii=False).encode("utf-8")
    request = Request("http://127.0.0.1:18080" + path, data=data,
                      headers={"Content-Type": "application/json"})
    with urlopen(request, timeout=timeout) as response:
        return json.load(response)


def launch(adb, output, timeout=60, model_name="model.gguf"):
    """서버 기동부터 health 응답까지 측정한다. 순수 모델 로딩 시간과 구분한다."""
    if not re.fullmatch(r"[A-Za-z0-9_-]+\.gguf", model_name):
        raise ValueError("기기 실험 폴더 안의 GGUF 파일명만 지정할 수 있습니다")
    existing = adb.shell("ps", "-A", "-o", "NAME").splitlines()
    if "llama-server" in existing:
        raise RuntimeError("이미 실행 중인 서버가 있습니다. 중복 기동하지 않습니다")
    output = Path(output)
    output.mkdir(parents=True, exist_ok=False)
    adb.run("forward", "tcp:18080", "tcp:18080")
    command = (f"cd {REMOTE} && LD_LIBRARY_PATH=. exec ./llama-server -m {model_name} "
               "--host 127.0.0.1 --port 18080 -c 4096 -t 4 -ngl 0 --parallel 1 --jinja --special --log-disable")
    started = time.perf_counter()
    with (output / "server.log").open("wb") as log:
        process = subprocess.Popen(["adb", "-s", adb.serial, "shell", command], stdout=log, stderr=log,
                                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    while time.perf_counter() - started < timeout:
        if process.poll() is not None:
            raise RuntimeError(f"서버가 종료됐습니다: {output / 'server.log'}")
        try:
            if http("/health", timeout=1).get("status") == "ok":
                record = {"ready_seconds_pc": time.perf_counter() - started, "host_adb_pid": process.pid,
                          "device_pid": int(adb.shell("pidof", "llama-server")),
                          "scope": "프로세스 기동+모델 로딩+기본 warmup+USB·health 관찰. 순수 로딩이나 storage cold 아님",
                          "command": command}
                (output / "startup.json").write_text(json.dumps(record, ensure_ascii=False, indent=2), encoding="utf-8")
                return record
        except (OSError, ValueError):
            pass
        time.sleep(.25)
    # 미확인 PID를 추측해 종료하지 않는다. 시작 실패를 성공으로 기록하지 않는다.
    raise TimeoutError("서버 준비 시간 초과. device PID와 server.log를 확인하세요")


def parse_proc(text):
    """stat의 프로세스 이름에 공백이 있어도 CPU tick과 uptime을 읽는다."""
    lines = text.splitlines()
    fields = lines[0].rsplit(")", 1)[1].split()
    rss = re.search(r"^VmRSS:\s+(\d+)", text, re.MULTILINE)
    return {"cpu_ticks": int(fields[11]) + int(fields[12]),
            "rss_kib": int(rss[1]) if rss else None,
            "uptime_seconds": float(lines[-1].split()[0])}


def parse_thermal(text):
    status = re.search(r"Thermal Status:\s*(\d+)", text)
    sensors = []
    for value, kind, name in re.findall(r"Temperature\{mValue=([-\d.]+), mType=(\d+), mName=([^,}]+)", text):
        # 같은 이름의 과거 기록을 섞지 않도록 호출부가 현재 HAL 부분만 전달한다.
        sensors.append({"name": name, "android_type": int(kind), "celsius": float(value)})
    return {"status": int(status[1]) if status else None, "sensors": sensors}


class Monitor:
    def __init__(self, adb, pid, interval=1.0):
        self.adb, self.pid, self.interval = adb, int(pid), interval
        self.samples, self.errors = [], []
        self.stop_event = threading.Event()
        self.thread = None
        self.hz = int(adb.shell("getconf", "CLK_TCK"))

    def sample(self):
        try:
            text = self.adb.shell("cat", f"/proc/{self.pid}/stat", f"/proc/{self.pid}/status", "/proc/uptime")
            self.samples.append(parse_proc(text))
        except Exception as error:
            self.errors.append(str(error))

    def _loop(self):
        while not self.stop_event.wait(self.interval):
            self.sample()

    def __enter__(self):
        self.sample()
        self.thread = threading.Thread(target=self._loop, daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *_):
        self.stop_event.set()
        self.thread.join(timeout=35)
        self.sample()

    def summary(self):
        first, last = (self.samples[0], self.samples[-1]) if len(self.samples) > 1 else (None, None)
        elapsed = last["uptime_seconds"] - first["uptime_seconds"] if first else 0
        cpu = (last["cpu_ticks"] - first["cpu_ticks"]) / self.hz if first else None
        rss = [s["rss_kib"] for s in self.samples if s["rss_kib"] is not None]
        return {"pid": self.pid, "cpu_seconds": cpu, "sample_window_seconds": elapsed,
                "cpu_percent_one_core": cpu / elapsed * 100 if elapsed > 0 else None,
                "rss_peak_sampled_kib": max(rss) if rss else None,
                "sample_interval_seconds": self.interval, "sample_count": len(self.samples),
                "errors": self.errors, "samples": self.samples}


def thermal(adb):
    try:
        text = adb.shell("dumpsys", "thermalservice")
        # 현재 HAL 온도와 알림 이력을 분리한다. 미지원이면 원문은 저장하지 않는다.
        current = text.split("Current temperatures from HAL:", 1)
        block = current[1].split("Current cooling devices", 1)[0] if len(current) == 2 else ""
        result = parse_thermal(block)
        status = re.search(r"Thermal Status:\s*(\d+)", text)
        result["status"] = int(status[1]) if status else None
        return result
    except Exception as error:
        return {"status": None, "sensors": [], "error": str(error)}


def pss(adb, pid):
    try:
        text = adb.shell("dumpsys", "meminfo", str(int(pid)))
        match = re.search(r"TOTAL PSS:\s*(\d+)", text)
        if not match:
            match = re.search(r"^\s*TOTAL\s+(\d+)", text, re.MULTILINE)
        return int(match[1]) if match else None
    except Exception:
        return None


def infer(adb, request, timeout=120):
    """정답 없는 입력만 전송한다. 원문을 보정하지 않고 기존 파서로 해석한다."""
    adb.run("forward", "tcp:18080", "tcp:18080")
    pids = adb.shell("pidof", "llama-server").split()
    if len(pids) != 1:
        raise RuntimeError("탭 내부 llama-server가 정확히 1개 필요합니다")
    pid = int(pids[0])
    before = {"pss_kib": pss(adb, pid), "thermal": thermal(adb)}
    started = time.perf_counter()
    prompt = http("/apply-template", {"messages": build_messages(request), "tools": request["tools"]})["prompt"]
    input_tokens = len(http("/tokenize", {"content": prompt, "add_special": True})["tokens"])
    if input_tokens > 2048:
        raise ValueError(f"입력 토큰 한도 초과: {input_tokens}. 자동으로 자르지 않습니다")
    response, failure = {}, None
    with Monitor(adb, pid) as monitor:
        try:
            response = http("/completion", {"prompt": prompt, "n_predict": 256, "temperature": 0,
                                           "seed": 42, "cache_prompt": False, "stream": False,
                                           "return_tokens": True, "stop": ["<start_function_response>"]}, timeout)
        except Exception as error:
            failure = error
    elapsed = time.perf_counter() - started
    row = {"raw": response.get("content"), "calls": None, "status": "parse_error",
           "elapsed_seconds_pc_roundtrip": elapsed, "timings_device": response.get("timings"),
           "tokens": response.get("tokens"), "truncated": response.get("truncated", False),
           "metrics": monitor.summary(), "before": before,
           "after": {"pss_kib": pss(adb, pid), "thermal": thermal(adb)},
           "prompt_sha256": hashlib.sha256(prompt.encode()).hexdigest(), "input_tokens_checked": input_tokens,
           "autonomous_task_success": False, "operator_intervention": False}
    if failure is not None:
        row.update(status="timeout" if isinstance(failure, TimeoutError) else "runtime_error", error=str(failure))
        return row
    if response.get("truncated") or response.get("stopped_limit") or response.get("stop_type") == "limit":
        row.update(status="token_limit", error="입력 또는 출력 토큰 한도 초과")
        return row
    try:
        row["calls"] = parse_calls(response["content"])
        row["status"] = "parsed"
    except ValueError as error:
        row["error"] = str(error)
    return row
