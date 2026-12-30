# Group defaults for personal settings (2026-12-30)

**Proposed** (coordinator's pick, following spec §6: a value that is absent takes the group's default).

A Group Admin may set one default per personal setting for the whole group. The order a person's setting is read in is: a Group Admin lock, then the person's own choice, then the group's default, then the standard value. A person's own choice always wins, and setting or clearing a default never changes anything already chosen.

Only settings marked `groupDefault: true` in `contracts/settings.yaml` take one; the clock style is the first. Defaults are stored in the new table `setting_defaults`, additive. They are listed and changed at `/v1/groups/{groupId}/settings/defaults`, Group Admin only, and each change is recorded in the audit log. A person's own reading of a setting shows `source: group` when the group's default is what applies.
