# ADR-NOTIF-1 — Notification dot badges and privacy

**Status:** Accepted. The owner-approved decision of 2026-12-08 supersedes
the earlier dots-only/no-texts restriction. The original 2026-11-25 decision,
implemented in v0.4.89 with recycling/dark-theme/a11y follow-ups in v0.4.90,
is recorded in [#200](https://github.com/vladon/vesnalauncher/issues/200):
"listener, dots, no texts".

**Gates:** [ENG-106](../engineering/BACKLOG.md#eng-106-backuprestore-policy)
family precedent — a listener-class privacy surface is recorded as an ADR
(the [ADR-BACKUP-1](0002-backup-and-privacy.md) pattern).

## Decision

- Vesna runs a `NotificationListenerService`
  ([VesnaNotificationListener](../../app/src/main/java/dev/vladon/vesna/launcher/notifications/VesnaNotificationListener.kt))
  for badges on drawer, dock, and workspace tiles. It excludes Vesna's own
  notifications and notifications from other Android profiles; a personal
  notification does not imply a work badge for a same-name package.
- Badges are **disabled by default**. After enabling them, presence dots are
  the default; numeric counts and dynamic colors require choosing those styles.
  The default dot uses the design system's error token (#BA1A1A light /
  #FFB4AB dark) at the artwork's top-end corner.
- Notification images and popup title/text previews each require their own
  separate explicit opt-in switch, both off by default. A system
  notification-access grant alone does not opt the user into content.
- Notification content and images are read only for the separately enabled
  options, retained only in memory, and cleared or redacted on disable,
  opt-out, disconnection, or profile invalidation. Notification content is
  never persisted or transmitted.
- Accessible labels remain presence-only unless numeric style is chosen;
  the decorative dot's state is announced by TalkBack.

## Known limits

- The listener operates within its Android profile. Work-profile badges are
  not inferred from personal-profile notifications for the same package.
