CREATE TABLE business_activity_participants (
 record_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 PRIMARY KEY (record_id, user_id),
 CONSTRAINT fk_activity_participant_record FOREIGN KEY (record_id) REFERENCES business_records(id) ON DELETE CASCADE,
 CONSTRAINT fk_activity_participant_user FOREIGN KEY (user_id) REFERENCES users(id)
);
CREATE INDEX idx_activity_participant_user ON business_activity_participants(user_id, record_id);
