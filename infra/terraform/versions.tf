terraform {
  required_version = ">= 1.6.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.60"
    }
  }

  # State is local for this project. An S3 backend with DynamoDB locking is the V2 step once
  # more than one person runs apply — see infra/terraform/README.md. *.tfstate is gitignored.
}
