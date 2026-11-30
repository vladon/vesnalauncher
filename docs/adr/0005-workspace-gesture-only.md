# ADR-0003 — Workspace gesture-only desktop (pills removal)

**Status:** Accepted (2026-11-27 loop session; the decision delegated to
the implementer by [#228](https://github.com/vladon/vesnalauncher/issues/228)
acceptance: «Document the decision (ADR or a note in the design docs)»)

## Context

The workspace renders two persistent bottom pills: the **Home options**
button (⋯) and the **Open app drawer** button (3×3 grid). Nova's clean
desktop shows only pins and the dock; the same capabilities are reachable
by gesture: the drawer opens with an upward swipe from any page, and the
Home options menu opens with a long-press on empty workspace area
(`HomeActivity.onEmptyAreaLongClick`). Removing the pills removes only the
visible entry points, not any capability.

[#228](https://github.com/vladon/vesnalauncher/issues/228) asks for a
decision between keeping the pills and going gesture-only, with the
decision documented.

## Decision

The workspace goes **gesture-only** (Nova-style), per the standing
full-copy Nova-parity direction:

- The persistent bottom pills (**Home options**, **Open app drawer**) are
  removed from the workspace bottom bar.
- The page navigation controls (Previous / page indicator / Next) stay:
  they are page-management affordances, not the pills in scope.
- The drawer still opens with an upward swipe from any page (#170), and
  the Home options menu still opens with a long-press on empty workspace
  area — both gesture routes keep working unchanged.
- The workspace root node gains custom accessibility actions («Open app
  drawer», «Home options») so TalkBack users keep equivalent, discoverable
  routes (the #228 a11y requirement).
- A one-time hint (a snackbar on the first Home entry after the upgrade)
  compensates the lost discoverability: «Swipe up for apps · Long-press
  for options».

## Consequences

- The desktop shows only pins, the dock and the page controls.
- The TalkBack users reach the drawer and the Home options through the
  workspace's custom accessibility actions.
- The pills do not return; the #228 acceptance's «keep both gesture
  routes working» is satisfied by the preserved swipe-up and long-press
  routes.
- The Home options menu itself (wallpaper, pages, settings) stays
  reachable through the long-press and the accessibility actions.

## Essential gestures follow-up (CAND-202, 2026-11-30)

Approved after the pills removal: the essential-gestures settings.
Implemented in v0.4.124-v0.4.125:

- **The swipe-up is an assignable gesture** (R-GESTURE-112.1): one owner
  per gesture stream, routed through the binding dispatcher regardless of
  the swipe start zone. The preset binding opens the drawer, so the
  gesture-only desktop behavior is unchanged until the user rebinds.
- **The drawer-open gesture is a separate setting** (R-GESTURE-100.6):
  «Список приложений» ▸ «Открывать свайпом вверх» (default on). Turning
  it off frees the swipe-up for its gesture-assignment binding; the
  drawer stays reachable through the search pill (R-GESTURE-112.4).
- **The Home-button binding** (R-GESTURE-100.5): default none = plain
  HOME. When bound with the Nova-style scope «Только на главной
  странице», the first press of the Home button returns to the main home
  page (paging-aware: the main page is the one pinned as main, not merely
  the first), and a press on the main page runs the bound action through
  the single gesture-action dispatcher (R-GESTURE-112.2).

All routes verified on-device (emulator + Pixel 9a, v0.4.124-v0.4.125).

