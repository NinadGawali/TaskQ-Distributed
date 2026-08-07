/**
 * Root module. Composition only — every module receives its inputs explicitly rather than
 * looking anything up itself, so the dependency direction is visible here in one place:
 *
 *   network -> security -> iam/ecr -> compute
 */

locals {
  name_prefix = "${var.project_name}-${var.environment}"
}

module "network" {
  source = "./modules/network"

  name_prefix         = local.name_prefix
  vpc_cidr            = var.vpc_cidr
  public_subnet_cidrs = var.public_subnet_cidrs
}

module "security" {
  source = "./modules/security"

  name_prefix            = local.name_prefix
  vpc_id                 = module.network.vpc_id
  allowed_dashboard_cidr = var.allowed_dashboard_cidr
}

module "iam" {
  source = "./modules/iam"

  name_prefix = local.name_prefix
}

module "ecr" {
  source = "./modules/ecr"
}

module "compute" {
  source = "./modules/compute"

  name_prefix = local.name_prefix

  # Index 0 is the scheduler AZ, index 1 the worker AZ.
  scheduler_subnet_id = module.network.public_subnet_ids[0]
  worker_subnet_id    = module.network.public_subnet_ids[1]

  scheduler_security_group_id = module.security.scheduler_security_group_id
  worker_security_group_id    = module.security.worker_security_group_id

  scheduler_instance_profile_name = module.iam.scheduler_instance_profile_name
  worker_instance_profile_name    = module.iam.worker_instance_profile_name

  registry_url = module.ecr.registry_url
  image_tag    = var.image_tag

  scheduler_instance_type = var.scheduler_instance_type
  worker_instance_type    = var.worker_instance_type
  worker_count            = var.worker_count
  worker_max_concurrency  = var.worker_max_concurrency
  root_volume_size_gb     = var.root_volume_size_gb

  db_name     = var.db_name
  db_username = var.db_username
  db_password = var.db_password

  # The dashboard runs locally against this deployment, so localhost is the origin that needs
  # to be allowed. Add a hosted origin here if the frontend is ever deployed.
  cors_allowed_origins = "http://localhost:3000"
}
