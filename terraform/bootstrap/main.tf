terraform {
  required_version = ">= 1.10"
  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 7.0"
    }
  }
}
variable "project_id" {
  type = string
}

variable "region" {
  type    = string
  default = "us-central1"
}

provider "google" {
  project = var.project_id
  region  = var.region
}

resource "google_storage_bucket" "tfstate" {
  name     = "${var.project_id}-tfstate"
  location = upper(var.region)

  # 1. keep every old version of the state file, so a bad apply can be undone
  versioning {
    enabled = true
  }

  # 2. permissions only via IAM, no per-file ACLs
  uniform_bucket_level_access = true

  # 3. can never be made public, even by mistake
  public_access_prevention = "enforced"

  # 4. terraform refuses to delete this bucket, even on "terraform destroy"
  lifecycle {
    prevent_destroy = true
  }
}
output "state_bucket" {
  value = google_storage_bucket.tfstate.name
}