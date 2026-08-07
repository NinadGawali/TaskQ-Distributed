provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = "taskq"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}
