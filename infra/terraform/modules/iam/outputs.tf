output "scheduler_instance_profile_name" {
  value = aws_iam_instance_profile.this["scheduler"].name
}

output "worker_instance_profile_name" {
  value = aws_iam_instance_profile.this["worker"].name
}
