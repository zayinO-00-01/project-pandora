# Local demo

## Purpose
Provide a reproducible local API and ADMIN Web service with an Android APK.

## Requirements
### Requirement: Single local service
Windows startup SHALL build Web/backend, serve one configurable port, report missing tools/port conflicts and retain data. Android build SHALL use a complete supported JDK and export a local APK.
#### Scenario: Start
- **WHEN** tools are available and startup runs
- **THEN** Web and /api/v1/health are reachable and LAN addresses are printed

### Requirement: Safe database upgrades
Fresh databases SHALL run the canonical Flyway migration chain. Supported databases with canonical history SHALL keep their applied migration records. The local compatibility tool MAY remap only the recognized legacy V3–V5 history under an exclusive lock, after backup and rehearsal on a copy. The conversion SHALL preserve existing business rows. Unknown scripts, checksums or history SHALL stop the upgrade.
#### Scenario: Concurrent original writes
- **WHEN** original data changes during rehearsal
- **THEN** the tool SHALL stop without applying the staged upgrade to the original database

### Requirement: Demonstration guide
A short guide SHALL cover ADMIN account configuration, Android logs/dispatch/feedback, upward read approval/revocation, local network setup and explicit manual phone checks.
#### Scenario: New teammate
- **WHEN** a teammate clones and starts locally
- **THEN** their own backend/database is used rather than the original developer's computer
