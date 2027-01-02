<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./design/readme/hero-dark.svg">
    <img src="./design/readme/hero-light.svg" alt="Vesna Launcher" width="960">
  </picture>
</h1>

<p align="center"><strong>A fast, free, open-source Android home launcher</strong></p>

<p align="center">
  <a href="https://github.com/vladon/vesnalauncher/releases/latest"><strong>Get the signed APK</strong></a><br>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522dev.vladon.vesna.launcher%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Fvladon%252Fvesnalauncher%2522%252C%2522author%2522%253A%2522vladon%2522%252C%2522name%2522%253A%2522Vesna%2520Launcher%2522%257D"><img src="./design/readme/badge-obtainium.png" alt="Add Vesna Launcher to Obtainium" width="161"></a><br>
  <a href="#features">Features</a>
  · <a href="#design">Design</a>
  · <a href="#build">Build</a>
</p>

<p align="center"><sub>Android 8.0+ · English and Russian · MIT license</sub></p>

## Install

Download and install the signed APK from [GitHub Releases](https://github.com/vladon/vesnalauncher/releases/latest).
Open Vesna to try it without changing your default Home app. To make it
your default, choose **Vesna Launcher** in Android’s Home app settings.

On a fresh install, choose where the Home search bar goes, how the app
drawer scrolls and which shape to use for adaptive icons. **Open Home**
applies your choices. **Skip setup** or Back keeps the defaults. You can
also preview a Vesna layout or Nova backup. Confirming restores the layout
and applies your choices; cancelling returns to setup. These options remain
available in Settings. Updates don’t restart setup.

The Android package name is `dev.vladon.vesna.launcher`.

## Features

- **Home and dock.** Add, switch, and reorder Home pages. Move shortcuts and
  folders between pages. Keep favorites in the dock. Choose 2–8 icons per
  page and 1–5 dock pages. Swipe across the dock to change pages. Reducing
  either setting hides pins in those slots without deleting them. Vesna
  saves your layout locally and restores it after a restart. Turn **Show dock**
  off in Home screen settings to hide the dock; it keeps its pins and returns
  with them when you turn it back on. **Home screen orientation** follows the
  device by default or locks Home to portrait; apps launched from Home keep
  the device orientation.
  Removing the last app shortcut from a secondary page also removes that page
  if it has no other saved content. Empty pages you add manually stay until
  you remove them or populate and empty them this way.
- **App shortcuts.** With Vesna set as the default Home app, hold a Home icon
  and choose an action offered by the app to open it or add it to Home.
  Use **Edit name** to rename a Home pin without changing its drawer name.
- **Feed cards.** Open **Settings → Cards** to group apps and shortcuts
  under a name, or feature an app, shortcut, or widget. Vesna must be your
  default Home app to add widgets. Widgets stay in the Feed rather than
  occupying Home cells. Cards appear all day by default. Turn on **Daily
  schedule** to choose local weekdays and hours, including overnight ranges.
  Optional Wi-Fi and Bluetooth connection conditions further restrict when a
  card is visible; Vesna does not store network names or Bluetooth device
  identities. Scheduled cards can still be found by explicitly searching for
  the card name. Schedules still apply to pinned actions on an app’s search
  result, not to the app itself. You can always edit a hidden card in
  **Settings → Cards**.
- **App drawer and search.** Swipe up on Home to open the drawer by
  default. You can change the gesture in Settings. Search by name with or without accents,
  and find app names with one typo when the query has at least four characters.
  Substring matches appear before typo matches. Press Enter to open a single
  result. When a search matches nothing,
  optional **Search actions** can hand the query to the web, Maps, Play Store
  or YouTube on an explicit tap; nothing is sent while typing.
  When one app matches, use the gear on its card to pin apps and shortcuts
  to that result. Manage cards in **Settings → Cards**. For an offline unit
  conversion, try `10 km to mi`, `70F`, or `1/2 pounds in grams`. Tap the
  rounded answer to copy the full result. Search also recognizes web addresses
  (using HTTPS when no scheme is given) and UPS `1Z` tracking numbers locally.
  Tap the link to open the site or send the number to UPS. Turn off
  **Microresults** in Search settings to hide these results.
  **Frequently used apps** shows a suggestions row by default; turn it off in
  App drawer settings to hide the row without clearing local usage.
  **Frequently used shortcuts** shows successfully launched app shortcuts
  above that row. You can turn it off separately without erasing their history.
  **Search bar placement** puts drawer search at the top or bottom, or hides it
  without disabling Home search. Use the gear next to placement to change
  the bar’s colors, transparency, outline, shadow, and corner radius.
  Choose a logo and arrange optional actions for voice search, Assistant,
  Play Store, Google, weather, and the calendar. Weather starts a web search
  only when tapped. Vesna does not read your location for this action.
  **Drawer transition** controls how the drawer
  opens and closes: slide up, zoom, or fade.
  In **Horizontal scrolling**, choose the animation between pages separately.
  Turn on **Infinite scroll** to swipe directly between the last and first pages.
  In App drawer settings you can also pick a **Drawer background**:
  follow the theme, which is the default, Rose, or Sage. The fixed
  backgrounds are contrast-checked in both themes and change only the
  drawer; Home, the dock, and the global theme stay as they are.
  Enable **Automatically close drawer** in App drawer settings if you want
  Back to return to Home after launching an app.
  Enable **Remember position** to reopen the drawer at the same place
  after pressing Android Home, even if the drawer closed when you opened an
  app. This does not remember filtered searches.
  Enable **Show keyboard on open** to focus search and open the keyboard
  each time the drawer opens. It is off by default.
- **Icon sizes.** Choose the artwork size for Home, for the dock and for the
  app drawer separately in Vesna settings. New installs and Reset settings use
  110% (about 48 dp). The dock and drawer match Home by default;
  turn **Match Home icon size** off to pick its own size. Only the artwork
  changes: cells, labels and shortcuts stay where they are. Dock pins keep
  their order, and Home cells adjust so the dock stays below them.
- **Icon shape.** In Vesna settings, choose the shape of adaptive app icons:
  the system shape, which is the default, or a rounded square. It applies on
  Home, in the dock, in the app drawer and in folders. Other icons and work
  badges stay as they are.
- **Icon pack.** In Vesna settings, pick an installed icon pack instead of the
  system icons. Vesna discovers packs that follow the documented ADW format
  (verified with Arcticons) and applies their artwork on Home, in the dock, in
  the app drawer and in folders. Apps the pack does not cover keep their
  system artwork, work badges stay, and no icon-shape mask is applied on top
  of pack art. Selecting System restores the original artwork without
  uninstalling the pack.
- **Palette.** Vesna green is the default. Choose Ocean, Sunset, System,
  Local Wallpaper, or Custom colors independently of the Light, Dark, or
  System theme.
- **Drag and drop.** Drag apps from the drawer to the workspace or dock. Move
  pins between the workspace and dock. Drop an app on another in the workspace
  to create a folder. In the open folder, hold and drag a shortcut onto another
  to change its position. Drag outside the folder to place it in an empty Home
  cell, or use **Remove from folder** to let Vesna choose a cell on the same
  page. If only one shortcut remains, it takes the folder's place. While
  dragging a Home shortcut, a folder member, or a closed folder, pause at the
  edge to preview an existing neighboring page, then drop on an empty cell. A
  Home shortcut can also land on an app or folder there to create or extend a
  folder.
  While dragging an ordinary Home app shortcut, a shortcut out of a folder,
  or a closed folder, pause at the outer edge of the last page to preview a
  new one. Drop in an empty cell to keep the new page; canceling leaves the
  layout as it was. A moved folder keeps its name and shortcuts.
- **Add several apps to a folder.** Hold a closed Home folder, choose
  **Add apps**, check the apps you want, then tap **Add** once. Cancel or Back
  discards the selection. Unlock the Home layout to make changes.
- **Folder sorting.** Hold a closed Home folder and choose **Sort alphabetically**
  to save an order based on the shortcut names. Opening a folder never sorts it.
- **Folder navigation.** In **Folders → Scroll direction**, choose Horizontal
  (the default for new installations) or Vertical.
- **Remove a folder.** Hold a closed folder and choose **Ungroup folder** to
  put its shortcuts back on that page, or **Remove folder and shortcuts** to
  unpin them without uninstalling any apps. Use **Undo** while it's offered
  to bring the folder back to its original cell.
- **Widgets.** Choose **Add widget** on Home to browse and place widgets.
  If Vesna cannot verify a restored widget’s identity, you can add it again
  or remove it.
- **Layout files.** Export your layout to a file and preview it before
  restoring. The file includes cropped custom icons, but not original photos,
  widgets, or work-profile items. You can also import a Nova layout backup.
- **Reset settings.** Choose **Settings → Home screen → Reset settings** to
  restore launcher preferences and gesture defaults. Confirming can't be
  undone. Your pages, dock, pins, folders, widgets and hidden apps stay intact.
- **Notification badges.** With notification access, choose dots, numbers,
  or dynamic badges in Vesna settings.
- **Label typography.** A slider (80–130%) and a font choice (Inter Medium,
  Inter Regular, Nunito) for Home and dock labels; the drawer keeps its own
  appearance, and icons, cells and touch targets are unaffected.
- **Main page.** Use **Make this the main page** in Home options to choose
  which page opens on a launcher start or restart. Go to page… and
  Reorder… keep working.
- **Page looping and indicator.** Turn on **Loop pages** to wrap outward
  swipes across the first and last pages (supersedes the drawer edge on the
  first page while it is on). Pick the page indicator style: the counter,
  dots, or a line.
- **Wallpaper scrolling.** On moves the wallpaper with the pages; Off keeps it
  centered, and Reverse moves it in the opposite direction. Wallpaper providers
  may ignore scrolling offsets.
- **Home gestures.** Assign actions to the double-tap, the two-finger swipe
  up, the pinch in and out (the drawer, search, Settings, or none) in
  Settings › Gestures & input. A swipe down on an empty cell expands the
  notification shade by default; every gesture is reassignable and never
  fires mid-drag or over an open dialog.
- **Search bar on Home.** An optional persistent bar opens the drawer's
  app search with the keyboard focused; place it below or above the dock,
  or turn it off. For a movable search bar, open **Widgets**, expand
  **Vesna Launcher**, and choose the search widget. It uses the same search mode.
- **Home shortcuts.** Long-press an empty spot on Home, then open **Widgets**
  › **Vesna Launcher**. Hold **Vesna action**, **App screen**, or **Apps or folder**
  and drag it to a free cell. With a keyboard or screen reader, activate the
  shortcut instead to use the first free cell. Pick an action or an available
  app screen, or select apps in order and choose **Add** or **Create folder**.
  Back cancels without adding anything.
- **Session unlock.** When the Home layout is locked, the notice offers an
  **Unlock** action for the current session; **Automatically relock**
  (on by default) relocks after launching an app or turning the screen off.
- **Work profiles.** With the tab bar enabled, you can show work apps in
  their own tab or alongside personal apps. Removing
  a work copy leaves its personal counterpart’s pins in place. The drawer
  and, on Android 15 and later, the widget picker offer to turn on paused
  work apps or open Android security settings for a locked profile. Reopen
  the picker after unlocking.
- **Appearance and accessibility.** Choose System, Light, or Dark, pick the
  system icon shape or a rounded square, and decide whether to show app
  names. Use **Home screen → Hide app names on Home** to hide labels on Home
  and in the dock without hiding drawer or folder names. Keyboard shortcuts
  open the same menus as touch.
- **Free and private.** Vesna is free of ads, subscriptions, paid features,
  in-app purchases, commercial analytics and tracking SDKs.

<details>
<summary>Feature history</summary>

### 0.4.107

- The up-navigation arrow on every Settings subpage is now announced to
  TalkBack («Назад к настройкам Vesna») instead of reading as an unlabeled
  button.

### 0.4.106

- **Unassigned** (None) on a Home gesture now stays assigned: the default
  notification expansion applies only until you explicitly turn the
  gesture off.

### 0.4.105

- A swipe down on an empty Home cell expands the notification shade by
  default. The gesture is reassignable in Settings › Gestures & input
  (None, expand notifications, the drawer, search, Settings).

### 0.4.104

- New **Gestures & input** settings page: bind the double-tap, the
  two-finger swipe up, the pinch in and out to opening the drawer, search,
  Settings, or nothing. Each gesture starts unassigned and never fires
  mid-drag or over an open dialog.

### 0.4.103

- The wallpaper now scrolls with the pages: the first page shows its left
  edge and the last its right edge. Turn **Wallpaper scrolling** off to keep
  the wallpaper centered on every page.

### 0.4.102

- **Loop pages** wraps outward swipes across the first and last pages.
  The page indicator offers the counter, dots, or a line.

### 0.4.101

- Work-tab and badge refinements on managed-profile devices.

### 0.4.100

- The drawer's **Apps | Work** tab bar shows whenever a managed profile
  exists (no separate switch; the Work tab lists managed-profile apps with
  badges).

### 0.4.99

- Dock labels keep their correct size and no longer collide with the Home
  pills while the search bar is shown.

### 0.4.98

- (Released without notes; see the GitHub release.)

### 0.4.97

- On the first Home page a horizontal outward swipe opens the app drawer.
  With page looping on, outward swipes wrap pages instead.

### 0.4.96

- **Make this the main page** in Home options chooses which page opens on
  a launcher start or restart.

### 0.4.95

- **Label size** (80–130%) and a font choice for Home and dock labels.

### 0.4.94

- The persistent search bar on Home (below or above the dock, or off)
  opens the drawer's app search with the keyboard focused.

### 0.4.93

- The locked-workspace notice gains **Unlock** for the current session,
  with an automatic relock after launching an app or turning the screen
  off.

### 0.4.92

- A page left with no pins and no folders is removed automatically (the
  default page and the only remaining page stay).

### 0.4.91

- Dropping a closed folder onto an occupied cell displaces the single app
  to the nearest free cell.

### 0.4.90

- (Released without notes; see the GitHub release.)

### 0.4.89

- Notification dots on app icons, with a settings toggle and a
  notification-access deep link.

### 0.4.45

- Pressing Back or Home during a hold or drag from the app drawer cancels the
  gesture. Lifting your finger afterward no longer adds an unwanted shortcut.

### 0.4.44

- A slight finger movement during a long press in the app drawer no longer
  starts a drag. Release to open the app's options, or move farther to drag it.

### 0.4.43

- Dragging an app from the drawer now cancels if the app becomes unavailable
  before you drop it. This prevents creating a shortcut to an unavailable app.

### 0.4.42

- Home no longer highlights cells reserved for temporarily unavailable
  apps when you drag a shortcut or folder. The saved shortcuts still return
  to their original cells when the apps become available again.

### 0.4.41

- Dragging over Android's navigation bar no longer highlights a dock
  slot, and releasing there leaves the dock unchanged.

### 0.4.40

- Dragging from the app drawer no longer highlights a matching Home
  shortcut or a folder that already contains that app in the same profile.

### 0.4.39

- When the app list changes while Android recreates Home, the drawer
  returns to the same visible app and profile rather than an old row number.

### 0.4.38

- The app drawer keeps its scroll position and search when Android
  recreates Home, including after a system theme change.

### 0.4.37

- App names on Home, in the dock, in folders, and in drawer search update
  when you change language. No launcher restart is needed.

### 0.4.36

- Home icons, folders, and drop targets follow right-to-left layouts
  without changing saved positions.

### 0.4.35

- Settings search finds equivalent spellings and ignores extra spaces
  without rewriting what you type.

### 0.4.34

- Settings keeps your place when Android recreates the screen, including
  after a system theme change.

### 0.4.33

- Back returns keyboard focus to the Home folder shortcut after closing
  the folder, even if the system theme changed while it was open.

### 0.4.32

- Keyboard focus stays on the selected app in the open app drawer when
  the system theme changes, including while search is active.

### 0.4.31

- Keyboard focus stays on the same Home or dock shortcut when the system
  theme changes.

### 0.4.30

- Keyboard focus stays on the same app in an open Home folder when the
  system theme changes.

### 0.4.29

- An open Home folder stays open when the system theme changes. Back
  and Home still close it.

### 0.4.28

- The folder rename dialog keeps the “Enter a folder name” message
  after a system theme change. Entering a valid name clears it.

### 0.4.27

- Drawer search shows “No matching apps” above the keyboard even when
  landscape and enlarged text leave little vertical space.

### 0.4.26

- In landscape, drawer search stays in the app instead of opening a
  full-screen keyboard editor that hides the results.

### 0.4.25

- A folder rename in progress survives a system theme change. Save or
  Cancel still returns to the folder if you started there.

### 0.4.24

- An open app drawer keeps its search when Android recreates the launcher,
  for example after a system theme change. Closing the drawer still clears the search.

### 0.4.23

- Home shortcuts and the dock stay clear of side navigation bars in
  landscape. Wide, short Home tiles show the icon alongside the app or folder name.

### 0.4.22

- Rotating the device keeps your Settings search query or the setting you
  opened from a search result. Opening Settings again starts clean.

### 0.4.21

- Touching the screen with a second finger during a drag cancels the move
  instead of adding or moving a shortcut by accident.

### 0.4.20

- The first Tab in Settings reaches Search. Activating Clear with the keyboard
  returns focus to Search so you can type a new query immediately.

### 0.4.19

- Settings search stays visible above the keyboard in short windows at large
  text sizes. The query stays in place when the keyboard hides, and matching
  settings still open at the highlighted control.

### 0.4.18

- The app drawer keeps search, Clear, and Close visible above the keyboard
  in short windows, including at 200% text. Hiding the keyboard keeps the
  current search and results.

### 0.4.17

- Long context menu labels wrap instead of being cut off in narrow windows
  or at larger text sizes.

### 0.4.16

- The folder name stays visible while typing in short windows, even with
  enlarged text and the keyboard open. The dialog scrolls to make its
  title, validation message and actions reachable.

### 0.4.15

- Folder apps remain visible and scrollable in short, narrow windows with
  large text. When the action labels do not fit, Rename and Remove stay
  available as compact, accessible icon buttons.

### 0.4.14

- Replaced the placeholder app icon with the approved Vesna mark. The
  Android themed icon uses its own monochrome artwork, and About shows the
  same Vesna branding.

### 0.4.13

- Home and dock icons fit narrow windows without being cropped or moving
  shortcuts to different slots.

### 0.4.12

- Page numbers stay readable with large text in very narrow windows. The
  Home controls give up outer spacing before shrinking their touch targets.

### 0.4.11

- Home options, the page picker, and the app drawer stay fully tappable in
  narrow windows. If the page arrows don’t fit, use the picker or swipe
  between pages.

### 0.4.10

- Touching the Home workspace with a second finger no longer switches
  pages by mistake. Single-finger swipes and the page controls still work.

### 0.4.9

- A long press still opens a dock shortcut’s menu if your finger moves
  slightly. A deliberate drag still moves the shortcut.

### 0.4.8

- Fixed a cancelled long press in the app drawer taking over your next swipe.
  The drawer scrolls normally after the cancellation.

### 0.4.7

- Fixed a quick scroll back to the top closing the app drawer. Swipe down
  again from the top to close it.

### 0.4.6

- Fixed icons drawing over the header and buttons when scrolling long folders
  on narrow screens with large text.

### 0.4.5

- Search by setting name or description. Results show the parent section and
  scroll to the highlighted setting without changing its value.
- The search field stays visible while the results scroll.

### 0.4.4

- Search Vesna settings and open separate pages for default launcher setup,
  Appearance, and About. Settings opens without a leftover search or keyboard.
- Android Back closes the keyboard before clearing search. Each settings page
  has a [direct Android link](docs/engineering/verification/VESNA-QA-SETTINGS-NAVIGATION.md).

### 0.4.3

- Manage multiple Home pages, including a page picker and moves between pages.
  Existing shortcuts and folders migrate to the first page without moving.
- Use the Home options and drawer buttons, keyboard menus, more forgiving
  search, and layouts that adapt to narrow screens and larger text.
- Keep the drawer at the same scroll position when apps change. Folder
  operations preserve exact shortcuts and explain when there is not enough room.
- Choose fixed Vesna light and dark themes and optionally hide app names.

### 0.4.2

- Disabling an app no longer deletes its workspace or dock pins or its folder
  memberships. Its icons return when the app is re-enabled.
- Moving a pin within the workspace or from the dock to the workspace no
  longer moves another copy of the same app.
- Folder creation and member removal save together with their layout changes.
  Dropping a drawer icon onto its own workspace pin no longer creates a
  one-item folder.
- Fixed bottom-row icons overlapping the dock, the drawer item menu anchor,
  and dock capacity counting folder members as separate favorites.

### 0.4.1

- Drag-and-drop fixes: drops from the drawer commit reliably, recycled drawer
  items no longer fire stale drag-release listeners, and dock reordering and workspace-to-dock drops ignore folder members. Folder cells count as
  occupied in free-cell placement, and removing a folder pre-checks that the
  grid can fit its members.

### 0.4.0

- Workspace folders: dropping an icon onto another icon creates a folder and
  dropping onto a folder adds to it; folders render as a folder icon with a
  member count, open in a dialog grid, support rename and member removal, and
  auto-dissolve when fewer than two members remain.
- Drag-and-drop from the drawer: long-press arms the drag, the drawer closes
  mid-gesture, and the app lands on a workspace cell or a dock slot.

### 0.3.0

- Drag-and-drop between containers: drag a workspace icon into the dock (drop
  onto a slot to insert it there; a full dock rejects with a message) and a dock
  icon onto an empty workspace cell; dragging sideways inside the dock reorders
  favorites.
- Drawer search: a search field above the app grid filters apps by name
  (case-insensitive substring), with an empty-state message.

### 0.2.0

- Drag-and-drop on the workspace: long-press an icon and drop it on an empty cell
  or on another icon to swap them (0.4.0 replaced the swap with folder creation).
- Work-profile apps are listed and launchable (discovery and launching via
  `LauncherApps`, with profile badges on the icons).
- Signed release builds: GitHub Releases carry APKs signed with the project key.

### 0.1.0

- Registers as an Android HOME launcher; can be set as the default launcher through
  the system dialog (Role Manager on Android 10+, system home settings on older versions).
- Workspace: 4×5 grid, app icons with labels, tap to launch; long-press menus for
  add/remove (workspace, dock, drawer).
- App drawer: smooth scrolling grid of installed launchable apps, swipe-up gesture
  or grab handle to open.
- Dock with up to 4 favorite apps.
- Icon layout persisted in a local Room database; restored after restarts and reboots.
- Install/update/uninstall of apps is reflected live in the drawer, workspace, and dock.
- Settings screen (Jetpack Compose + Material 3) with app and version info.
- English and Russian localization.

</details>

See the [product overview](PRODUCT.md) and [engineering roadmap](docs/engineering/ROADMAP.md)
for shipped features, outstanding checks, and decisions about future work.

## Design

The Vesna identity pairs a sprouting V with Spring Green, Fresh Teal and Sky
Blue. The launcher design specification builds on Material Design 3 with
light and dark palettes, Nunito headlines and Inter interface text.

[Design specification](design/system/README.md) ·
[Design tokens](design/system/tokens.json) ·
[Logo assets](design/system/brand/) ·
[Adaptive icon](design/system/adaptive-icon/)

Open [`design/system/preview.html`](design/system/preview.html) in a browser
from your checkout to try the proposed components in both themes.

## Build

Vesna is written in Kotlin. Use JDK 17+ and Android SDK platform 37. CI installs
`platforms;android-37.2` and `build-tools;36.0.0`. The minimum API level is 26.
See the [development guide](docs/DEVELOPMENT.md) for setup.

```bash
./gradlew assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug
```

On Windows, use the PowerShell equivalent with the path to your installed JDK.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21'
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. The
[Android CI workflow](.github/workflows/android.yml) builds the app, compiles
instrumentation test sources, runs JVM tests and runs Android Lint on pull
requests and pushes to `main`.

<details>
<summary>Release builds and signing</summary>

Run `./gradlew assembleRelease` to build a release APK. A local release is
unsigned unless you export the required signing variables.

```bash
export VESNA_RELEASE_KEYSTORE=/path/to/vesna-release.keystore
export VESNA_RELEASE_STORE_PASSWORD=...
export VESNA_RELEASE_KEY_ALIAS=vesna
export VESNA_RELEASE_KEY_PASSWORD=...
./gradlew assembleRelease
```

A `v*` tag triggers the release job. CI restores the keystore from the
`RELEASE_KEYSTORE_B64` secret and uses `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` to sign the APK. The job checks
the signature with `apksigner` and attaches the APK to the GitHub Release.
The maintainers keep an offline copy of the signing material. Keep signing
material and local build outputs outside the repository.

</details>

## System Overview

The `:app` Android module assembles the launcher application graph, persistent workspace, platform services, settings, and UI. [settings.gradle.kts:include] [app/src/main/java/dev/vladon/vesna/launcher/VesnaApplication.kt:LauncherGraph]

## Subdirectories & System Boundaries

- [app](./app/README.md): Android application module, its main implementation, and debug widget fixtures.

## Global Invariants

- The launcher shares one application graph among its workspace and platform dependencies. [app/src/main/java/dev/vladon/vesna/launcher/VesnaApplication.kt:LauncherGraph]
- Workspace layout is persisted in Room; Android profile and shortcut identifiers distinguish launcher targets. [app/src/main/java/dev/vladon/vesna/launcher/data/LauncherDatabase.kt:LauncherDatabase] [app/src/main/java/dev/vladon/vesna/launcher/apps/AppKey.kt:AppKey]

## Global Side Effects

- The application opens local storage and registers platform package monitoring; launcher operations can start Android activities and manage widget and shortcut state. [app/src/main/java/dev/vladon/vesna/launcher/VesnaApplication.kt:LauncherGraph] [app/src/main/java/dev/vladon/vesna/launcher/VesnaApplication.kt:VesnaApplication.onCreate] [app/src/main/java/dev/vladon/vesna/launcher/platform/AppDiscovery.kt:AppLauncher.launch] [app/src/main/java/dev/vladon/vesna/launcher/workspace/WidgetHostManager.kt:WidgetHostManager]

## System Verification

- From the repository root, run `./gradlew :app:testDebugUnitTest`. Device-dependent Android behavior also requires instrumentation.

## Documentation

- [Product overview](PRODUCT.md)
- [Development workflow](docs/DEVELOPMENT.md)
- [Architecture overview](docs/architecture/OVERVIEW.md)
- [Independent development policy](docs/clean-room/PROCESS.md)

## Contributing

Issues and pull requests are welcome. Use short-lived branches, Conventional
Commits and English documentation, and make sure CI passes before merging.

## License

Vesna Launcher is distributed under the [MIT license](LICENSE).
