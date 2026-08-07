output "vpc_id" {
  value = aws_vpc.this.id
}

output "public_subnet_ids" {
  description = "Ordered: index 0 is the scheduler subnet, index 1 the worker subnet."
  value       = aws_subnet.public[*].id
}
