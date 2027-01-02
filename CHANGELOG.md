## v1.1.0 (2027-01-02)

- !feat release(App) : Add the features and fixes users asked for, and update the README
- fix(Search) : Read one Office file at a time, next to the other files
- fix(Viewer) : Limit the cells of a whole workbook, not only of each sheet
- ui(Strings) : Translate pending strings for pl, ru, tr, in, vi
- ui(Strings) : Translate pending strings for ja, ko, th, zh-rCN, zh-rTW
- ui(Strings) : Translate pending strings for ar, ur, hi, bn, mr
- ui(Strings) : Translate pending strings for gu, kn, ml, pa, ta, te
- ui(Strings) : Translate pending strings for de, es, fr, it, pt-rBR
- fix(Duplicates) : Correct the subtitle for similar photos and the text for a taken name
- ui(Explorer) : Drag files to folders, tabs, the other pane and other apps
- ui(Duplicates) : Find similar photos and burst shots
- core(Search) : Search inside text, Office and PDF files
- ui(Settings) : Add a switch that turns tab browsing off
- ui(Home) : Let the user drag categories and quick tools into order
- ui(Category) : Let the user hide the names in the photo grid
- ui(Explorer) : Refresh an open folder when another app changes it
- core(Transfer) : Ask to merge, replace, keep both or skip when a name is taken
- fix(Sort) : Order names by their numbers, 2 before 10
- docs(Claude) : Tick feedback items when the fix is built
- ui(Home) : Let the user choose the categories and quick tools shown
- ui(Home) : Shrink the storage card and add folder shortcuts to it
- ui(Explorer) : Put Rename in the selection bar instead of Create archive
- fix(Explorer) : Let Back retrace one visit, then return to the previous screen
- fix(Navigation) : Measure the window so the rail goes away in portrait
- fix(Files) : Open APKs with the chosen installer app
- fix(Navigation) : Return to the calling app on Back from an opened file
- docs(Claude) : Add the user feedback routine
- fix(Player) : Queue the folder's tracks when a file is opened from another app

## v1.0.4 (2026-12-31)

- !fix release(App) : Fix text viewer OOM, network/sync safety, PDF/Office crashes, and mini player
- docs(README) : Update features for viewers, mini player, and file management
- fix(Media) : Harden audio queue, playback futures, previews, thumbnails and lint
- fix(Viewer) : Harden PDF and Office document viewers against OOM and crashes
- fix(UI) : Fix vault external open, incoming cache, large file chips, name validation and lint
- fix(Ops) : Harden archive codecs, preview cache key, and recycle bin cleanup
- fix(Sync,Share) : Make FolderSync replace crash-safe and harden ShareServer
- fix(Network) : Harden SFTP globbing and concurrency, WebDAV safety, and SMB cache
- fix(Viewer) : Skip preview for large Markdown/CSV and harden viewer
- fix(Viewer) : Edit only text files the text field can lay out
- ui(Viewer) : Lay out only the visible part of large read-only text files
- core(Viewer) : Cut large text into pieces that can be laid out one at a time
- ui(L10n) : Translate pending strings for ar, in, ru, th, tr, vi
- ui(L10n) : Translate pending strings for ja, ko, zh-rCN, zh-rTW
- ui(L10n) : Translate pending strings for bn, gu, hi, kn, ml, mr, pa, ta, te, ur
- ui(L10n) : Translate pending strings for de, es, fr, it, pl, pt-rBR
- ui(Explorer) : Link the delete dialog to the delete setting (#42)
- ui(Player) : Add a mini player under the open screen (#17)
- ui(Viewer) : Fit the video player to phones in landscape (#43)
- ui(Navigation) : Keep the open screen when rotation swaps drawer and rail (#43)
- ui(Settings) : Add a switch to delete permanently by default (#42)

## v1.0.3 (2026-12-30)

- !fix release(App) : Add a connection guide and a Home button
- ui(Explorer) : Add a Home button next to the path bar
- ui(Share) : Fade the connected title in without moving the steps
- ui(Network) : Show how to share a computer folder when no server is saved
- ui(Share) : Add animated guide for connecting a computer
- build(Dwell) : Use Dwell 0.1.0-alpha.3, which sends the device details with feedback
- Add downloads badge to README

## v1.0.2 (2026-12-29)

- !fix release(App) : Fix double delete and grid crash, add crash reports
- docs(Privacy) : Describe Firebase and the details sent with feedback
- ui(Feedback) : Send Android version and device details with feedback
- ci(Release) : Write the Firebase connect file from a secret
- build(Firebase) : Add Crashlytics, and Analytics that follows the usage statistics switch
- fix(Explorer) : Stop the crash when a grid item is deselected
- fix(Trash) : Hide recycle bin files from categories so a second delete cannot erase them
- docs: update the Aiyu Store listing
- feat(Explorer) : Add New File to the + and overflow menus (#25)
- fix(Settings) : Stop switches animating when screens open (#34)

## v1.0.1 (2026-12-26)

- !fix release(App) : Ship media playback, document viewer, filters and feedback
- ui(Strings) : Translate the feedback dialog into 26 languages
- ui(Strings) : Translate pending strings and update viewer_doc_note across 26 locales
- docs(Claude) : Point planning to Tasker and translate only when asked
- ui(Feedback) : Count a rating ask when shown, correct the privacy texts
- ui(Feedback) : Ask for a rating after a few days of use
- docs(Privacy) : Describe Dwell usage statistics and feedback
- ci(Release) : Write the Dwell connect file from a secret
- analytics(Events) : Count screens opened and file tasks started
- ui(Settings) : Add Analytics & feedback with a feedback form
- build(Dwell) : Add Dwell with consent from a usage statistics setting
- core(Viewer) : Show charts in old Office files, keep XLS pictures with their sheet
- fix(Viewer) : Place old Office pictures right and load them without running out of memory
- fix(Android) : Replace calls missing on older Android versions
- core(Viewer) : Read DOC, XLS and PPT
- ui(Viewer) : Show pictures and charts in Office documents
- ui(Filters) : Use date taken for photos and videos
- fix(Storage) : Read dates added only when used, refresh app sizes on return
- ui(Storage) : Add date added, largest folders and app sizes
- fix(Filters) : Keep the dot before extensions in right-to-left languages
- fix(Viewer) : Keep row gaps true in sheets and text around text boxes
- fix(Playback) : Declare the playback service in the ui module
- docs(Readme) : Describe playback, playlists, filters and the reading view
- ui(Strings) : Translate the new texts into 26 languages
- ui(Viewer) : Read Word, Excel, PowerPoint, CSV and Markdown files
- ui(Home) : Show recent files as a grid, recent folders and category sizes
- ui(Analyzer) : Open a category from the storage breakdown
- ui(Cleaners) : Review and preview files before cleaning
- ui(Filters) : Filter files by type, size, date and extension
- ui(Viewer) : Add video controls and background sound
- ui(Playlists) : Add audio playlists
- ui(Playback) : Resume audio where it was left
- ui(Playback) : Play audio in a Media3 service with a media notification
- core(Database) : Add playlists, playback positions and recent folders (v12)
- ui(Settings) : Add pure black (AMOLED) theme option
- ui(Explorer) : Redesign the file actions sheet and open it fully
-  Move off alpha26 to stable 1.5.0
- Update Gradle configuration and gitignore

## v1.0.0 (2026-12-08)

- ui(I18n) : Update 5 Middle Eastern and SE Asian locale translations
- ui(I18n) : Update 4 East Asian locale translations
- ui(I18n) : Update 10 South Asian locale translations
- ui(I18n) : Update 7 European and LatAm locale translations
- ui(I18n) : Extract hardcoded archive type preview string
- docs(Site) : Add the GitHub Pages site, download button and fresh screenshots
- build(Release) : Pin the pre-release to 1.0.0 bump in the self-check
- feat(Sync) : Two-way folder sync with an SMB share
- feat(Network) : Discover SMB servers on the local network
- refactor(Link) : Remove Findex Link and the Computers tab
- ui(I18n) : Add missing translations for all 26 locales
- ui(Player) : Full-screen music player, card-free grid previews and Cleaner hub
- test(Operation) : Add instrumented tests for FileOperationExecutor and OperationManager

## v0.0.1-alpha.7 (2026-12-07)

- !alpha release(Explorer) : Ship the long-press selection and update dialog fixes
- fix(Update) : Offer a put-off release again on a manual check
- fix(Update) : Remember Not now instead of asking on every start
- ui(Explorer) : Confirm copy and cut with a snackbar
- fix(Explorer) : Make long-press selection work on every hold

## v0.0.1-alpha.6 (2026-11-19)

- !alpha release(Link) : Ship Findex Link pairing by QR code
- fix(Link) : Keep the QR scanner open on rotation and make its prompt readable
- ui(Link) : Scan the pairing QR code with our own CameraX scanner
- feat(Link) : Pair with a computer by scanning its QR code
- fix(Link) : Bind the Link server to the Wi-Fi or hotspot address only
- docs(Link) : Use the phone's own volume names for Link roots
- fix(Link) : Show an offline computer as offline and answer failed uploads with their error
- docs(Link) : Document the Findex ecosystem and link the desktop app in the README
- feat(Link) : Pair with Findex for desktop and browse computers from the Computers tab
- ui(Tags) : Tick a tag created from the picker for the current selection
- core(Clipboard) : Persist the cut/copy clipboard in Room so it survives process death
- fix(Explorer) : Let the selection toolbar claim taps on its whole pill
- ui(Search) : Add multi-select with the selection toolbar
- ui(Category) : Use the Explorer selection toolbar with all actions and copy/cut feedback
- fix(Category) : Keep top bar height when selection starts so drag-select hits the touched items
- ui(ImageCompress) : Fit preset labels in segmented buttons
- ui(Explorer) : Use secondary container for selection toolbar so it stands out from selected rows
- fix(BatchRename) : Escape closing brace in token regex so Android does not crash

## v0.0.1-alpha.5 (2026-11-13)

- !alpha chore(L10n) : Trigger release for 27-language localization
- docs(L10n) : Update README and development docs for multi-language support
- app(Build) : Enable localeConfig generation and disable bundle language splits
- ui(L10n) : Add translated strings for 26 languages
- ui(Settings) : Add in-app language picker screen
- ui(Strings) : Mark non-translatable strings and add language picker strings
- core(Locale) : Add AppLocale helper for per-app language

## v0.0.1-alpha.4 (2026-11-05)

- !alpha : Add open with, save to Findex, ES-style tabs, widget, tile and launcher shortcuts
- ui(Tabs) : Swipe the listing to switch tabs
- feat(Widget) : Add home screen storage widget
- feat(Cleaner) : Add opt-in weekly cleanup reminder
- feat(Share) : Add Quick Settings tile and shorter share address
- feat(Shortcuts) : Add Search, Downloads, Recent and Clean launcher shortcuts
- feat(Share) : Add Save to Findex from other apps' share sheet
- docs(Todo) : Track open-with, tab model and viewer work
- ui(Viewers) : Add dark PDF pages, open in another app and built-in viewers setting
- ui(Tabs) : Give each tab its own back history and keep one Explorer
- feat(OpenWith) : Open archives, text, PDF and audio from other apps

## v0.0.1-alpha.3 (2026-10-18)

- !alpha : Add intro video with GIF preview, Apache 2.0 license, dual pane, app and social cleaners
- chore(License): Update to Apache License 2.0 and revise README for accuracy
- feat(Tools) : Add dual pane with folder compare, app and social media cleaners
- fix(Explorer) : Share only files from a selection, including network files
- fix(Explorer) : Ignore edge presses so back-swipe does not start selection
- docs(Readme) : Document network storage, sharing, vault and viewers
- feat(Share) : Add Share this phone LAN web server with PIN, live permissions and idle auto-stop
- ui(Operations) : Make file operation notifications read as status, not errors
- fix(Explorer) : Keep folder scroll position while it stays on the back stack
- fix(Network) : Reconnect after Wi-Fi changes, accept keyboard-interactive SFTP login and reuse saved passwords

## v0.0.1-alpha.2 (2026-10-18)

- !alpha : Add encrypted vault, built-in viewers, multi-protocol network storage and batch tools
- fix(Vault) : Lock vault immediately on transient home gestures and rapid relaunch
- fix(Vault) : Lock vault immediately on pause, screen off and screen changes
- docs(Architecture) : Document vault, batch tools, viewers, tags and storage history
- feat(Explorer) : Add built-in viewers, colored tags, shortcuts, recent changes and storage growth
- feat(Tools) : Add batch rename, large file finder and image compression
- feat(Vault) : Add encrypted file vault with password and biometric unlock
- core(Database) : Add Room v7 schema, path index and feature operation models
- feat(Network) : Edit or remove servers from a long-press menu
- feat(Network) : Show live status and capacity on Home network cards
- fix(Viewer) : Open videos in the built-in media viewer
- build(Release) : Cut release APK from 14 MB to 7 MB
- docs(Architecture) : Document multi-protocol network storage and daily background update checks
- feat(Network) : Add WebDAV, FTP and SFTP network storage support
- feat(Update) : Add daily background update check and notification
- ui(Viewer) : Fix viewer surface colors and add predictive back gesture
- docs(Architecture) : Document universal thumbnail previews and built-in media viewer
- ui(Viewer) : Add built-in image and video viewer with bottom thumbnail strip and options
- ui(Thumbnails) : Add content thumbnail previews for PDFs, APKs and audio art
- docs(Architecture) : Document SMB thumbnail generation and seekable SmbContentProvider streaming
- ui(Network) : Stream SMB files in default app via seekable SmbContentProvider
- ui(Thumbnails) : Load image and video thumbnails from SMB network shares
- core(Network) : Add buffered seekable SmbRandomAccessFile for SMB streaming and thumbnails

## v0.0.1-alpha.1 (2026-10-18)

- !alpha feat(Update) : Add in-app updates with release notes, Updates screen and About screen
- ui(Plugins) : Add logo design plugin to enabled plugins list
- ui(Updates) : Move update settings to their own Updates screen
- ui(About) : Add About screen with developer section and Acknowledgements
- ui(Update) : Show a global update dialog with release notes and add update settings
- feat(Update) : Add GitHub release update checker, downloader and session installer in core
- ci(Release) : Add marker-driven release workflow from Domus that builds and publishes the signed APK
- perf(Startup) : Add baseline profile module and exit splash as soon as content is ready
- ui(Brand) : Add Index F logo, animated splash with M3 motion and README header
- feat(Network) : Open SMB shares as Explorer tabs with copy, move and delete between device and network
- perf(Thumbnails) : Cache 256px image and video thumbnails on disk with bounded LRU and throttled generation
- feat(Network) : Add SMB share browsing with Keystore-encrypted credentials and connected Device/Network toggle on Home
- ui(Selection) : Make selection toolbar and item sheet archive-aware with Extract and Browse
- feat(Archives) : Browse archive contents and open single entries without full extraction
- feat(Duplicates) : Add duplicate file finder with staged hashing and keep-one guard
- feat(Search) : Add global file search over the MediaStore index
- feat(Tabs) : Persist open tabs in Room and restore them on cold start
- ui(DetailPane) : Shrink tablet preview into a 360dp supporting pane with compact hero and property rows
- docs(Readme) : Add README with screenshots, PolyForm Noncommercial license under Ayaan and emulator display fix
- tool(Skills) : Add gravitas skill and skills lockfile
- build(Release) : Configure release signing, R8 shrinking, Proguard rules and build script
- ui(Explorer) : Refine tablet master-detail integration, focus indicators and divider
- ui(DetailPane) : Redesign tablet inspector layout with structured property cards and action toolbar
- ui(Preview) : Add responsive hero media cards, audio player and fullscreen image lightbox
- ui(Inspector) : Add rich media metadata extraction and hash calculator
- docs(Tablet) : Document adaptive layout and preview pane architecture
- ui(Preview) : Redesign tablet preview pane with rich media, text preview and anchored FAB
- ui(Explorer) : Support focused item selection and grid/list highlight for tablet list-detail
- ui(Navigation) : Add adaptive navigation rail, permanent drawer and readable gutters for tablets
- feat(Archives) : Add archive entry listing and single-entry extraction
- feat(Tabs) : Add shared tab session, Tabs overview, open-in-new-tab and visible pill tab strip
- feat(Archives) : Read RAR5 and every zip method via a 16 KB-aligned native 7-Zip
- ui(Shell) : Hold splash until content is ready and fix drawer text color
- ui(Onboarding) : Ask storage and notification access as separate permission steps
- feat(Archives) : Add 7z, TAR, TAR.GZ creation and 7z, RAR, TAR.XZ/BZ2 extraction
- ui(Drawer) : Settle push drawer with anchored spring physics instead of stopping mid-way
- ui(Drawer) : Replace modal drawer with Discord-style push drawer and morphing menu icon
- ui(Theme) : Match status bar icons to the in-app theme
- feat(RecycleBin) : Move deletes to a restorable recycle bin with undo
- ui(Selection) : Restore drag-to-select and even out category icons
- ui(Explorer) : Keep long-pressed item selected and fix analyzer start scroll
- ui(Analyzer) : Make storage breakdown readable
- ui(MVP) : Add expressive Home, Explorer, Categories, Tools and Settings
- core(Scanner) : Add storage scanner for analyzer and cleaners
- ui(Shell) : Add navigation host, onboarding, drawer and app branding
- core(Engine) : Add file operation engine, Room database and settings
- ui(Theme) : Add complete M3 Expressive design tokens
- docs(MVP) : Add MVP plan, design system and restructure TODO
- Add reasoning contract bytecode for decision rules in UI/UX framework
- docs(Architecture) : Add architecture diagram and setup development tracking
- scripts(Runner) : Add run.sh for building and launching on emulator
- app(Init) : Create app module with Application, MainActivity and Hilt setup
- ui(Init) : Create ui module with Material 3 Expressive theme, strings and home screen
- core(Init) : Create core module with storage models, repository and foreground service skeleton
- build(Setup) : Initialize multi-module Gradle configuration and wrapper

