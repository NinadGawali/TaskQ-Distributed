# AWS Architecture & Terraform Design

See the deployment diagram in [01-high-level-design.md](./01-high-level-design.md#deployment-architecture) for the visual layout this provisions.

> **Implementation notes.** This document was written before the services existed. Four things
> changed once it met the real code — all reflected in `infra/terraform/`:
>
> 1. **Images live in Amazon ECR, not DockerHub.** The `taskq/` DockerHub namespace is unclaimed
>    (`count: 0`, every image 404s), and ECR keeps images in the same AWS account with IAM-based
>    auth, so no registry password ever reaches an instance. The spec named DockerHub; this is a
>    deliberate deviation.
> 2. **The ECR credential helper is mandatory.** ECR authorization tokens expire after 12 hours,
>    so a one-off `docker login` in user-data would leave workers unable to pull job images after
>    half a day. `amazon-ecr-credential-helper` re-authenticates from the instance role on every
>    pull.
> 3. **Env var names.** The snippet below originally used `SCHEDULER_URL` /
>    `WORKER_MAX_CONCURRENCY`. The worker actually reads `TASKQ_SCHEDULER_URL` /
>    `TASKQ_WORKER_MAX_CONCURRENCY`; the old names would have silently fallen back to defaults.
> 4. **`TASKQ_WORKER_HOST` must be the instance's own private IP.** It defaults to `localhost`,
>    and the scheduler dispatches to whatever the worker reports at registration — so left
>    unset, every worker would tell the scheduler to call *itself*. User-data reads the real
>    private IP from IMDSv2.
>
> Operational runbook: [`infra/terraform/README.md`](../infra/terraform/README.md).

## Resource Inventory

| Resource | Count | Purpose |
|---|---|---|
| VPC | 1 | `10.0.0.0/16`, isolated network for the whole platform |
| Public Subnets | 2 | `10.0.1.0/24` (scheduler + AZ-a), `10.0.2.0/24` (workers + AZ-b) — spread across AZs for realism, even though V1 has no cross-AZ failover logic |
| Internet Gateway | 1 | Egress for `docker pull` from DockerHub and inbound access to the dashboard/API |
| Route Table | 1 (public) | `0.0.0.0/0 -> igw` |
| Security Group: `scheduler-sg` | 1 | Inbound 8080 (API/dashboard) from operator IP/CIDR var; inbound 8080 from `worker-sg` (workers call back); inbound 5432 from `worker-sg` is **not** opened — workers never touch Postgres directly |
| Security Group: `worker-sg` | 1 | Inbound 8081 from `scheduler-sg` only; egress 443/80 unrestricted (DockerHub, scheduler callbacks) |
| EC2: `taskq-scheduler` | 1 | `t3.medium`, runs Scheduler Spring Boot app + PostgreSQL (Docker container) |
| EC2: `taskq-worker` | 2 (`count = var.worker_count`) | `t3.small`, runs Worker Spring Boot app + Docker Engine |
| Elastic IP | 1 | Attached to the scheduler instance — workers and the frontend get a stable address across scheduler instance replacement |
| IAM Role + Instance Profile | 2 (scheduler, worker) | Least-privilege: CloudWatch Logs write, SSM Session Manager (no inbound SSH needed), nothing else in V1 |
| Key Pair (optional) | 1 | Fallback SSH access; SSM preferred |

## Module Structure

```
infra/terraform/
├── main.tf                 # module composition, provider config
├── variables.tf             # region, instance types, worker_count, allowed_ssh_cidr, ami_id
├── outputs.tf                # scheduler_public_ip, worker_private_ips, dashboard_url
├── providers.tf
├── versions.tf
├── modules/
│   ├── network/              # VPC, subnets, IGW, route tables
│   │   ├── main.tf
│   │   ├── variables.tf
│   │   └── outputs.tf
│   ├── security/              # security groups
│   ├── iam/                    # roles, instance profiles, policies
│   └── compute/                 # EC2 instances (scheduler + worker), EIP
│       ├── main.tf
│       ├── variables.tf
│       ├── outputs.tf
│       └── templates/
│           ├── scheduler-user-data.sh.tpl
│           └── worker-user-data.sh.tpl
└── environments/
    └── dev/
        └── terraform.tfvars   # worker_count=2, instance_type=t3.small, region=ap-south-1, ...
```

Splitting into `network`/`security`/`iam`/`compute` modules (rather than one flat `main.tf`) mirrors the project's own layering principle applied to infrastructure: each module has one concern, is independently testable (`terraform plan` per module), and the `compute` module explicitly takes `subnet_id`/`security_group_id` as inputs rather than looking them up itself — no hidden coupling.

## Key Variables

```hcl
variable "aws_region"          { type = string  default = "ap-south-1" }
variable "worker_count"        { type = number  default = 2 }
variable "scheduler_instance_type" { type = string default = "t3.medium" }
variable "worker_instance_type"    { type = string default = "t3.small" }
variable "allowed_dashboard_cidr" { type = string  description = "operator IP/CIDR allowed to hit :8080" }
variable "docker_compose_version" { type = string default = "2.27.0" }
```

## Outputs

```hcl
output "scheduler_public_ip"   { value = aws_eip.scheduler.public_ip }
output "scheduler_dashboard_url" { value = "http://${aws_eip.scheduler.public_ip}:8080" }
output "worker_private_ips"     { value = aws_instance.worker[*].private_ip }
```

## Worker Self-Registration (No Separate Coordinator)

The spec forbids a separate coordinator service — workers must register directly with the Scheduler. Terraform wires this via EC2 **user-data**, not by hand-configuring anything post-boot:

```bash
# worker-user-data.sh.tftpl (rendered by Terraform via templatefile())
#!/bin/bash
set -euxo pipefail
dnf install -y docker amazon-ecr-credential-helper
systemctl enable --now docker
echo '{ "credsStore": "ecr-login" }' > /root/.docker/config.json   # survives 12h token expiry

# The scheduler dispatches to whatever address the worker reports at registration, so the
# worker must announce its real private IP — the "localhost" default would point the
# scheduler back at itself.
IMDS_TOKEN="$(curl -sf -X PUT 'http://169.254.169.254/latest/api/token' \
  -H 'X-aws-ec2-metadata-token-ttl-seconds: 300')"
PRIVATE_IP="$(curl -sf -H "X-aws-ec2-metadata-token: $IMDS_TOKEN" \
  'http://169.254.169.254/latest/meta-data/local-ipv4')"

docker run -d --name taskq-worker --restart unless-stopped \
  -e TASKQ_SCHEDULER_URL="http://${scheduler_private_ip}:8080" \
  -e TASKQ_WORKER_HOST="$PRIVATE_IP" \
  -e TASKQ_WORKER_MAX_CONCURRENCY="4" \
  -e TASKQ_DOCKER_REGISTRY_PREFIX="${registry_prefix}" \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -p 8081:8081 \
  "${worker_image}"
```

`TASKQ_DOCKER_REGISTRY_PREFIX` lets job payloads keep naming portable images
(`taskq/sleep-simulator`) while the worker resolves them against ECR at runtime — job
definitions stay identical between local Docker Compose and AWS.

The worker container's own `ApplicationReadyEvent` handler (see [Worker Registration Flow](./05-sequence-flows.md#1-worker-registration-flow)) performs the actual `POST /api/v1/workers/register` call — Terraform's only job is to get the process running with the right `SCHEDULER_URL`, pointed at the scheduler's **private** IP (intra-VPC traffic, no need to route through the public Elastic IP or the internet).

The scheduler's user-data is analogous but starts the Postgres + scheduler containers via `docker compose`, seeded from a template rendered with DB credentials pulled from a Terraform variable (marked `sensitive = true`; for anything beyond a learning deployment this should move to AWS Secrets Manager — noted as a V2 improvement, not implemented in V1 to keep the constraint list honest).

## Dependency Ordering

```mermaid
graph LR
    Network --> Security --> IAM --> Compute
    Compute -->|scheduler created first| SchedulerEC2
    SchedulerEC2 -->|private_ip output feeds worker template| WorkerEC2
```

Terraform's implicit dependency graph (via resource references, e.g. `aws_instance.worker` user-data referencing `aws_instance.scheduler.private_ip`) guarantees the scheduler instance is created — and its private IP known — before worker user-data is rendered, without manual `depends_on` ordering hacks beyond what the reference already implies.

## Reproducibility

```bash
cd infra/terraform
terraform init
terraform plan -var-file=environments/dev/terraform.tfvars
terraform apply -var-file=environments/dev/terraform.tfvars
```

A full teardown (`terraform destroy`) and re-`apply` must produce a working cluster with zero manual steps — workers register themselves, the scheduler starts with an empty (but schema-migrated, via Flyway/Liquibase) database. This reproducibility requirement is why registration is push-based (worker → scheduler on boot) rather than requiring the operator to manually add worker IPs to scheduler config after the fact.
