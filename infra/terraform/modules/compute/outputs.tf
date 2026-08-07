output "scheduler_public_ip" {
  value = aws_eip.scheduler.public_ip
}

output "scheduler_private_ip" {
  value = aws_instance.scheduler.private_ip
}

output "scheduler_instance_id" {
  value = aws_instance.scheduler.id
}

output "worker_private_ips" {
  value = aws_instance.worker[*].private_ip
}

output "worker_instance_ids" {
  value = aws_instance.worker[*].id
}
