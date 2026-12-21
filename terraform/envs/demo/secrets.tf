resource "google_secret_manager_secret" "app" {
  for_each  = toset(["jwt-secret", "gemini-api-key", "db-password"])
  secret_id = each.value
  replication {
    auto {} # Google picks where to store replicas
  }
  depends_on = [google_project_service.apis]
}

# Only the DB password gets its value from Terraform (it already knows it).
resource "google_secret_manager_secret_version" "db_password" {
  secret      = google_secret_manager_secret.app["db-password"].id
  secret_data = random_password.db.result
}