"""학습 데이터 분리·응답 마스킹·비교 조건 검사. 원본 다운로드는 하지 않는다."""
import json
import importlib.util
from pathlib import Path
import tempfile
import unittest

from experiments.functiongemma.training.data import generate, load_rows
from experiments.functiongemma.training.train import encode_case
from experiments.functiongemma.training.compare import compare, metrics


class FakeTokenizer:
    def __init__(self):
        self.calls = []

    def apply_chat_template(self, messages, **kwargs):
        self.calls.append(messages)
        if messages[-1].get('role') == 'assistant':
            return [1, 2, 3, 8, 9]
        return [1, 2, 3]


class TuningTests(unittest.TestCase):
    def test_splits_have_no_shared_sentence_or_template(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / 'data'
            manifest = generate(root)
            self.assertEqual([manifest['partitions'][p]['count'] for p in ('train', 'validation', 'holdout')], [160, 20, 40])
            seen_users, seen_groups = set(), set()
            for partition in ('train', 'validation', 'holdout'):
                rows = load_rows(root / f'{partition}.jsonl', partition)
                users, groups = {r['user'] for r in rows}, {r['template_group'] for r in rows}
                self.assertFalse(users & seen_users)
                self.assertFalse(groups & seen_groups)
                seen_users |= users
                seen_groups |= groups
            with self.assertRaises(ValueError):
                load_rows(root / 'holdout.jsonl', 'train')

    def test_v2_excludes_development_sentences_and_keeps_station_holdout(self):
        from experiments.functiongemma.training.data import HOLDOUT_STATIONS_V2, excluded_sentences
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp) / 'v2'
            manifest = generate(root, 'v2')
            self.assertEqual([manifest['partitions'][p]['count'] for p in ('train', 'validation', 'holdout')], [528, 66, 88])
            rows = {p: load_rows(root / f'{p}.jsonl', p) for p in ('train', 'validation', 'holdout')}
            forbidden, _ = excluded_sentences(rows['train'][0]['allowed_tools'])
            for partition_rows in rows.values():
                self.assertFalse({r['user'] for r in partition_rows} & forbidden)
            text = json.dumps(rows['train'] + rows['validation'], ensure_ascii=False)
            self.assertFalse(any(station in text for station in HOLDOUT_STATIONS_V2))
            self.assertNotIn('광주송정로', text)
            self.assertEqual(generate(Path(temp) / 'again', 'v2'), manifest)
            # v2b는 학습 데이터만 보강한다. 검증·최종 시험 데이터는 v2와 같아야 한다.
            extended = generate(Path(temp) / 'v2b', 'v2b')
            for partition in ('validation', 'holdout'):
                self.assertEqual(extended['partitions'][partition], manifest['partitions'][partition])
            self.assertEqual(extended['partitions']['train']['count'], 624)

    def test_generation_is_reproducible_and_does_not_overwrite(self):
        with tempfile.TemporaryDirectory() as temp:
            a, b = Path(temp) / 'a', Path(temp) / 'b'
            self.assertEqual(generate(a), generate(b))
            with self.assertRaises(FileExistsError):
                generate(a)

    def test_encoding_has_only_response_token_count_and_no_expected_in_prompt(self):
        case = {'id': 'mask-check', 'clock': '2026-11-02T09:00:00+09:00', 'state': {}, 'user': '중단해',
                'allowed_tools': ['cancel_task'], 'expected': [[{'name': 'cancel_task', 'arguments': {}}]]}
        contract = {'tools': [{'function': {'name': 'cancel_task'}}]}
        tokenizer = FakeTokenizer()
        encoded = encode_case(tokenizer, case, contract, 10)
        self.assertEqual(encoded, {'input_ids': [1, 2, 3, 8, 9], 'response_tokens': 2})
        self.assertFalse(any(m.get('role') == 'assistant' for m in tokenizer.calls[0]))
        self.assertNotIn('expected', json.dumps(tokenizer.calls[0]))
        with self.assertRaises(ValueError):
            encode_case(FakeTokenizer(), case, contract, 4)

    def test_failures_stay_in_comparison_denominator(self):
        result = metrics([{'exact_match': True, 'status': 'correct'}, {'exact_match': False, 'status': 'timeout'}])
        self.assertEqual(result['exact_match_rate'], .5)
        self.assertEqual(result['total'], 2)

    def test_comparison_rejects_different_cases(self):
        with tempfile.TemporaryDirectory() as temp:
            for name, case_hash in [('before', 'a'), ('after', 'b')]:
                root = Path(temp) / name
                root.mkdir()
                (root / 'metadata.json').write_text(json.dumps({'cases_sha256': case_hash}), encoding='utf-8')
                (root / 'summary.json').write_text('{"total": 1}', encoding='utf-8')
                (root / 'prediction-00.json').write_text(json.dumps({'id': 'one', 'status': 'correct', 'exact_match': True}), encoding='utf-8')
            with self.assertRaisesRegex(ValueError, 'cases_sha256'):
                compare(Path(temp) / 'before', Path(temp) / 'after')

    def test_comparison_rejects_different_case_prompts(self):
        same = {'cases_sha256': 'a', 'contract_sha256': 'c', 'binary_sha256': 'b', 'device': 'd', 'runtime': {}}
        with tempfile.TemporaryDirectory() as temp:
            for name, prompt in [('before', 'p1'), ('after', 'p2')]:
                root = Path(temp) / name
                root.mkdir()
                (root / 'metadata.json').write_text(json.dumps(same), encoding='utf-8')
                (root / 'summary.json').write_text('{"total": 1}', encoding='utf-8')
                (root / 'prediction-00.json').write_text(json.dumps({'id': 'one', 'status': 'correct', 'exact_match': True,
                                                                     'prompt_sha256': prompt}), encoding='utf-8')
            with self.assertRaisesRegex(ValueError, 'prompt_sha256'):
                compare(Path(temp) / 'before', Path(temp) / 'after')

    @unittest.skipUnless(importlib.util.find_spec('torch'), '별도 학습 환경에서 실행')
    def test_completion_loss_updates_only_adapters_on_tiny_random_model(self):
        import torch
        from transformers import Gemma3TextConfig, Gemma3ForCausalLM
        from peft import LoraConfig, get_peft_model
        from experiments.functiongemma.training.train import completion_loss
        torch.set_num_threads(2)
        torch.manual_seed(42)
        config = Gemma3TextConfig(vocab_size=64, hidden_size=32, intermediate_size=64,
                                 num_hidden_layers=2, num_attention_heads=4, num_key_value_heads=2,
                                 head_dim=8, max_position_embeddings=128, sliding_window=64)
        model = get_peft_model(Gemma3ForCausalLM(config), LoraConfig(task_type='CAUSAL_LM', r=2,
                              lora_alpha=4, target_modules=['q_proj', 'v_proj']))
        model.eval()
        encoded = {'input_ids': [1, 2, 3, 4, 5, 6], 'response_tokens': 2}
        loss = completion_loss(model, encoded, torch)
        full = model(input_ids=torch.tensor([[1, 2, 3, 4, 5]]), use_cache=False).logits
        reference = torch.nn.functional.cross_entropy(full[0, -2:].float(), torch.tensor([5, 6]))
        self.assertTrue(torch.allclose(loss, reference, atol=1e-6))
        snapshots = {n: p.detach().clone() for n, p in model.named_parameters()}
        optimizer = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=.001)
        loss.backward()
        optimizer.step()
        changed = [n for n, p in model.named_parameters() if not torch.equal(p, snapshots[n])]
        self.assertTrue(changed)
        self.assertTrue(all('lora_' in name for name in changed))


if __name__ == '__main__':
    unittest.main()
