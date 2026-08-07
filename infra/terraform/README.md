# TaskQ — AWS Infrastructure

Provisions the full platform: VPC, 2 public subnets, security groups, IAM roles, 12 ECR
repositories, 1 scheduler EC2 (+ Elastic IP, + containerised PostgreSQL) and N worker EC2
instances that self-register with the scheduler on boot.

Architecture and rationale: [`docs/08-aws-terraform.md`](../../docs/08-aws-terraform.md).

## Cost

Roughly **$0.09/hour** in `ap-south-1` — 1× t3.medium + 2× t3.small + gp3 volumes — about
**$65/month** if left running. An Elastic IP is free while attached to a running instance and
billed when idle, so always `destroy` rather than just stopping instances.

## Prerequisites

- Terraform ≥ 1.6, AWS CLI v2, Docker
- AWS credentials with permission to create VPC/EC2/IAM/ECR resources

## Deploy

```bash
cd infra/terraform
cp environments/dev/terraform.tfvars.example environments/dev/terraform.tfvars
# Edit it: set allowed_dashboard_cidr to "$(curl -s https://checkip.amazonaws.com)/32"
# and choose a db_password.

terraform init
terraform plan  -var-file=environments/dev/terraform.tfvars
terraform apply -var-file=environments/dev/terraform.tfvars
```

Then push the images — the repositories only exist after `apply`:

```bash
cd ../..
./scripts/push-images.sh "$(terraform -chdir=infra/terraform output -raw ecr_registry_url)"
```

Instances retry their pulls every 15s, so they converge on their own about a minute after the
push. No second `apply` is needed.

```bash
terraform -chdir=infra/terraform output scheduler_api_url
```

Point the dashboard at it:

```bash
cd taskq-frontend
echo "NEXT_PUBLIC_TASKQ_API_BASE=http://<scheduler-ip>:8080" > .env.local
npm run dev
```

## Verify

```bash
curl "$(terraform -chdir=infra/terraform output -raw scheduler_api_url)/api/v1/workers"
```

Both workers should appear as `ONLINE` within ~2 minutes of the image push. If they don't, get
a shell (no SSH key needed):

```bash
terraform -chdir=infra/terraform output ssm_session_commands
# then, on the box:
sudo docker logs taskq-worker
sudo cat /var/log/cloud-init-output.log
```

## Tear down

```bash
terraform destroy -var-file=environments/dev/terraform.tfvars
```

ECR repositories are created with `force_delete = true`, so destroy succeeds even with images
stored — no manual console cleanup.

## Design notes

- **ECR, not DockerHub.** The images live in the same AWS account and instances authenticate
  with their IAM role, so no registry password ever appears in user-data. The original spec
  named DockerHub; this is the deliberate deviation.
- **The ECR credential helper is not optional.** ECR authorization tokens expire after 12
  hours; a one-off `docker login` in user-data would leave workers unable to pull job images
  after half a day. `amazon-ecr-credential-helper` re-authenticates from the instance role on
  every pull.
- **Workers announce their own private IP.** `TASKQ_WORKER_HOST` defaults to `localhost`, and
  the scheduler dispatches to whatever the worker reports — so user-data reads the real private
  IP from IMDSv2 first. Left at the default, every dispatch would target the scheduler itself.
- **No SSH.** Access is via SSM Session Manager; port 22 is closed and there is no key pair.
- **Plain `docker run`, not compose.** The compose plugin isn't in the AL2023 repositories, and
  the scheduler only needs two containers.
- **Local state.** Fine for one operator. An S3 + DynamoDB backend is the V2 step;
  `*.tfstate` is gitignored.

## Known limitations (deliberate, V1)

- PostgreSQL runs as a container on the scheduler instance. Losing that instance loses job
  history. RDS is the V2 move and needs no application change — only `TASKQ_DB_URL`.
- `db_password` is passed through user-data, which is readable by anyone holding
  `ec2:DescribeInstanceAttribute`. AWS Secrets Manager is the V2 fix.
- Single scheduler: a control-plane single point of failure. See
  [`docs/12-future-extensibility.md`](../../docs/12-future-extensibility.md) for leader election.
- The dashboard runs locally against the deployment; it is not itself deployed.
