/**
 * One private repository per image: the two services plus the ten job images.
 *
 * Repository names deliberately mirror the local image names (`taskq/sleep-simulator`), so the
 * only difference between running locally and on AWS is the registry host prefix — which the
 * worker applies via taskq.worker.docker.registry-prefix rather than every job payload having
 * to name a registry (see docs/09-docker-jobs.md).
 */

locals {
  service_repositories = [
    "taskq/scheduler-service",
    "taskq/worker-service",
  ]

  job_repositories = [
    "taskq/sleep-simulator",
    "taskq/image-resizer",
    "taskq/pdf-generator",
    "taskq/csv-processor",
    "taskq/prime-calculator",
    "taskq/compression-util",
    "taskq/json-validator",
    "taskq/matrix-multiplier",
    "taskq/report-generator",
    "taskq/log-analyzer",
  ]

  repositories = toset(concat(local.service_repositories, local.job_repositories))
}

resource "aws_ecr_repository" "this" {
  for_each = local.repositories

  name = each.value

  # Without this, `terraform destroy` fails on any repository that still holds images —
  # turning teardown into a manual console chore and undermining the reproducibility goal.
  force_delete = true

  image_scanning_configuration {
    scan_on_push = true
  }

  tags = { Name = each.value }
}

# Job images are rebuilt and re-pushed often; without expiry the registry accumulates every
# historical layer and quietly costs money.
resource "aws_ecr_lifecycle_policy" "expire_untagged" {
  for_each = aws_ecr_repository.this

  repository = each.value.name

  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Expire untagged images after 7 days"
      selection = {
        tagStatus   = "untagged"
        countType   = "sinceImagePushed"
        countUnit   = "days"
        countNumber = 7
      }
      action = { type = "expire" }
    }]
  })
}
