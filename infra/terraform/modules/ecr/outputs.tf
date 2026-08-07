output "registry_url" {
  description = "Registry host, e.g. 123456789012.dkr.ecr.ap-south-1.amazonaws.com. Repository names are appended to this."
  value       = split("/", values(aws_ecr_repository.this)[0].repository_url)[0]
}

output "repository_urls" {
  description = "Map of repository name -> full URL."
  value       = { for name, repo in aws_ecr_repository.this : name => repo.repository_url }
}

output "repository_names" {
  value = keys(aws_ecr_repository.this)
}
