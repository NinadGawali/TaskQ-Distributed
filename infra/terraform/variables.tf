variable "aws_region" {
  type        = string
  description = "Region to deploy into."
  default     = "ap-south-1"
}

variable "environment" {
  type        = string
  description = "Environment name, used in resource names and tags."
  default     = "dev"
}

variable "project_name" {
  type        = string
  description = "Prefix for every resource name."
  default     = "taskq"
}

variable "vpc_cidr" {
  type        = string
  description = "CIDR block for the VPC."
  default     = "10.0.0.0/16"
}

variable "public_subnet_cidrs" {
  type        = list(string)
  description = "One CIDR per AZ. Index 0 hosts the scheduler, index 1 hosts the workers."
  default     = ["10.0.1.0/24", "10.0.2.0/24"]

  validation {
    condition     = length(var.public_subnet_cidrs) == 2
    error_message = "Exactly two subnet CIDRs are required (scheduler AZ and worker AZ)."
  }
}

variable "allowed_dashboard_cidr" {
  type        = string
  description = <<-EOT
    Your public IP in CIDR form (e.g. "203.0.113.4/32") — the only source allowed to reach the
    Scheduler API/dashboard on 8080 from the internet. Deliberately has no default: defaulting
    this to 0.0.0.0/0 would silently publish the control plane to the world.
  EOT

  validation {
    condition     = can(cidrnetmask(var.allowed_dashboard_cidr))
    error_message = "allowed_dashboard_cidr must be valid CIDR notation, e.g. 203.0.113.4/32."
  }
}

variable "scheduler_instance_type" {
  type        = string
  description = "Instance type for the scheduler (also runs PostgreSQL)."
  default     = "t3.medium"
}

variable "worker_instance_type" {
  type        = string
  description = "Instance type for each worker."
  default     = "t3.small"
}

variable "worker_count" {
  type        = number
  description = "Number of worker instances."
  default     = 2

  validation {
    condition     = var.worker_count >= 1 && var.worker_count <= 10
    error_message = "worker_count must be between 1 and 10."
  }
}

variable "worker_max_concurrency" {
  type        = number
  description = "Concurrent container executions per worker (sizes its ExecutorService)."
  default     = 4
}

variable "db_name" {
  type        = string
  description = "PostgreSQL database name."
  default     = "taskq"
}

variable "db_username" {
  type        = string
  description = "PostgreSQL username."
  default     = "taskq"
}

variable "db_password" {
  type        = string
  description = <<-EOT
    PostgreSQL password. Passed to the scheduler instance via user-data, which is readable by
    anyone with ec2:DescribeInstanceAttribute on the account — acceptable for this learning
    deployment, but the V2 move is AWS Secrets Manager. See docs/08-aws-terraform.md.
  EOT
  sensitive   = true
}

variable "image_tag" {
  type        = string
  description = "Tag pulled for the scheduler/worker service images."
  default     = "latest"
}

variable "root_volume_size_gb" {
  type        = number
  description = "Root EBS volume size. Workers need headroom for pulled job images."
  default     = 20
}
