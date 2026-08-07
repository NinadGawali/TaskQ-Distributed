variable "name_prefix" {
  type        = string
  description = "Prefix for resource names."
}

variable "scheduler_subnet_id" {
  type        = string
  description = "Subnet for the scheduler instance."
}

variable "worker_subnet_id" {
  type        = string
  description = "Subnet for the worker instances."
}

variable "scheduler_security_group_id" {
  type        = string
  description = "Security group for the scheduler."
}

variable "worker_security_group_id" {
  type        = string
  description = "Security group for the workers."
}

variable "scheduler_instance_profile_name" {
  type        = string
  description = "IAM instance profile granting the scheduler SSM + ECR read."
}

variable "worker_instance_profile_name" {
  type        = string
  description = "IAM instance profile granting workers SSM + ECR read."
}

variable "registry_url" {
  type        = string
  description = "ECR registry host, without a trailing slash."
}

variable "image_tag" {
  type        = string
  description = "Tag pulled for the scheduler/worker service images."
}

variable "scheduler_instance_type" {
  type = string
}

variable "worker_instance_type" {
  type = string
}

variable "worker_count" {
  type = number
}

variable "worker_max_concurrency" {
  type        = number
  description = "Concurrent executions per worker."
}

variable "root_volume_size_gb" {
  type = number
}

variable "db_name" {
  type = string
}

variable "db_username" {
  type = string
}

variable "db_password" {
  type      = string
  sensitive = true
}

variable "default_strategy" {
  type        = string
  description = "Default scheduling strategy when a job does not specify one."
  default     = "LEAST_LOADED"
}

variable "cors_allowed_origins" {
  type        = string
  description = "Comma-separated origins allowed to call the scheduler API from a browser."
}
