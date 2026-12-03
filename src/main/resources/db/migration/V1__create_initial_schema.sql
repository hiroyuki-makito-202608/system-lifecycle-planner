CREATE TABLE systems (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(200) NOT NULL UNIQUE,
    alert_lead_months INTEGER NOT NULL DEFAULT 12,
    CONSTRAINT ck_systems_alert_lead_months_nonnegative
        CHECK (alert_lead_months >= 0)
);

CREATE TABLE lifecycle_api_cache (
    product_slug VARCHAR(200) PRIMARY KEY,
    response_body JSONB NOT NULL,
    fetched_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE components (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    system_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    product_slug VARCHAR(200),
    release_cycle VARCHAR(100),
    installed_version VARCHAR(100),
    manual_deadline DATE,
    manual_source VARCHAR(500),
    manual_checked_at DATE,
    CONSTRAINT fk_components_system
        FOREIGN KEY (system_id) REFERENCES systems (id) ON DELETE RESTRICT,
    CONSTRAINT fk_components_lifecycle_product
        FOREIGN KEY (product_slug) REFERENCES lifecycle_api_cache (product_slug) ON DELETE RESTRICT,
    CONSTRAINT uq_components_system_id_id UNIQUE (system_id, id),
    CONSTRAINT uq_components_system_name UNIQUE (system_id, name),
    CONSTRAINT ck_components_product_cycle_pair
        CHECK ((product_slug IS NULL) = (release_cycle IS NULL))
);

CREATE TABLE component_dependencies (
    system_id BIGINT NOT NULL,
    component_id BIGINT NOT NULL,
    depends_on_component_id BIGINT NOT NULL,
    CONSTRAINT pk_component_dependencies
        PRIMARY KEY (component_id, depends_on_component_id),
    CONSTRAINT fk_component_dependencies_source
        FOREIGN KEY (system_id, component_id)
        REFERENCES components (system_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_component_dependencies_target
        FOREIGN KEY (system_id, depends_on_component_id)
        REFERENCES components (system_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_component_dependencies_not_self
        CHECK (component_id <> depends_on_component_id)
);

CREATE TABLE system_dependencies (
    system_id BIGINT NOT NULL,
    depends_on_system_id BIGINT NOT NULL,
    CONSTRAINT pk_system_dependencies
        PRIMARY KEY (system_id, depends_on_system_id),
    CONSTRAINT fk_system_dependencies_source
        FOREIGN KEY (system_id) REFERENCES systems (id) ON DELETE RESTRICT,
    CONSTRAINT fk_system_dependencies_target
        FOREIGN KEY (depends_on_system_id) REFERENCES systems (id) ON DELETE RESTRICT,
    CONSTRAINT ck_system_dependencies_not_self
        CHECK (system_id <> depends_on_system_id)
);

CREATE TABLE response_plans (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    component_id BIGINT NOT NULL UNIQUE,
    planned_date DATE,
    CONSTRAINT fk_response_plans_component
        FOREIGN KEY (component_id) REFERENCES components (id) ON DELETE RESTRICT
);

CREATE TABLE plan_check_items (
    plan_id BIGINT NOT NULL,
    item_code VARCHAR(40) NOT NULL,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_plan_check_items PRIMARY KEY (plan_id, item_code),
    CONSTRAINT fk_plan_check_items_plan
        FOREIGN KEY (plan_id) REFERENCES response_plans (id) ON DELETE RESTRICT,
    CONSTRAINT ck_plan_check_items_item_code
        CHECK (item_code IN ('OPERATIONAL_TEST', 'RELEASE_PREPARATION', 'RELEASE_DECISION', 'RELEASE'))
);

CREATE INDEX ix_components_system_id ON components (system_id);
CREATE INDEX ix_component_dependencies_depends_on ON component_dependencies (depends_on_component_id);
CREATE INDEX ix_system_dependencies_depends_on ON system_dependencies (depends_on_system_id);
