ALTER TABLE response_plans DROP COLUMN planned_date;

CREATE TABLE planned_work_items (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    plan_id BIGINT NOT NULL REFERENCES response_plans (id) ON DELETE RESTRICT,
    name VARCHAR(200) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    downtime_status VARCHAR(20) NOT NULL,
    completed_at DATE,
    CONSTRAINT ck_work_dates CHECK (start_date <= end_date),
    CONSTRAINT ck_work_status CHECK (status IN ('TENTATIVE', 'CONFIRMED', 'POSTPONED', 'CANCELLED', 'COMPLETED')),
    CONSTRAINT ck_work_downtime CHECK (downtime_status IN ('UNCONFIRMED', 'YES', 'NO')),
    CONSTRAINT ck_work_completed_at CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL))
);

CREATE INDEX ix_planned_work_items_plan_id ON planned_work_items (plan_id);
