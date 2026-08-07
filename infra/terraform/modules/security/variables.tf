variable "name_prefix" {
  type        = string
  description = "Prefix for resource names."
}

variable "vpc_id" {
  type        = string
  description = "VPC the security groups belong to."
}

variable "allowed_dashboard_cidr" {
  type        = string
  description = "Operator CIDR allowed to reach the scheduler API on 8080."
}
