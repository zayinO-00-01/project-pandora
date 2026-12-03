## ADDED Requirements

### Requirement: Private task notes and temporary review access
Each authenticated business viewer with normal access to an approved, nondeleted task SHALL read and write only their own private note, up to 2000 characters. A blank save SHALL clear it. Notes SHALL persist across sessions and client failures SHALL retain unsent input under the original server/user/task identity. Temporary access as an application reviewer SHALL NOT grant note access.

A task's current valid reviewer SHALL read its single-task detail while their review is pending. Approval, rejection, cancellation and organization changes SHALL revoke temporary access when no independent permission remains, without expanding normal task lists or log access.

#### Scenario: Temporary reviewer opens the task
- **WHEN** a reviewer has access only to decide the pending application
- **THEN** the task can be read during the review but private notes remain inaccessible

### Requirement: Reliable notification and session handling
View-request notifications SHALL preserve a separate referenceId and open the organization application; old messages without an ID SHALL open the application list. Task notifications SHALL continue using taskId. Failed read/mark-all actions SHALL retain unread state and show a retry action; stale account responses SHALL NOT update the new session.

Web company-notice reads and writes SHALL bind results and loading/error state to their originating session/request. Out-of-order lists and expired authorization responses SHALL NOT replace a newer form or log out a newly authenticated user. Saving a private note SHALL prevent switching away and losing its input.

#### Scenario: Mark read fails
- **WHEN** the server does not confirm a mark-read request
- **THEN** the unread state is retained and the user can retry
