"""Retrieval eval for secure-hybrid-rag (phase 4b).

Asks every question in questions.yaml through GET /api/search in four modes and
reports recall@k and MRR per mode, overall and per question type.

  recall@k : share of questions with at least one relevant chunk in the top k
  MRR      : mean of 1/rank of the first relevant chunk (0 when none in the top k)

Usage (app running on :8080, reranker started with --profile rerank and
rag.rerank.enabled=true):

  export RAG_TOKEN=$(python scripts/mint_token.py --sub eval \
      --departments hr,finance,engineering,qa --clearance 3 --ttl 7200)
  python evaluate.py
  python evaluate.py --base-url http://localhost:8080 --k 5 --show-misses
"""

import argparse
import datetime as dt
import os
import re
import statistics
import sys
import time
from pathlib import Path

import requests
import yaml

HERE = Path(__file__).parent

# label -> query params sent to /api/search
MODES = {
    "vector": {"mode": "vector"},
    "keyword": {"mode": "keyword"},
    "hybrid (RRF)": {"mode": "hybrid", "rerank": "false"},
    "hybrid + rerank": {"mode": "hybrid", "rerank": "true"},
}
TYPES = ["paraphrase", "exact", "mixed"]
# The highest score RRF can give (rank 1 in both lists, K=60) is 2/61.
MAX_RRF_SCORE = 2 / 61


def norm(text):
    return re.sub(r"\s+", " ", text).strip().lower()


def first_relevant_rank(chunks, snippets):
    """1-based rank of the first chunk containing any snippet, or None."""
    wanted = [norm(s) for s in snippets]
    for rank, chunk in enumerate(chunks, start=1):
        content = norm(chunk.get("content", ""))
        if any(s in content for s in wanted):
            return rank
    return None


def search(session, base_url, question, k, params):
    started = time.perf_counter()
    resp = session.get(f"{base_url}/api/search", params={"q": question, "k": k, **params}, timeout=60)
    elapsed_ms = (time.perf_counter() - started) * 1000
    resp.raise_for_status()
    return resp.json(), elapsed_ms


def looks_like_rrf(chunks):
    """True when every score fits in RRF's range, i.e. the reranker probably failed open."""
    scores = [c.get("similarity", 0.0) for c in chunks]
    return bool(scores) and all(0 < s <= MAX_RRF_SCORE + 1e-9 for s in scores)


def evaluate(base_url, questions, k, token):
    session = requests.Session()
    # /api/search needs a JWT. Use a token that can see every department, or RLS hides answers.
    session.headers["Authorization"] = f"Bearer {token}"
    results = {}  # mode -> list of {id, type, rank, ms}
    warnings = []

    for label, params in MODES.items():
        # One untimed call first: model loads and JIT warm-up would skew the first latency.
        search(session, base_url, "warm up", k, params)
        rows = []
        fallbacks = 0
        for q in questions:
            chunks, ms = search(session, base_url, q["question"], k, params)
            rows.append({"id": q["id"], "type": q["type"],
                         "rank": first_relevant_rank(chunks, q["contains"]), "ms": ms})
            if params.get("rerank") == "true" and looks_like_rrf(chunks):
                fallbacks += 1
        if fallbacks:
            warnings.append(f"'{label}': {fallbacks}/{len(questions)} answers have RRF-range scores. "
                            "The reranker is probably off or timing out (check rag.rerank.enabled and the app log).")
        results[label] = rows
    return results, warnings


def metrics(rows):
    if not rows:
        return 0.0, 0.0
    recall = sum(r["rank"] is not None for r in rows) / len(rows)
    mrr = sum(1 / r["rank"] for r in rows if r["rank"]) / len(rows)
    return recall, mrr


def report(results, questions, k, show_misses):
    counts = {t: sum(q["type"] == t for q in questions) for t in TYPES}
    lines = [
        f"## Retrieval eval, {len(questions)} questions, k={k}",
        "",
        f"Run {dt.datetime.now():%Y-%m-%d %H:%M}. "
        + ", ".join(f"{counts[t]} {t}" for t in TYPES) + ".",
        "",
        f"| Mode | Recall@{k} | MRR | " + " | ".join(f"MRR {t}" for t in TYPES) + " | Median latency |",
        "|---|---|---|" + "---|" * len(TYPES) + "---|",
    ]
    for label, rows in results.items():
        recall, mrr = metrics(rows)
        per_type = [metrics([r for r in rows if r["type"] == t])[1] for t in TYPES]
        median_ms = statistics.median(r["ms"] for r in rows)
        lines.append(f"| {label} | {recall:.2f} | {mrr:.3f} | "
                     + " | ".join(f"{m:.3f}" for m in per_type)
                     + f" | {median_ms:.0f} ms |")

    lines += ["", "Rank of the first relevant chunk per question (- = not in top k):", "",
              "| Question | Type | " + " | ".join(results) + " |",
              "|---|---|" + "---|" * len(results)]
    for i, q in enumerate(questions):
        ranks = [results[label][i]["rank"] for label in results]
        lines.append(f"| {q['id']}: {q['question']} | {q['type']} | "
                     + " | ".join(str(r) if r else "-" for r in ranks) + " |")

    if show_misses:
        never = [q["id"] for i, q in enumerate(questions)
                 if all(results[label][i]["rank"] is None for label in results)]
        if never:
            lines += ["", f"Never found by any mode (check the label first): {', '.join(never)}"]
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--k", type=int, default=5)
    parser.add_argument("--questions", type=Path, default=HERE / "questions.yaml")
    parser.add_argument("--out", type=Path, default=HERE / "results" / "latest.md")
    parser.add_argument("--token", default=os.environ.get("RAG_TOKEN"),
                        help="JWT for /api/search (default: $RAG_TOKEN)")
    parser.add_argument("--show-misses", action="store_true", help="list questions no mode found")
    args = parser.parse_args()

    if not args.token:
        sys.exit("No token. Set RAG_TOKEN or pass --token (see scripts/mint_token.py).")

    questions = yaml.safe_load(args.questions.read_text())["questions"]
    try:
        results, warnings = evaluate(args.base_url.rstrip("/"), questions, args.k, args.token)
    except requests.HTTPError as e:
        if e.response is not None and e.response.status_code == 401:
            sys.exit("401 Unauthorized: the token is missing, expired or signed with a different secret.")
        sys.exit(f"Search request failed: {e}")
    except requests.RequestException as e:
        sys.exit(f"Search request failed: {e}\nIs the app running at {args.base_url}?")

    text = report(results, questions, args.k, args.show_misses)
    print(text)
    for w in warnings:
        print("WARNING:", w, file=sys.stderr)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(text)
    print(f"Saved to {args.out}")


if __name__ == "__main__":
    main()
