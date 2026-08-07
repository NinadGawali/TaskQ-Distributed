/**
 * Scheduler and worker instances.
 *
 * Ordering falls out of Terraform's implicit dependency graph: the worker user-data template
 * interpolates aws_instance.scheduler.private_ip, so the scheduler is necessarily created
 * first and no explicit depends_on is needed (docs/08-aws-terraform.md).
 */

# Looked up rather than hardcoded, so the config stays valid across regions and picks up the
# current AL2023 release instead of drifting onto an unpatched AMI.
#
# The AWS-recommended source for this is the public SSM parameter
# /aws/service/ami-amazon-linux-latest/al2023-ami-kernel-6.1-x86_64, but reading it requires
# ssm:GetParameter, which a deploy principal scoped to EC2/VPC/IAM/ECR typically lacks. This
# describe-images lookup needs only ec2:DescribeImages — a permission any principal that can
# launch instances already has — so the config works without widening IAM.
#
# Trade-off: most_recent means a newly published AL2023 AMI shows up as an instance
# replacement in a later plan. That is visible in the plan before it happens; pin ami_id
# explicitly if you need immutable instances across releases.
data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]

  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-kernel-6.1-x86_64"]
  }

  filter {
    name   = "architecture"
    values = ["x86_64"]
  }

  filter {
    name   = "state"
    values = ["available"]
  }
}

locals {
  common_bootstrap = file("${path.module}/templates/common-bootstrap.sh.tftpl")

  scheduler_image = "${var.registry_url}/taskq/scheduler-service:${var.image_tag}"
  worker_image    = "${var.registry_url}/taskq/worker-service:${var.image_tag}"

  scheduler_user_data = templatefile("${path.module}/templates/scheduler-user-data.sh.tftpl", {
    common_bootstrap     = local.common_bootstrap
    scheduler_image      = local.scheduler_image
    db_name              = var.db_name
    db_username          = var.db_username
    db_password          = var.db_password
    default_strategy     = var.default_strategy
    cors_allowed_origins = var.cors_allowed_origins
  })
}

resource "aws_instance" "scheduler" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = var.scheduler_instance_type
  subnet_id              = var.scheduler_subnet_id
  vpc_security_group_ids = [var.scheduler_security_group_id]
  iam_instance_profile   = var.scheduler_instance_profile_name
  user_data              = local.scheduler_user_data

  # Re-provision when the bootstrap changes; user_data alone would only apply on replacement.
  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required" # IMDSv2 only
  }

  root_block_device {
    volume_size = var.root_volume_size_gb
    volume_type = "gp3"
    encrypted   = true
  }

  tags = { Name = "${var.name_prefix}-scheduler" }
}

# Stable address for workers and the operator across scheduler replacement.
resource "aws_eip" "scheduler" {
  instance = aws_instance.scheduler.id
  domain   = "vpc"

  tags = { Name = "${var.name_prefix}-scheduler-eip" }
}

resource "aws_instance" "worker" {
  count = var.worker_count

  ami                    = data.aws_ami.al2023.id
  instance_type          = var.worker_instance_type
  subnet_id              = var.worker_subnet_id
  vpc_security_group_ids = [var.worker_security_group_id]
  iam_instance_profile   = var.worker_instance_profile_name

  user_data = templatefile("${path.module}/templates/worker-user-data.sh.tftpl", {
    common_bootstrap = local.common_bootstrap
    worker_image     = local.worker_image
    # Private IP, not the Elastic IP: worker->scheduler traffic stays inside the VPC instead
    # of hairpinning out through the internet gateway.
    scheduler_private_ip   = aws_instance.scheduler.private_ip
    worker_max_concurrency = var.worker_max_concurrency
    registry_prefix        = "${var.registry_url}/"
  })

  user_data_replace_on_change = true

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
    # The worker CONTAINER must reach IMDS to get instance-role credentials for its ECR
    # pulls, and traffic from a container crosses the docker bridge - one extra hop. The
    # default limit of 1 silently blocks that, so the SDK finds no credentials.
    http_put_response_hop_limit = 2
  }

  root_block_device {
    volume_size = var.root_volume_size_gb
    volume_type = "gp3"
    encrypted   = true
  }

  tags = { Name = "${var.name_prefix}-worker-${count.index + 1}" }
}
