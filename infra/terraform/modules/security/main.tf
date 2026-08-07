/**
 * Two security groups that reference each other rather than CIDR ranges, so the trust
 * boundary is "the scheduler may call workers" and "workers may call the scheduler back" —
 * not "anything in 10.0.0.0/16". PostgreSQL (5432) is deliberately absent from every rule:
 * workers have no database access by design (docs/01-high-level-design.md).
 */

resource "aws_security_group" "scheduler" {
  name        = "${var.name_prefix}-scheduler-sg"
  description = "TaskQ scheduler: control plane API"
  vpc_id      = var.vpc_id

  tags = { Name = "${var.name_prefix}-scheduler-sg" }

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_security_group" "worker" {
  name        = "${var.name_prefix}-worker-sg"
  description = "TaskQ worker: container execution"
  vpc_id      = var.vpc_id

  tags = { Name = "${var.name_prefix}-worker-sg" }

  lifecycle {
    create_before_destroy = true
  }
}

# --- Scheduler ingress ------------------------------------------------------------------

# The operator's browser/CLI reaching the dashboard and API.
resource "aws_vpc_security_group_ingress_rule" "scheduler_api_from_operator" {
  security_group_id = aws_security_group.scheduler.id
  description       = "Scheduler API/dashboard from the operator"
  cidr_ipv4         = var.allowed_dashboard_cidr
  from_port         = 8080
  to_port           = 8080
  ip_protocol       = "tcp"
}

# Workers registering, heartbeating, and posting execution callbacks.
resource "aws_vpc_security_group_ingress_rule" "scheduler_api_from_workers" {
  security_group_id            = aws_security_group.scheduler.id
  description                  = "Registration, heartbeats and execution callbacks from workers"
  referenced_security_group_id = aws_security_group.worker.id
  from_port                    = 8080
  to_port                      = 8080
  ip_protocol                  = "tcp"
}

# --- Worker ingress ---------------------------------------------------------------------

# Job dispatch and cancellation. Only the scheduler may ever call a worker.
resource "aws_vpc_security_group_ingress_rule" "worker_execute_from_scheduler" {
  security_group_id            = aws_security_group.worker.id
  description                  = "Job dispatch/cancel from the scheduler only"
  referenced_security_group_id = aws_security_group.scheduler.id
  from_port                    = 8081
  to_port                      = 8081
  ip_protocol                  = "tcp"
}

# --- Egress -----------------------------------------------------------------------------

# Both roles need outbound HTTPS for ECR, SSM and package installs. Kept open rather than
# pinned to prefix lists to avoid breaking image pulls when AWS rotates endpoint ranges.
resource "aws_vpc_security_group_egress_rule" "scheduler_all" {
  security_group_id = aws_security_group.scheduler.id
  description       = "ECR, SSM, package repositories"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

resource "aws_vpc_security_group_egress_rule" "worker_all" {
  security_group_id = aws_security_group.worker.id
  description       = "ECR, SSM, package repositories, scheduler callbacks"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}
