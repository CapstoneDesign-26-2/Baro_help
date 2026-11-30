"""요청 해석 LoRA 학습(QLoRA: 층은 nf4, 어댑터는 bf16 연산, RTX 4050 6GB). 정답 JSON과 턴 끝 토큰에만 손실을 준다.

대상: 언어 모델 각 층의 q·o 투영과 MLP(gate·up·down). k·v는 KV를 직접 만드는 앞쪽 층에만 붙인다.
뒤쪽 num_kv_shared_layers개 층은 앞 층의 KV를 재사용해 그 층의 k·v 가중치를 쓰지 않는다.
실행: python tools/lora/train.py --data artifacts/lora/train.jsonl --out artifacts/lora/adapter-v1
"""
import argparse
import math
import random
import time

import torch

import common


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--epochs", type=float, default=2)
    ap.add_argument("--lr", type=float, default=1e-4)
    ap.add_argument("--rank", type=int, default=16)
    ap.add_argument("--accum", type=int, default=8)
    ap.add_argument("--limit", type=int)
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args()
    random.seed(args.seed)
    torch.manual_seed(args.seed)

    from peft import LoraConfig, get_peft_model

    tok, model = common.load(quant4=True)
    cfg = model.config.get_text_config()
    n_layers, n_shared = cfg.num_hidden_layers, getattr(cfg, "num_kv_shared_layers", 0)
    first_shared = n_layers - n_shared
    kv_layers = "|".join(str(i) for i in range(first_shared))
    target = (rf".*language_model\.layers\.\d+\.(self_attn\.(q_proj|o_proj)|mlp\.(gate_proj|up_proj|down_proj))"
              rf"|.*language_model\.layers\.({kv_layers})\.self_attn\.(k_proj|v_proj)")
    model = get_peft_model(model, LoraConfig(r=args.rank, lora_alpha=args.rank * 2, lora_dropout=0.05,
                                             target_modules=target, task_type="CAUSAL_LM"))
    model.print_trainable_parameters()
    model.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False})
    model.enable_input_require_grads()
    model.config.use_cache = False

    end = common.END_OF_TURN
    examples = []
    for row in common.read_jsonl(args.data)[: args.limit]:
        p = common.prompt_ids(tok, row["system"], row["user"])[0]
        t = tok(row["target"] + end, add_special_tokens=False, return_tensors="pt").input_ids[0]
        examples.append((p, t))
    print("examples", len(examples), "max prompt", max(len(p) for p, _ in examples), "max target", max(len(t) for _, t in examples))

    params = [p for p in model.parameters() if p.requires_grad]
    opt = torch.optim.AdamW(params, lr=args.lr, weight_decay=0.0)
    total_steps = math.ceil(len(examples) * args.epochs / args.accum)
    warmup = max(1, total_steps // 20)
    sched = torch.optim.lr_scheduler.LambdaLR(
        opt, lambda s: min(1.0, (s + 1) / warmup) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / total_steps))))
    model.train()
    order = []
    while len(order) < len(examples) * args.epochs:
        o = list(range(len(examples)))
        random.shuffle(o)
        order += o
    order = order[: int(len(examples) * args.epochs)]
    start, running, step = time.time(), 0.0, 0
    for i, idx in enumerate(order):
        p, t = examples[idx]
        ids = torch.cat([p, t]).unsqueeze(0).to("cuda")
        out = model(input_ids=ids, logits_to_keep=len(t) + 1)
        logits = out.logits[0, :-1].float()
        loss = torch.nn.functional.cross_entropy(logits, t.to("cuda")) / args.accum
        loss.backward()
        running += loss.item()
        if (i + 1) % args.accum == 0 or i + 1 == len(order):
            torch.nn.utils.clip_grad_norm_(params, 1.0)
            opt.step()
            sched.step()
            opt.zero_grad(set_to_none=True)
            step += 1
            if step % 10 == 0 or step == 1:
                el = time.time() - start
                print(f"step {step}/{total_steps} loss {running / (10 if step > 1 else 1):.4f} "
                      f"{el / (i + 1):.2f}s/ex eta {el / (i + 1) * (len(order) - i - 1) / 60:.1f}min "
                      f"mem {torch.cuda.max_memory_allocated() / 2**30:.2f}GB", flush=True)
                running = 0.0
    model.save_pretrained(args.out)
    print("saved", args.out, f"{(time.time() - start) / 60:.1f}min")


if __name__ == "__main__":
    main()
