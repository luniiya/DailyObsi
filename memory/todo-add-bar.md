---
name: todo-add-bar
description: The Nextcloud Todo tab's floating frosted add-task bar, and how back/tab changes leave its field.
type: decision
---

# Nextcloud Todo add-task bar

*(as of 2026-10-26)* The "Add a task" control on the Todo tab is the full-width pill, always expanded (never a collapsed + bubble). It floats over the task list, above the section bottom bar, and the list scrolls behind it. The pill's backdrop is frosted glass: only the thin strip behind the pill is recorded into a `GraphicsLayer`, blurred with `BlurEffect` on API 31+, and clipped to the pill shape; older versions fall back to the translucent fill. The fill stays slightly translucent so rows remain visible underneath.

Pressing back while the add field is focused leaves the field (clears focus / hides the keyboard), including on Android 13+ where the IME swallows the back press first. Switching tabs also clears the field's focus, so returning to the Todo tab does not land with the keyboard open.
