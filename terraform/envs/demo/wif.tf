locals {
  github_repo = "karthik1193/secure-hybrid-rag"
}

resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "github"
  depends_on                = [google_project_service.apis]
}

resource "google_iam_workload_identity_pool_provider" "github" {
  workload_identity_pool_id          = google_iam_workload_identity_pool.github.workload_identity_pool_id
  workload_identity_pool_provider_id = "github-oidc"
  attribute_mapping = {
    "google.subject"       = "assertion.sub"
    "attribute.repository" = "assertion.repository"
    "attribute.ref"        = "assertion.ref"
  }
  # Gatekeeper: GitHub signs tokens for every repo on GitHub
  attribute_condition = "assertion.repository == '${local.github_repo}'"
  oidc {
    issuer_uri = "https://token.actions.githubusercontent.com" # GitHub Actions' OIDC issuer
  }
}

# GitHub jobs from this repo may act as github-deployer
resource "google_service_account_iam_member" "deployer_wif" {
  service_account_id = google_service_account.deployer.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${local.github_repo}"
}

# --- least privilege for the deployer ---
locals { deployer_member = "serviceAccount:${google_service_account.deployer.email}" }

resource "google_artifact_registry_repository_iam_member" "deployer_push" {
  repository = google_artifact_registry_repository.app.name
  location   = var.region
  role       = "roles/artifactregistry.writer" # push/pull images in THIS repo only
  member     = local.deployer_member
}

resource "google_cloud_run_v2_service_iam_member" "deployer_deploy" {
  name     = google_cloud_run_v2_service.app.name
  location = var.region
  role     = "roles/run.developer" # deploy revisions of THIS service, can't change IAM
  member   = local.deployer_member
}

# the canary "watch" step reads the new revision's request logs to count 5xx responses
resource "google_project_iam_member" "deployer_logs" {
  project = var.project_id
  role    = "roles/logging.viewer"
  member  = local.deployer_member
}

# deploying a service that runs AS rag-runtime requires permission to "act as" it
resource "google_service_account_iam_member" "deployer_acts_as_runtime" {
  service_account_id = google_service_account.runtime.name
  role               = "roles/iam.serviceAccountUser"
  member             = local.deployer_member
}

output "wif_provider" {
  value = google_iam_workload_identity_pool_provider.github.name # goes into the workflow
}