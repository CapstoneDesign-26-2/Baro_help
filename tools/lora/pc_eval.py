"""평가 프롬프트(TripEvalPcTest.exportPrompts 결과)로 PC에서 생성하고 {set,id,output,ms} jsonl을 쓴다.
채점은 TripEvalPcTest.scoreOutputs(BARO_EVAL_OUTPUTS)가 기기 평가와 같은 후처리로 한다.
기기와 같게 greedy, 출력 최대 256토큰.
실행: python tools/lora/pc_eval.py --prompts artifacts/lora/eval-prompts.jsonl --out artifacts/lora/out-base.jsonl [--adapter DIR]
"""
import argparse
import json
import time

import torch

import common


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--prompts", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--adapter")
    ap.add_argument("--limit", type=int)
    args = ap.parse_args()
    tok, model = common.load(adapter=args.adapter)
    end_id = tok.convert_tokens_to_ids(common.END_OF_TURN)
    rows = common.read_jsonl(args.prompts)[: args.limit]
    with open(args.out, "w", encoding="utf-8") as f:
        for i, row in enumerate(rows):
            if row.get("fixed"):
                output, ms = "", 0
            else:
                ids = common.prompt_ids(tok, row["system"], row["user"]).to("cuda")
                start = time.time()
                with torch.no_grad():
                    out = model.generate(ids, max_new_tokens=256, do_sample=False, eos_token_id=[end_id, tok.eos_token_id])
                ms = int((time.time() - start) * 1000)
                output = tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True)
            f.write(json.dumps({"set": row["set"], "id": row["id"], "output": output, "ms": ms}, ensure_ascii=False) + "\n")
            f.flush()
            if i < 3 or i % 25 == 0:
                print(i, row["id"], ms, "ms", output.replace("\n", " ")[:160], flush=True)


if __name__ == "__main__":
    main()
