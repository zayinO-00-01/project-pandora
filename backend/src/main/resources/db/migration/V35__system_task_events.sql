ALTER TABLE task_events DROP FOREIGN KEY fk_task_events_actor;
ALTER TABLE task_events MODIFY COLUMN actor_id BIGINT NULL;
ALTER TABLE task_events ADD CONSTRAINT fk_task_events_actor FOREIGN KEY (actor_id) REFERENCES users (id);
