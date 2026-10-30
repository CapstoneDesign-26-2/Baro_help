"""실기기 없는 환경에서의 계측 파싱·조작 경계 검사."""
import unittest
from unittest.mock import Mock, patch
import xml.etree.ElementTree as ET

from benchmarks.korail.scoring.evaluator import validate_calls, ContractError
from experiments.functiongemma.device.runtime import Adb, Monitor, infer, parse_proc, parse_thermal
from experiments.functiongemma.device.korail import center, execute, snapshot, tap
from experiments.functiongemma.device.run import device_contract


class DeviceTests(unittest.TestCase):
    def test_proc_name_with_spaces_and_parentheses(self):
        fields = ['S'] + ['0'] * 10 + ['300', '50'] + ['0'] * 15
        result = parse_proc('12 (llama (server)) ' + ' '.join(fields) + '\nVmRSS:\t512000 kB\n100.50 10.0')
        self.assertEqual(result, {'cpu_ticks': 350, 'rss_kib': 512000, 'uptime_seconds': 100.5})

    def test_cpu_can_exceed_one_core(self):
        adb = Mock()
        adb.shell.return_value = '100'
        monitor = Monitor(adb, 12)
        monitor.samples = [{'cpu_ticks': 100, 'rss_kib': 500, 'uptime_seconds': 1},
                           {'cpu_ticks': 500, 'rss_kib': 600, 'uptime_seconds': 2}]
        self.assertEqual(monitor.summary()['cpu_percent_one_core'], 400)
        self.assertEqual(monitor.summary()['rss_peak_sampled_kib'], 600)

    def test_thermal_sensor_types_remain_distinct(self):
        result = parse_thermal('Thermal Status: 0\nTemperature{mValue=37.5, mType=0, mName=AP, mStatus=0}\n'
                               'Temperature{mValue=28.4, mType=2, mName=BAT, mStatus=0}')
        self.assertEqual([s['android_type'] for s in result['sensors']], [0, 2])
        self.assertEqual(result['status'], 0)

    def test_serial_and_bounds_validation(self):
        for serial in ('', 'serial;command', 'serial space'):
            with self.assertRaises(ValueError):
                Adb(serial)
        self.assertEqual(center('[10,20][30,60]'), (20, 40))
        with self.assertRaises(ValueError):
            center('[0,0][0,0]')

    def test_payment_never_taps(self):
        adb = Mock()
        with self.assertRaises(ValueError):
            tap(adb, {'text': '결제하기'}, {'text': '완료'})
        adb.shell.assert_not_called()

    def test_ambiguous_element_does_not_tap(self):
        root = ET.fromstring('<hierarchy><node package="com.korail.talk" text="예매" bounds="[0,0][10,10]"/>'
                             '<node package="com.korail.talk" text="예매" bounds="[0,20][10,30]"/></hierarchy>')
        adb = Mock()
        with patch('experiments.functiongemma.device.korail.snapshot', return_value=root):
            with self.assertRaises(RuntimeError):
                tap(adb, {'text': '예매'}, {'text': '예약 확인'})
        adb.shell.assert_not_called()

    def test_recipe_must_match_actual_call(self):
        with self.assertRaises(ValueError):
            execute(Mock(), {'name': 'search_trains', 'arguments': {}},
                    {'call': {'name': 'reserve_train', 'arguments': {}}, 'steps': []})

    def test_reservation_requires_reviewed_trip(self):
        call = {'name': 'reserve_train', 'arguments': {}}
        with self.assertRaises(ValueError):
            execute(Mock(), call, {'call': call, 'steps': [{'selector': {'text': '예매'}, 'expect': {'text': '결제'}}]})

    def test_result_card_taps_nth_wide_unlabeled_node(self):
        root = ET.fromstring('<hierarchy>'
                             '<node package="com.korail.talk" clickable="true" bounds="[7,53][91,137]"/>'
                             '<node package="com.korail.talk" clickable="true" bounds="[28,498][2276,674]"/>'
                             '<node package="com.korail.talk" clickable="true" bounds="[28,723][2276,904]"/>'
                             '<node package="com.korail.talk" clickable="true" text="열차 조회" bounds="[28,950][2276,1000]"/>'
                             '</hierarchy>')
        after = ET.fromstring('<hierarchy><node package="com.korail.talk" content-desc="KTX 003" bounds="[0,0][10,10]"/></hierarchy>')
        adb = Mock()
        with patch('experiments.functiongemma.device.korail.snapshot', side_effect=[root, after]):
            result = tap(adb, {'result_card': 2}, {'content-desc': 'KTX 003'})
        adb.shell.assert_called_once_with('input', 'tap', '1152', '813')
        self.assertTrue(result['effect_verified'])
        call = {'name': 'select_train', 'arguments': {'train_id': 'c2'}}
        recipe = {'call': call, 'steps': [{'selector': {'result_card': 2}, 'expect': {'content-desc': 'KTX 003'}}],
                  'final_expect': [{'content-desc': 'KTX 003'}]}
        with patch('experiments.functiongemma.device.korail.snapshot', side_effect=[root, root, after, after]):
            self.assertEqual(execute(Mock(), call, recipe)['status'], 'executed')

    def test_reservation_stop_before_does_not_tap(self):
        call = {'name': 'reserve_train', 'arguments': {}}
        root = ET.fromstring('<hierarchy><node package="com.korail.talk" text="바로 예매" bounds="[0,0][10,10]"/></hierarchy>')
        adb = Mock()
        with patch('experiments.functiongemma.device.korail.snapshot', return_value=root):
            result = execute(adb, call, {'call': call, 'reviewed_trip': {'train': 'KTX 001'}, 'stop_before': {'text': '바로 예매'}})
        self.assertEqual(result['status'], 'stopped_before_seat_hold')
        adb.shell.assert_not_called()

    def test_device_extension_does_not_allow_payments(self):
        contract = device_contract()
        functions = {t['function']['name']: t['function'] for t in contract['tools']}
        validate_calls([{'name': 'reserve_train', 'arguments': {}}], functions, list(functions))
        with self.assertRaises(ContractError):
            validate_calls([{'name': 'pay', 'arguments': {}}], functions, list(functions))

    def test_timeout_keeps_measurements(self):
        adb = Mock()
        adb.shell.return_value = '12'
        monitor = Mock()
        monitor.__enter__ = Mock(return_value=monitor)
        monitor.__exit__ = Mock(return_value=False)
        monitor.summary.return_value = {'cpu_seconds': 2, 'rss_peak_sampled_kib': 1234}
        request = {'clock': '2026-10-28T20:00:00+09:00', 'state': {}, 'user': '그만해', 'tools': []}
        with patch('experiments.functiongemma.device.runtime.Monitor', return_value=monitor), \
             patch('experiments.functiongemma.device.runtime.pss', return_value=100), \
             patch('experiments.functiongemma.device.runtime.thermal', return_value={}), \
             patch('experiments.functiongemma.device.runtime.http', side_effect=[{'prompt': 'p'}, {'tokens': [1]}, TimeoutError('늦음')]):
            row = infer(adb, request)
        self.assertEqual(row['status'], 'timeout')
        self.assertEqual(row['metrics']['cpu_seconds'], 2)
        self.assertIsNone(row['calls'])

    def test_temporary_tree_removed_even_if_read_fails(self):
        adb = Mock()
        adb.shell.side_effect = ['', RuntimeError('읽기 실패'), '']
        with self.assertRaises(RuntimeError):
            snapshot(adb)
        self.assertEqual(adb.shell.call_args.args, ('rm', '-f', '/data/local/tmp/baro-window.xml'))


if __name__ == '__main__':
    unittest.main()
