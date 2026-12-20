CREATE TABLE crm_fulfillment (
 order_id BIGINT NOT NULL REFERENCES crm_orders(id),
 stage VARCHAR(12) NOT NULL,
 actor VARCHAR(255) NOT NULL,
 happened TIMESTAMP NOT NULL,
 detail VARCHAR(100) NOT NULL,
 reference VARCHAR(100) NOT NULL,
 address VARCHAR(300) NOT NULL,
 phone VARCHAR(11) NOT NULL,
 memo VARCHAR(300) NOT NULL,
 discount BIGINT NOT NULL,
 deduction BIGINT NOT NULL,
 units INT NOT NULL,
 reversed BIGINT NOT NULL DEFAULT 0,
 reversed_on DATE,
 PRIMARY KEY(order_id,stage)
);
CREATE TABLE crm_draws (
 service_id BIGINT NOT NULL REFERENCES crm_services(id),
 round_no INT NOT NULL,
 outcome VARCHAR(10) NOT NULL,
 actor_id BIGINT NOT NULL,
 PRIMARY KEY(service_id,round_no)
);