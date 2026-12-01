# TLS Test: fixes after first device test

## Context
The redesigned app (commits c7e8d6e, 2fd32a0 on master) was sideloaded on the
user's Android 13 tablet and "looks good". The user is now listing minor
issues to fix. The previous redesign plan is recorded in
`docs/ui-redesign-plan.md`.

## Issues

### 1. Rerun a single test, and per-endpoint actions on the details screen

The details screen becomes the single place for per-endpoint actions;
long-press on the main list is removed.
- **`TestRunner.runOne(String id)`**
  (`app/src/main/java/network/stronghold/tlstest/TestRunner.java`): same
  pattern as `runAll()`, but only for that endpoint:
  - sets `running = true`, clears that entry's status and result, and marks
    it RUNNING
  - probes it on the existing executor, then posts the status and result
  - captures `environmentReport` if `lastEnvironment` is null, so Share works
    after a single run
  - clears `running`
- Refactor the per-endpoint body of `runAll()` into a helper that both
  methods use.
- **Details screen** (`ResultActivity`) gets an action-bar menu in a new
  `res/menu/result.xml`:
  - **↻ Run again**, `showAsAction="always"`, with a new refresh icon
    (`res/drawable/ic_action_rerun.xml`, Material "refresh" shape, tinted
    like `ic_action_run`).
  - **✎ Edit**, `ifRoom`, with a new pencil icon
    (`res/drawable/ic_action_edit.xml`); it opens the editor screen (issue 2).
  - **Delete**, in the overflow menu (`never`); it confirms, deletes, then
    `finish()`es back to the list.
  - All three are disabled while `runner.isRunning()` (call
    `invalidateOptionsMenu()` in `onChanged()`), and hidden if the endpoint no
    longer exists.
- **Shared helpers:** move `confirmDelete` and `checkNotRunning` out of
  `MainActivity` into a new `EndpointDialogs` class (static helpers taking the
  `Activity` and `TestRunner`). `confirmDelete` takes an `onDeleted`
  callback, so the details screen can close. (`showEditDialog` is replaced by
  the editor screen, issue 2.)
- **Main list:** remove `setOnItemLongClickListener` and `showEntryMenu` from
  `MainActivity`. Tapping a row still opens the details screen.
- New strings: `action_rerun` ("Run again"), `action_edit` ("Edit").
- README "Using the app": per-endpoint actions (run again, edit, delete) live
  on the details screen; there's no long-press.

### 2. Full-screen editor instead of the add/edit popup
- **New `EditEndpointActivity`** (manifest entry, parent = `MainActivity`).
  It's opened by **+** on the main screen (no extra) and by ✎ on the details
  screen (extra = endpoint id).
  - Title: "Add endpoint" or "Edit endpoint".
  - Action bar: ← Up = cancel; **Save** as a text action
    (`showAsAction="always|withText"`, new `res/menu/edit.xml`).
- **Layout** (`res/layout/activity_edit_endpoint.xml`, in a `ScrollView`):
  - "Address" label, then a full-width `EditText` (`textUri`, single line).
  - A help line under it: "host, host:port, or https:// URL (path ignored)".
  - "Expected result" label, then a `RadioGroup` with two options, each with
    a one-line explanation below it:
    - "Connects": "the device should trust this certificate"
    - "Rejected": "the device should refuse this certificate"
  - The current `dialog_endpoint.xml` contents are the starting point; delete
    that file.
- **Behaviour:**
  - New entries default to "Connects".
  - When adding, focus the address field and show the keyboard
    (`SOFT_INPUT_STATE_VISIBLE` via `android:windowSoftInputMode`).
  - Save validates with `Address.parse`; an error is shown via
    `EditText.setError` and the screen stays open. Then
    `EndpointDialogs.checkNotRunning`, then `runner.add` or `runner.update`,
    then `finish()`.
  - Back or Up with unsaved changes asks "Discard changes?"
    (Discard / Keep editing). Without changes it just closes.
  - If the endpoint being edited no longer exists, show a toast and
    `finish()`.
  - Field contents survive rotation (EditText and RadioGroup save their own
    state; only load initial values when `savedInstanceState == null`).
- `MainActivity`: **+** opens `EditEndpointActivity` (with the existing
  not-running check); remove `showEditDialog`.
- Strings: `address_label`, `address_help`, `expect_connect` / `expect_reject`
  shortened to "Connects" / "Rejected" plus `expect_connect_help` /
  `expect_reject_help`, `discard_changes`, `discard`, `keep_editing`.
  - `ResultActivity` shows the expectation using the short labels.

### 3. Reorder by dragging a handle on each row
This is a deliberate exception to "no third-party dependencies": the user
chose drag handles, which need AndroidX `RecyclerView` + `ItemTouchHelper`.
- **Dependency** (needs the network, which the user will enable in manual
  mode):
  - Look up the latest stable `androidx.recyclerview:recyclerview` in Google
    Maven's `maven-metadata.xml`.
  - Add it to `app/build.gradle.kts` `dependencies { implementation(...) }`.
  - Add `android.useAndroidX=true` to `gradle.properties`.
  - Build once online to fill the Gradle cache; offline builds work again
    after that.
  - Note the APK size change, and which transitive libraries come with it
    (`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`).
  - Confirm that supported versions are unchanged: the built APK still says
    `minSdkVersion 29` (`aapt2 dump badging`), and no library declares a
    higher minSdk (the manifest merger would fail the build if one did).
- **Main list:**
  - `activity_main.xml`: `ListView` -> `RecyclerView` with a
    `LinearLayoutManager` and a divider (`DividerItemDecoration`). Keep the
    empty view, toggling its visibility manually.
  - `MainActivity.EntryAdapter` -> `RecyclerView.Adapter` with a
    ViewHolder. Row tap opens the details screen, as before.
  - Use stable ids (`setHasStableIds`, id from `Endpoint.id` hash) so
    updates don't flicker.
- **Row:** `item_endpoint.xml` gets a ≡ drag handle `ImageView` at the end
  (new `res/drawable/ic_drag_handle.xml`, Material "drag_handle" shape,
  48dp touch target, content description "Reorder").
- **Drag behaviour:**
  - `ItemTouchHelper` with `isLongPressDragEnabled() = false`. Touching the
    handle (`ACTION_DOWN`) calls `startDrag`. Up/down drag only; no swipe.
  - `onMove` swaps entries in the adapter's list for live feedback. On drop
    (`clearView`), call a new `TestRunner.move(fromIndex, toIndex)`, which
    reorders `endpoints`, saves and notifies. Statuses and results are keyed
    by id, so they follow the entry.
  - The handles are hidden and drag is disabled while a run is in progress
    (`runner.isRunning()`), consistent with editing.
- **Accessibility:** dragging doesn't work with TalkBack, so each row also
  gets "Move up" / "Move down" custom accessibility actions
  (`View.setAccessibilityDelegate` /
  `AccessibilityNodeInfo.AccessibilityAction`). These call
  `TestRunner.move`.
- **Docs:**
  - `CLAUDE.md`: the design decision becomes "framework only, except
    `androidx.recyclerview` for drag-to-reorder"; update the code map.
  - README: describe dragging ≡ to reorder.

### 4. Text labels on action-bar icons
- `res/menu/main.xml`: System info gets `showAsAction="ifRoom|withText"`
  (Run all already has `always|withText`).
- `res/menu/result.xml` (new in issue 1): Run again `always|withText`, Edit
  `ifRoom|withText`.
- Android shows the label when there's room (always on the tablet); on
  narrow phones it may show only the icon, whose name appears on
  long-press.

## Verification
- `./gradlew --offline --no-daemon assembleRelease lintDebug`; lint shows only
  `OldTargetApi`.
- User sideloads `app/build/outputs/apk/release/app-release.apk` and checks
  each fix. For issue 1:
  - ↻ shows a spinner, then updates the verdict and report, and the main list
    row too.
  - ↻, Edit and Delete are disabled during Run all.
  - Edit saves and resets the status.
  - Delete confirms and returns to the list.
  - Long-press does nothing.
  - Share works after only a single rerun.
- For issue 2:
  - **+** opens the editor with the keyboard up.
  - An invalid address shows an error and stays on the screen.
  - Save adds or updates and returns.
  - Back with changes asks to discard.
  - Rotation keeps the typed text.
- For issue 3:
  - Dragging ≡ moves a row, and the order persists after restarting the app.
  - A row's status and result move with it.
  - The handles are hidden during a run.
  - Tapping a row still opens details.
  - Scrolling the list by swiping a row (not the handle) still works.
- For issue 4: on the tablet the top bar shows "System info" next to ⓘ, and
  the details screen shows "Run again" and "Edit" labels.
- Build order: issues 1, 2 and 4 first (offline). Then add the dependency with the
  network on, build once online, then build offline again to confirm the
  cache is complete.
- Commit to master after the user confirms on the tablet.
- Update `CLAUDE.md`'s code map for `EndpointDialogs` and
  `EditEndpointActivity`.

## Implementation notes (deviations from the plan above)
- The keyboard opens automatically in the editor when editing as well as when
  adding (`stateVisible` on the activity).
- The editor's address field has no placeholder hint; the help line under
  it explains the accepted forms (lint flagged the hint plus label).
- `androidx.recyclerview:recyclerview:1.4.0`, the latest stable version on
  2026-12-01. The APK still declares `minSdkVersion 29`.
- APK size went from 2.2 MB to 5.7 MB. The old APK already contained the
  Kotlin stdlib (about 2 MB; AGP 9 adds it even to Java-only apps).
  RecyclerView adds AndroidX core, lifecycle and coroutines. R8 minification
  is off.
- After a drop, `TestRunner.move` is posted rather than called inside
  `ItemTouchHelper.clearView`, so the list refresh doesn't happen during
  RecyclerView's own callback.
