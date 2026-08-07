# TaskQ Documentation

This is the complete architecture package for TaskQ, produced **before** any implementation, per the project's design-first mandate. Read in this order:

1. [00-overview.md](./00-overview.md) — what TaskQ is, functional & non-functional requirements, constraints, tech stack
2. [01-high-level-design.md](./01-high-level-design.md) — system context, component diagrams, deployment architecture, end-to-end request flow
3. [02-low-level-design.md](./02-low-level-design.md) — module/package structure, class design, design patterns and why each is used, layering rules
4. [03-database-design.md](./03-database-design.md) — ER diagram, table-by-table rationale, index rationale, FK/referential integrity
5. [04-api-contracts.md](./04-api-contracts.md) — full REST contracts for both the Scheduler and Worker services
6. [05-sequence-flows.md](./05-sequence-flows.md) — registration, heartbeat, scheduling/execution, retry, failure recovery, cancellation
7. [06-scheduling-algorithms.md](./06-scheduling-algorithms.md) — the four Strategy-pattern scheduling algorithms in detail
8. [07-queue-design.md](./07-queue-design.md) — the `JobQueue` abstraction, `BlockingQueue` impl, and the exact Kafka migration path
9. [08-aws-terraform.md](./08-aws-terraform.md) — AWS resource inventory, Terraform module structure, worker self-registration
10. [09-docker-jobs.md](./09-docker-jobs.md) — the 10 Dockerized job specs and the shared execution contract
11. [10-frontend-design.md](./10-frontend-design.md) — dashboard pages, components, data-fetching pattern
12. [11-testing-strategy.md](./11-testing-strategy.md) — test layers, tools, and explicit failure-path coverage
13. [12-future-extensibility.md](./12-future-extensibility.md) — exactly what changes (and what doesn't) for each planned V2+ swap

## Status

**Design and implementation both complete.** These documents were written first, before any
code, and have since been corrected wherever the implementation proved them wrong — those
corrections are called out inline rather than quietly edited away. Notable examples:

- [08-aws-terraform.md](./08-aws-terraform.md) — ECR replaced DockerHub, plus three user-data
  corrections (env var names, the worker's own private IP, ECR token expiry)
- [07-queue-design.md](./07-queue-design.md) — the after-commit publishing invariant, added
  after a race dropped jobs in production
- [04-api-contracts.md](./04-api-contracts.md) — log storage/chunking and the best-effort
  nature of inferred log levels

Everything described here is built, tested and deployed. See the
[root README](../README.md) for a quick start, the load-testing scripts, and the list of bugs
the tests and the live deployment actually caught.
