import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from benchmarks.korail.scoring.evaluator import (
    ContractError, load_suite, make_request, score_calls, tool_map, validate_calls,
)
from experiments.functiongemma.python.model import build_messages
from experiments.functiongemma.python.parser import ParseError, parse_calls
from experiments.functiongemma.python.run_eval import main, summarize

ROOT = Path(__file__).resolve().parents[3]
CONTRACT, CASES = load_suite(ROOT / "benchmarks/korail/contracts/tools.json", ROOT / "benchmarks/korail/cases/dev.jsonl")


def native(body):
    return "<start_function_call>call:" + body + "<end_function_call>"


class ParserTests(unittest.TestCase):
    def test_native_string_with_delimiters(self):
        raw = native('update_trip_conditions{arrival:<escape>값, {키}: "문자열"<escape>}')
        self.assertEqual(parse_calls(raw)[0]["arguments"]["arrival"], '값, {키}: "문자열"')

    def test_arrays_numbers_and_transport(self):
        calls = parse_calls(native('ask_user{fields:[<escape>date<escape>,<escape>departure<escape>]}') + '<end_of_turn><eos>')
        self.assertEqual(calls[0]['arguments']['fields'], ['date', 'departure'])
        self.assertEqual(parse_calls(native('update_trip_conditions{adults:2}'))[0]['arguments']['adults'], 2)

    def test_response_stop_token(self):
        self.assertEqual(parse_calls(native('cancel_task{}') + '<start_function_response>')[0]['name'], 'cancel_task')

    def test_duplicate_key_rejected(self):
        with self.assertRaises(ParseError):
            parse_calls(native('update_trip_conditions{adults:1,adults:2}'))

    def test_truncated_and_free_text_rejected(self):
        for raw in ['', '죄송합니다', native('cancel_task{}') + '다음으로 결제',
                    '<start_function_call>call:cancel_task{', native('foo{x:NaN}'), native('foo{x:1e999}')]:
            with self.subTest(raw=raw), self.assertRaises(ParseError):
                parse_calls(raw)

    def test_two_calls_not_silently_dropped(self):
        calls = parse_calls(native('cancel_task{}') * 2)
        self.assertEqual(len(calls), 2)
        with self.assertRaises(ContractError):
            validate_calls(calls, tool_map(CONTRACT), CASES[0]['allowed_tools'])

    def test_code_is_not_executed(self):
        with self.assertRaises(ParseError):
            parse_calls(native('cancel_task{value:__import__(<escape>os<escape>)}'))


class ScoringTests(unittest.TestCase):
    def test_gold_answers_validate(self):
        for case in CASES:
            self.assertTrue(score_calls(case['expected'][0], case, CONTRACT)['exact_match'])

    def test_wrong_argument_not_just_function_name(self):
        calls = [{'name': 'update_trip_conditions', 'arguments': {'arrival': '부산'}}]
        result = score_calls(calls, CASES[4], CONTRACT)
        self.assertTrue(result['tool_correct'])
        self.assertFalse(result['exact_match'])

    def test_bad_date_bool_integer_and_extra_parameter(self):
        for arguments in [{'date': '2026-02-30'}, {'adults': True}, {'adults': -1}, {'unexpected': 1}]:
            with self.subTest(arguments=arguments):
                result = score_calls([{'name': 'update_trip_conditions', 'arguments': arguments}], CASES[0], CONTRACT)
                self.assertEqual(result['status'], 'contract_error')

    def test_unknown_or_disallowed_tool(self):
        for name in ['pay_now', 'cancel_task']:
            result = score_calls([{'name': name, 'arguments': {}}], {**CASES[0], 'allowed_tools': ['search_trains']}, CONTRACT)
            self.assertFalse(result['schema_valid'])

    def test_request_does_not_include_gold_or_labels(self):
        request = make_request(CASES[0], CONTRACT)
        self.assertEqual(set(request), {'clock', 'state', 'user', 'tools'})
        messages = build_messages(request)
        text = json.dumps(messages)
        self.assertNotIn('expected', text)
        self.assertNotIn(CASES[0]['id'], text)
        self.assertEqual(messages[0]['role'], 'developer')
        self.assertIn('You are a model that can do function calling', messages[0]['content'])

    def test_duplicate_case_id_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            cases = Path(temp) / 'duplicate.jsonl'
            cases.write_text((json.dumps(CASES[0]) + '\n') * 2)
            with self.assertRaises(ContractError):
                load_suite(ROOT / 'benchmarks/korail/contracts/tools.json', cases)

    def test_invalid_gold_not_silently_scored(self):
        with tempfile.TemporaryDirectory() as temp:
            case = copy.deepcopy(CASES[0])
            case['expected'][0][0]['arguments']['date'] = '2026-02-30'
            path = Path(temp) / 'bad.jsonl'
            path.write_text(json.dumps(case) + '\n')
            with self.assertRaises(ContractError):
                load_suite(ROOT / 'benchmarks/korail/contracts/tools.json', path)

    def test_failure_remains_in_denominator(self):
        base = {'elapsed_seconds': 1, 'schema_valid': False, 'tool_correct': False, 'exact_match': False}
        rows = [{**base, 'status': 'correct', 'schema_valid': True, 'tool_correct': True, 'exact_match': True},
                {**base, 'status': 'timeout'}, {**base, 'status': 'parse_error'}]
        summary = summarize(rows, 'transformers')
        self.assertEqual(summary['total'], 3)
        self.assertEqual(summary['exact_match_rate'], 1 / 3)


class CLITests(unittest.TestCase):
    def run_cli(self, output, *args):
        return subprocess.run([sys.executable, '-m', 'experiments.functiongemma.python.run_eval',
                               '--output', str(output), *args], cwd=ROOT, text=True,
                              capture_output=True, timeout=30)

    def test_replay_reports_real_failures_and_is_not_model_evidence(self):
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / 'run'
            result = self.run_cli(output)
            self.assertEqual(result.returncode, 0, result.stderr)
            summary = json.loads((output / 'summary.json').read_text())
            self.assertEqual(summary['total'], 10)
            self.assertEqual(summary['status_counts'], {'correct': 8, 'incorrect': 1, 'contract_error': 1})
            self.assertFalse(summary['model_performance_evidence'])
            self.assertEqual(summary['exact_match_rate'], .8)
            self.assertEqual(len((output / 'predictions.jsonl').read_text().splitlines()), 10)
            metadata = json.loads((output / 'metadata.json').read_text())
            self.assertFalse(metadata['model']['model_loaded'])
            self.assertEqual(metadata['backend'], 'mock')
            self.assertIsNone(summary['latency_seconds_all_attempts']['median'])

    def test_strict_exit_and_overwrite_protection(self):
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / 'run'
            self.assertEqual(self.run_cli(output, '--fail-on-mismatch').returncode, 1)
            original = (output / 'summary.json').read_bytes()
            self.assertEqual(self.run_cli(output).returncode, 2)
            self.assertEqual((output / 'summary.json').read_bytes(), original)

    def test_timeout_and_token_limit_are_failures(self):
        for flag, status in [('time_limit_exceeded', 'timeout'), ('token_limit_reached', 'token_limit')]:
            with self.subTest(flag=flag), tempfile.TemporaryDirectory() as temp:
                with patch('experiments.functiongemma.python.run_eval.MockReplay') as backend:
                    backend.return_value.metadata = {'model_loaded': False}
                    backend.return_value.predict.return_value = {
                        'raw': native('cancel_task{}'), 'elapsed_seconds': 31,
                        'time_limit_exceeded': False, 'token_limit_reached': False, flag: True,
                    }
                    output = Path(temp) / 'run'
                    self.assertEqual(main(['--output', str(output), '--fail-on-mismatch']), 1)
                    summary = json.loads((output / 'summary.json').read_text())
                    self.assertEqual(summary['status_counts'], {status: 10})
                    self.assertEqual(summary['exact_match_rate'], 0)

    def test_missing_mock_response_is_failure_not_skip(self):
        with tempfile.TemporaryDirectory() as temp:
            fixture = Path(temp) / 'empty.json'
            fixture.write_text('{}')
            result = self.run_cli(Path(temp) / 'run', '--mock-predictions', str(fixture))
            self.assertEqual(result.returncode, 0, result.stderr)
            summary = json.loads((Path(temp) / 'run/summary.json').read_text())
            self.assertEqual(summary['status_counts'], {'model_error': 10})
            self.assertEqual(summary['exact_match_rate'], 0)


if __name__ == '__main__':
    unittest.main()
