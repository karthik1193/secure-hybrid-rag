variable "app_image" {
  type        = string
  description = "Full image URL with tag, e.g. .../app:<git-sha>"
}

resource "google_cloud_run_v2_service" "app" {
  name                = "secure-hybrid-rag"
  location            = var.region
  deletion_protection = false
  ingress             = "INGRESS_TRAFFIC_ALL"

  template {
    service_account = google_service_account.runtime.email

    scaling {
      min_instance_count = 0
      max_instance_count = 2
    }

    containers {
      image = var.app_image
      resources {
        limits = { cpu = "1", memory = "1Gi" }
        # Extra CPU while the container starts (JVM + Spring + Flyway), then back to 1 vCPU. Shortens cold starts.
        startup_cpu_boost = true
      }

      env {
        name  = "SPRING_PROFILES_ACTIVE"
        value = "gcp"
      }
      env {
        name = "DB_PASSWORD"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.app["db-password"].secret_id
            version = "latest"
          }
        }
      }
      env {
        name = "RAG_JWT_SECRET"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.app["jwt-secret"].secret_id
            version = "latest"
          }
        }
      }
      env {
        name = "GEMINI_API_KEY"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.app["gemini-api-key"].secret_id
            version = "latest"
          }
        }
      }

      startup_probe {
        http_get { path = "/actuator/health" }
        initial_delay_seconds = 10
        period_seconds        = 5
        failure_threshold     = 24
      }
    }
  }

  lifecycle {
    ignore_changes = [
      template[0].containers[0].image,
      client,
      client_version,
      traffic, # canary rollouts (deploy.yml) split traffic between revisions; Terraform must not reset it
    ]
  }
  depends_on = [
    google_secret_manager_secret_iam_member.runtime_reads,
    google_project_iam_member.runtime_sql_client,
  ]
}

# Who may CALL the service over HTTPS. The app itself enforces JWTs on /api/**.
resource "google_cloud_run_v2_service_iam_member" "public" {
  name     = google_cloud_run_v2_service.app.name
  location = var.region
  role     = "roles/run.invoker"
  member   = "allUsers"
}

output "service_url" {
  value = google_cloud_run_v2_service.app.uri
}