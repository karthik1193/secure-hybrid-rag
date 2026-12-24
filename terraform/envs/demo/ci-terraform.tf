resource "google_service_account" "tf_plan" {
  account_id   = "tf-plan"
  display_name = "Terraform plan (PRs, read-only)"
}

resource "google_service_account" "tf_apply" {
  account_id   = "tf-apply"
  display_name = "Terraform apply (main branch only)"
}

# --- who may impersonate them ---
resource "google_service_account_iam_member" "tf_plan_wif" {
  service_account_id = google_service_account.tf_plan.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${local.github_repo}"
}

resource "google_service_account_iam_member" "tf_apply_wif" {
  service_account_id = google_service_account.tf_apply.name
  role               = "roles/iam.workloadIdentityUser"
  # Only runs on main (after review + merge) can become tf-apply. PR runs have ref refs/pull/<n>/merge.
  # The provider's attribute_condition already limits tokens to our repo.
  member = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.ref/refs/heads/main"
}

# --- what they may do ---
locals {
  tf_plan_roles = [
    "roles/viewer",                       # read resources for refresh
    "roles/iam.securityReviewer",         # read IAM policies (viewer can't)
    "roles/secretmanager.secretAccessor", # refresh reads the db-password secret version
  ]
  tf_apply_roles = [
    "roles/editor",                          # create/modify most resources
    "roles/resourcemanager.projectIamAdmin", # project-level IAM bindings (cloudsql.client)
    "roles/iam.serviceAccountAdmin",         # IAM on service accounts (WIF + actAs bindings)
    "roles/iam.workloadIdentityPoolAdmin",   # the WIF pool/provider
    "roles/secretmanager.admin",             # secret IAM bindings
    "roles/run.admin",                       # Cloud Run IAM (public invoker)
    "roles/artifactregistry.admin",          # registry IAM
  ]
}

resource "google_project_iam_member" "tf_plan" {
  for_each = toset(local.tf_plan_roles)
  project  = var.project_id
  role     = each.value
  member   = "serviceAccount:${google_service_account.tf_plan.email}"
}

resource "google_project_iam_member" "tf_apply" {
  for_each = toset(local.tf_apply_roles)
  project  = var.project_id
  role     = each.value
  member   = "serviceAccount:${google_service_account.tf_apply.email}"
}

# state bucket: plan needs to write the lock file, apply needs to write state
resource "google_storage_bucket_iam_member" "state" {
  for_each = {
    plan  = google_service_account.tf_plan.email
    apply = google_service_account.tf_apply.email
  }
  bucket = "${var.project_id}-tfstate"
  role   = "roles/storage.objectUser"
  member = "serviceAccount:${each.value}"
}

output "tf_plan_sa" { value = google_service_account.tf_plan.email }
output "tf_apply_sa" { value = google_service_account.tf_apply.email }