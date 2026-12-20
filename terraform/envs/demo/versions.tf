terraform {
  required_version = ">= 1.10"
  required_providers {
    google = { source = "hashicorp/google", version = "~> 7.0" }
    random = { source = "hashicorp/random", version = "~> 3.6" }
  }
  backend "gcs" {
    bucket = "secure-hybrid-rag-tfstate"
    prefix = "envs/demo"
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}