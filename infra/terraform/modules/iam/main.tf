/**
 * One role per plane, each least-privilege:
 *   - SSM core, so operators get a shell via Session Manager with no inbound SSH port and no
 *     key pair to distribute.
 *   - ECR read-only, so instances pull images using the instance role. This is the reason no
 *     registry password ever appears in user-data.
 *
 * The two roles are separate even though their policies are currently identical: they are
 * different trust boundaries, and the worker is the one that will diverge first (it is the
 * only plane that executes untrusted container workloads).
 */

data "aws_iam_policy_document" "ec2_assume_role" {
  statement {
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

locals {
  roles = {
    scheduler = "${var.name_prefix}-scheduler"
    worker    = "${var.name_prefix}-worker"
  }

  managed_policies = [
    "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore",
    "arn:aws:iam::aws:policy/AmazonEC2ContainerRegistryReadOnly",
  ]

  # Cartesian product of roles x policies, so adding either side needs no new resource block.
  role_policy_attachments = {
    for pair in setproduct(keys(local.roles), local.managed_policies) :
    "${pair[0]}:${basename(pair[1])}" => {
      role       = pair[0]
      policy_arn = pair[1]
    }
  }
}

resource "aws_iam_role" "this" {
  for_each = local.roles

  name               = "${each.value}-role"
  assume_role_policy = data.aws_iam_policy_document.ec2_assume_role.json

  tags = { Name = "${each.value}-role" }
}

resource "aws_iam_role_policy_attachment" "this" {
  for_each = local.role_policy_attachments

  role       = aws_iam_role.this[each.value.role].name
  policy_arn = each.value.policy_arn
}

resource "aws_iam_instance_profile" "this" {
  for_each = local.roles

  name = "${each.value}-profile"
  role = aws_iam_role.this[each.key].name
}
