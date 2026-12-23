ALTER TABLE crm_contracts ADD COLUMN signed_on DATE;
CREATE TABLE crm_cashback_allocations (
    source_order BIGINT NOT NULL REFERENCES crm_orders(id),
    target_order BIGINT NOT NULL REFERENCES crm_orders(id),
    cents BIGINT NOT NULL CHECK (cents > 0),
    PRIMARY KEY (target_order, source_order),
    CHECK (source_order <> target_order)
);
