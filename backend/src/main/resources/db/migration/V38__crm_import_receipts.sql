CREATE TABLE crm_import_receipts (
  actor_id BIGINT NOT NULL,
  fingerprint CHAR(64) NOT NULL,
  PRIMARY KEY (actor_id, fingerprint),
  FOREIGN KEY (actor_id) REFERENCES users(id)
);
