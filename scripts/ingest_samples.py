"""Upload every fictional sample PDF in samples/manifest.yaml to a running instance.

Usage (token = a JWT the target environment accepts, e.g. from mint_token.py):
    RAG_TOKEN=... python scripts/ingest_samples.py --base-url https://<service-url>

Prints only file names and status codes, never document content or the token.
"""
import argparse, os, sys
from pathlib import Path

import requests
import yaml

SAMPLES = Path(__file__).resolve().parent.parent / "samples"

parser = argparse.ArgumentParser()
parser.add_argument("--base-url", default="http://localhost:8080")
args = parser.parse_args()

token = os.environ.get("RAG_TOKEN")
if not token:
    sys.exit("Set RAG_TOKEN to a JWT for the target environment")

manifest = yaml.safe_load((SAMPLES / "manifest.yaml").read_text())
failed = 0
for doc in manifest["documents"]:
    path = SAMPLES / doc["file"]
    title = path.stem.replace("-", " ").title()          # hr-leave-policy -> Hr Leave Policy
    with path.open("rb") as f:
        r = requests.post(
            f"{args.base_url.rstrip('/')}/api/documents",
            headers={"Authorization": f"Bearer {token}"},
            files={"file": (path.name, f, "application/pdf")},
            data={"title": title, "department": doc["department"],
                  "clearanceLevel": doc["clearance_level"]},
            timeout=120,                                   # cold start + embedding calls
        )
    print(f"{r.status_code}  {doc['file']}")
    failed += not r.ok
sys.exit(1 if failed else 0)
