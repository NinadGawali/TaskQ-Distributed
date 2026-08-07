output "scheduler_public_ip" {
  description = "Elastic IP of the scheduler."
  value       = module.compute.scheduler_public_ip
}

output "scheduler_api_url" {
  description = "Point NEXT_PUBLIC_TASKQ_API_BASE at this to run the dashboard against AWS."
  value       = "http://${module.compute.scheduler_public_ip}:8080"
}

output "swagger_url" {
  value = "http://${module.compute.scheduler_public_ip}:8080/swagger-ui.html"
}

output "worker_private_ips" {
  description = "Workers have no public IPs by design; reach them via SSM."
  value       = module.compute.worker_private_ips
}

output "ecr_registry_url" {
  description = "Pass to scripts/push-images.sh as the push target."
  value       = module.ecr.registry_url
}

output "ecr_repository_names" {
  value = module.ecr.repository_names
}

output "ssm_session_commands" {
  description = "Shell access without SSH or a key pair."
  value = {
    scheduler = "aws ssm start-session --target ${module.compute.scheduler_instance_id} --region ${var.aws_region}"
    workers = [
      for id in module.compute.worker_instance_ids :
      "aws ssm start-session --target ${id} --region ${var.aws_region}"
    ]
  }
}

output "next_steps" {
  description = "Images must be pushed before the instances can converge."
  value       = "1) ./scripts/push-images.sh ${module.ecr.registry_url}  2) wait ~2min for instances to pull  3) open the scheduler_api_url"
}
