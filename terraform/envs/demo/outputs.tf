output "image_repository" {
  description = "Prefix for docker tag/push"
  value       = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.app.repository_id}"
}

output "runtime_service_account" {
  value = google_service_account.runtime.email
}

output "deployer_service_account" {
  value = google_service_account.deployer.email
}

output "db_connection_name" {
  description = "Cloud SQL instance connection name (project:region:instance) for the app"
  value       = google_sql_database_instance.main.connection_name
}
