## ADDED Requirements

### Requirement: Synchronized priorities
The app SHALL show full read-only company content from ADMIN Web publications and persist private notes through the existing company-notices API. Personal priorities SHALL support create, edit, delete and reorder up to ten items with backend persistence. Ownership SHALL come from the authenticated identity. Unsent drafts SHALL persist locally by server and user; old local snapshots SHALL remain available for explicit import.

#### Scenario: Restore saved personal planning
- **WHEN** a user saves and synchronizes a personal list, then signs in again
- **THEN** the same server items, IDs and order are returned

#### Scenario: Concurrent editing
- **WHEN** the server revision differs from an open editor or pending local draft
- **THEN** refresh SHALL preserve the draft base and indicate conflict; replacement requires explicit confirmation, and failures SHALL retain input

#### Scenario: Private company notes
- **WHEN** a user saves or clears a note
- **THEN** the full original stays unchanged and another user cannot read the note
