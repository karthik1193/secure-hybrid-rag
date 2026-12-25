# Operating costs, pause and teardown (GCP demo)

## Where the money goes

| Item | Cost | Guard |
|---|---|---|
| Cloud SQL `rag-pg` (db-f1-micro) | ~$0.35/day while running (the only real cost) | pause/resume below |
| Cloud Run | ~$0 at demo traffic | scales to zero, max 2 instances |
| Gemini API | $0 (key from an unbilled AI Studio project: free-tier quota is the cap) | rate limits: 10 asks/min per user, 200/day global |
| Artifact Registry | cents | cleanup policy: keep newest 5, delete older than 7 days |
| Whole project | | $10 budget alert (emails only, it does not stop anything) |

## Pause / resume the database

Pausing stops compute billing; storage still bills and the data is kept.
**While paused the demo is down**: Cloud SQL does not start on demand, new Cloud Run
instances fail their health check and visitors get 503.

```bash
# pause
gcloud sql instances patch rag-pg --activation-policy=NEVER
# resume (takes 5-10 minutes: resume well before you share the link)
gcloud sql instances patch rag-pg --activation-policy=ALWAYS

# check
gcloud sql instances describe rag-pg --format="value(state,settings.activationPolicy)"   # RUNNABLE ALWAYS
gcloud sql operations list --instance=rag-pg --limit=3
curl -s "$(cd terraform/envs/demo && terraform output -raw service_url)/actuator/health"  # {"status":"UP"}
```

- Ctrl-C only stops gcloud from waiting; the operation keeps running. A `409 another operation
  in progress` means wait (`gcloud sql operations wait <NAME>`), not retry.
- Terraform ignores `activation_policy` (`lifecycle.ignore_changes` in `database.tf`), so an
  unrelated apply never flips a paused database back on (or off).

## Full teardown

Order matters: the protections are there to make an accidental destroy impossible.

1. **Stop deployments**: GitHub → Actions → disable the `deploy` and `terraform` workflows.
2. **Drop the database protections** in `terraform/envs/demo/database.tf`, then PR + merge
   (the apply on main changes them in place):
   - `deletion_protection = false` (Terraform's own guard)
   - `settings.deletion_protection_enabled = false` (Google's API-level guard)
3. **Destroy the environment** (the one deliberate local run; CI only applies):
   ```bash
   cd terraform/envs/demo
   terraform init
   TF_VAR_app_image="$(gcloud run services describe secure-hybrid-rag --region us-central1 \
     --format='value(spec.template.spec.containers[0].image)')" terraform destroy
   ```
   Read the plan: it should list every demo resource and nothing else.
4. **Delete the state bucket** (protected by `prevent_destroy` in `terraform/bootstrap`):
   ```bash
   gcloud storage rm -r gs://secure-hybrid-rag-tfstate
   ```
5. **Delete the project**, which also stops any billing left over (recoverable for 30 days):
   ```bash
   gcloud projects delete secure-hybrid-rag
   ```
6. Revoke the Gemini API key in AI Studio, and delete the GitHub environments `demo` and `terraform-demo`.

## Optional hard cap

A budget alert only emails. Google's documented "cap costs" pattern wires the budget to
Pub/Sub and a Cloud Function that disables billing on the project when the budget is hit.
It stops everything (including the demo), so it is not used here.
