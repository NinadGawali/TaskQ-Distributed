variable "name_prefix" {
  type        = string
  description = "Prefix for resource names, e.g. taskq-dev."
}

variable "vpc_cidr" {
  type        = string
  description = "CIDR block for the VPC."
}

variable "public_subnet_cidrs" {
  type        = list(string)
  description = "One CIDR per AZ."
}
