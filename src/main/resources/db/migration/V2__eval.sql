-- Ejecuciones de evaluación. Como mucho una queda en queued o running.
CREATE TABLE eval_runs (
    run_id       uuid PRIMARY KEY,
    label        text NOT NULL,
    dataset      text NOT NULL,
    status       text NOT NULL CHECK (status IN ('queued', 'running', 'done', 'failed')),
    params       jsonb NOT NULL,
    config       jsonb NOT NULL,
    progress     jsonb NOT NULL DEFAULT '{"done":0,"total":0}',
    summary      jsonb,
    report       jsonb,
    error        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    started_at   timestamptz,
    finished_at  timestamptz
);
CREATE INDEX eval_runs_created_idx ON eval_runs (created_at DESC);
CREATE UNIQUE INDEX eval_runs_one_active ON eval_runs ((true)) WHERE status IN ('queued', 'running');
