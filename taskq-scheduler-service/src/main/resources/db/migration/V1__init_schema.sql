-- TaskQ initial schema. Mirrors docs/03-database-design.md exactly — see that document
-- for the rationale behind every table and index.

CREATE TABLE workers (
    id                  UUID PRIMARY KEY,
    name                VARCHAR(255) NOT NULL,
    host                VARCHAR(255) NOT NULL,
    port                INT NOT NULL,
    status              VARCHAR(20) NOT NULL,
    max_concurrency     INT NOT NULL,
    current_load        INT NOT NULL DEFAULT 0,
    registered_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_heartbeat_at   TIMESTAMPTZ,
    version             VARCHAR(50),
    CONSTRAINT uq_workers_host_port UNIQUE (host, port)
);

CREATE INDEX idx_workers_status ON workers (status);

CREATE TABLE jobs (
    id                      UUID PRIMARY KEY,
    name                    VARCHAR(255) NOT NULL,
    description             TEXT,
    docker_image            VARCHAR(255) NOT NULL,
    docker_tag              VARCHAR(100) NOT NULL,
    payload                 JSONB,
    priority                INT NOT NULL DEFAULT 0,
    scheduling_strategy     VARCHAR(30),
    max_retries             INT NOT NULL DEFAULT 0,
    retry_policy_type       VARCHAR(30) NOT NULL DEFAULT 'NONE',
    retry_initial_delay_ms  BIGINT NOT NULL DEFAULT 0,
    retry_max_delay_ms      BIGINT NOT NULL DEFAULT 0,
    status                  VARCHAR(20) NOT NULL,
    assigned_worker_id      UUID REFERENCES workers (id) ON DELETE SET NULL,
    correlation_id          VARCHAR(100) NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at              TIMESTAMPTZ,
    completed_at            TIMESTAMPTZ,
    last_exit_code          INT,
    execution_duration_ms   BIGINT,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_jobs_status ON jobs (status);
CREATE INDEX idx_jobs_status_priority_created ON jobs (status, priority DESC, created_at);
CREATE INDEX idx_jobs_correlation_id ON jobs (correlation_id);
CREATE INDEX idx_jobs_assigned_worker ON jobs (assigned_worker_id);

CREATE TABLE job_executions (
    id                  UUID PRIMARY KEY,
    job_id              UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    worker_id           UUID REFERENCES workers (id) ON DELETE RESTRICT,
    attempt_number      INT NOT NULL,
    execution_id        VARCHAR(100) NOT NULL,
    status              VARCHAR(20) NOT NULL,
    container_id        VARCHAR(100),
    exit_code           INT,
    dispatched_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at          TIMESTAMPTZ,
    completed_at        TIMESTAMPTZ,
    duration_ms         BIGINT,
    failure_reason      TEXT,
    CONSTRAINT uq_job_executions_execution_id UNIQUE (execution_id)
);

CREATE INDEX idx_job_executions_job_id ON job_executions (job_id);
CREATE INDEX idx_job_executions_status ON job_executions (status);
CREATE INDEX idx_job_executions_worker_id ON job_executions (worker_id);

CREATE TABLE job_history (
    id                  BIGSERIAL PRIMARY KEY,
    job_id              UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    previous_status     VARCHAR(20),
    new_status          VARCHAR(20) NOT NULL,
    reason              TEXT,
    occurred_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_job_history_job_id_occurred_at ON job_history (job_id, occurred_at);

CREATE TABLE worker_heartbeats (
    id                  BIGSERIAL PRIMARY KEY,
    worker_id           UUID NOT NULL REFERENCES workers (id) ON DELETE CASCADE,
    received_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    current_load        INT NOT NULL,
    running_containers  INT NOT NULL,
    status_at_beat      VARCHAR(20) NOT NULL
);

CREATE INDEX idx_worker_heartbeats_worker_id_received_at ON worker_heartbeats (worker_id, received_at DESC);

CREATE TABLE worker_metrics (
    id                    BIGSERIAL PRIMARY KEY,
    worker_id             UUID NOT NULL REFERENCES workers (id) ON DELETE CASCADE,
    cpu_usage_pct         NUMERIC(5, 2) NOT NULL,
    memory_usage_pct      NUMERIC(5, 2) NOT NULL,
    disk_usage_pct        NUMERIC(5, 2) NOT NULL,
    running_containers    INT NOT NULL,
    available_capacity    INT NOT NULL,
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_worker_metrics_worker_id_recorded_at ON worker_metrics (worker_id, recorded_at DESC);

CREATE TABLE execution_logs (
    id                  BIGSERIAL PRIMARY KEY,
    job_execution_id    UUID NOT NULL REFERENCES job_executions (id) ON DELETE CASCADE,
    log_chunk           TEXT NOT NULL,
    log_level           VARCHAR(10) NOT NULL DEFAULT 'INFO',
    logged_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_execution_logs_execution_id_logged_at ON execution_logs (job_execution_id, logged_at);

CREATE TABLE retry_history (
    id                      BIGSERIAL PRIMARY KEY,
    job_id                  UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    previous_execution_id   UUID REFERENCES job_executions (id) ON DELETE SET NULL,
    attempt_number          INT NOT NULL,
    failure_reason          TEXT,
    backoff_delay_ms        BIGINT NOT NULL,
    retried_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_retry_history_job_id ON retry_history (job_id);
