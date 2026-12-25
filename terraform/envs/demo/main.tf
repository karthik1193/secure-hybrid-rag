# 1. APIs: one resource per service, created in a loop.
#    disable_on_destroy = false: removing this resource must never switch an API off,
#    because that can break anything else using it.
resource "google_project_service" "apis" {
  for_each = toset([
    "run.googleapis.com",                  # Cloud Run: runs the app container
    "artifactregistry.googleapis.com",     # Artifact Registry: private Docker images
    "sqladmin.googleapis.com",             # Cloud SQL Admin: create/manage Postgres
    "secretmanager.googleapis.com",        # Secret Manager: JWT secret, Gemini key, DB password
    "iam.googleapis.com",                  # IAM: service accounts and roles
    "iamcredentials.googleapis.com",       # short-lived tokens (GitHub Actions via Workload Identity)
    "sts.googleapis.com",                  # Security Token Service: swaps GitHub's OIDC token for a Google token (WIF)
    "cloudresourcemanager.googleapis.com", # project IAM + metadata reads (needed by service-account callers, e.g. CI)
    "serviceusage.googleapis.com",         # enable/list APIs (google_project_service itself)
  ])
  service            = each.value
  disable_on_destroy = false
}

# 2. Docker image repository (images: us-central1-docker.pkg.dev/<project>/secure-hybrid-rag/<image>:<git-sha>)
resource "google_artifact_registry_repository" "app" {
  location      = var.region
  repository_id = "secure-hybrid-rag"
  format        = "DOCKER"
  description   = "Container images for the secure-hybrid-rag app"
  depends_on    = [google_project_service.apis]
  docker_config {
    immutable_tags = true # a pushed tag can never be overwritten
  }
  cleanup_policy_dry_run = false
  cleanup_policies {
    id     = "keep-last-5"
    action = "KEEP"
    most_recent_versions { keep_count = 5 }
  }
  cleanup_policies {
    id     = "delete-old"
    action = "DELETE"
    condition { older_than = "604800s" }
  }
}

# Cloud Run runs the app
resource "google_service_account" "runtime" {
  account_id   = "rag-runtime"
  display_name = "Cloud Run runtime for secure-hybrid-rag"
  depends_on   = [google_project_service.apis]
}

# GitHub Actions deploys as this account, via Workload Identity Federation (no JSON keys).
resource "google_service_account" "deployer" {
  account_id   = "github-deployer"
  display_name = "GitHub Actions deploy pipeline"
  depends_on   = [google_project_service.apis]
}

