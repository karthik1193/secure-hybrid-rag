locals {
  runtime_member = "serviceAccount:${google_service_account.runtime.email}"
}

# Let the app connect to Cloud SQL through the connector
resource "google_project_iam_member" "runtime_sql_client" {
  project = var.project_id
  role    = "roles/cloudsql.client"
  member  = local.runtime_member
}

# Let the app read each of the 3 secrets, and ONLY these 3
resource "google_secret_manager_secret_iam_member" "runtime_reads" {
  for_each  = google_secret_manager_secret.app
  secret_id = each.value.id
  role      = "roles/secretmanager.secretAccessor"
  member    = local.runtime_member
}