output "scheduler_security_group_id" {
  value = aws_security_group.scheduler.id
}

output "worker_security_group_id" {
  value = aws_security_group.worker.id
}
