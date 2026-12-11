# Feature: Mocha browser path

Objective: Add a SuperPSX/Mocha browser path with visible tabs, mobile/desktop rendering, a direct-link guard, and download capture into the existing PS4 relay. Google Drive, Vikingfile, and other working direct providers stay on their current path.
Branch: main (working tree; pre-existing user changes are uncommitted)
Delivery strategy: single-pr (local app; no PR requested)
Test runner: `gradlew.bat assembleDebug`; manual device checks for WebView flows.

## Specs

S1. Direct providers unchanged. Google Drive, Vikingfile, and any URL that `inspect()` recognizes as a PKG must continue through `resolve()` -> `inspect()` -> `send()` -> `startRelay()`/`serve()` exactly as today. The browser must not open for a valid direct PKG.

S2. Browser screen. The main screen keeps the existing form and adds a visible "Navegador SuperPSX" entry. The browser has an address/search bar, back/forward/reload/stop, visible tabs with close controls, a progress indicator, and visible PS4 connection/transfer status.

S3. Mobile and desktop. Mobile mode is the default and behaves like Chrome mobile: `useWideViewPort=true` and `loadWithOverviewMode=true`, honoring the site viewport. Desktop mode uses a 980 CSS-pixel virtual viewport scaled to the screen and keeps the existing Android User-Agent. The UA must not be changed to a desktop UA because SuperPSX hides download links for desktop browsers without reliable Client Hints.

S4. Mocha guard. A directly pasted/typed `mocha.my/share/...` URL must not be loaded. The app shows: "Mocha solo entrega el archivo cuando vienes desde SuperPSX..." and offers to open SuperPSX. A Mocha share may be loaded only when its opener page is on superpsx.com. No fabricated Referer.

S5. Real chain. The browser must allow the working chain: `https://www.superpsx.com/god-of-war-ragnarok-fake-pkg/` -> `https://www.superpsx.com/dll-gowrvps4/` -> `https://mocha.my/share/QaFE15tJmP4kT1QTJxIYedbrd5UrUgcK` -> Turnstile -> Descargar. User quote: "mira entre a ca https://www.superpsx.com/god-of-war-ragnarok-fake-pkg/ luego aca https://www.superpsx.com/dll-gowrvps4/ elegi el link de https://mocha.my/share/QaFE15tJmP4kT1QTJxIYedbrd5UrUgcK y ahi empeso a descargar por eso el navegador debe pasar por todo eso para descaragr ... eso hay que hacer para poder generar descarga real".

S6. Capture into the existing bridge. A `DownloadListener` event is validated with the existing `inspect()` logic using the tab's real firing-page Referer and User-Agent. A valid PKG offers "Enviar a PS4" and uses the same `send()`/relay; no local PKG copy, no second download manager. The browser stays open if the user chooses "Seguir navegando".

S7. Regression. Google Drive, Vikingfile, and at least one direct link must behave as before. Existing queue, connection, relay, and KeepAliveService must remain functional. User quote: "los enlaces de google drive viking fle entre otros ya funcionas actualmente solo el probelma es con mocha".

S8. Lifecycle. Opening/closing the browser, rotating, or returning to the manager must not clear the connection, queue, or active transfer. Browser tabs remain usable.

S9. Diagnostics. Distinguish verification/origin block, expired link, and non-PKG; never log cookies or session tokens.

S10. Build-and-release pipeline. Every push to `main` compiles the release APK, increments `versionCode`/`versionName` by one minor, commits the bump with `[skip ci]`, creates the tag `PKG-BRIDGE-V<version>`, and publishes a GitHub release titled with the version whose body lists the changes since the previous tag plus the APK metadata (file name, version, size, SHA-256), attaching the APK asset. Manual `workflow_dispatch` runs the same pipeline. The app footer shows the installed `versionName` at runtime. User quote: "el workflow debe generar la release con una descripcion... no solo mostrar el changelog si no agregar los cambios junto con el apk cada vez que se genere una nueva compilacion la version debe cambiar o subir".

## Tasks

T1 [S1,S7] Baseline build and regression observation before edits. Route: inline. Status: done (partial). Evidence: pre-existing app compiled in the working tree before edits? No — baseline build was not run separately; the first build ran after edits. Regression observation is pending on device.

T2 [S1,S6] Add optional `referer`/`ua` context to `Pkg` (no `PkgNet` extraction: the existing `open`/`inspect`/`serve` stay in MainActivity with optional context parameters). Route: inline. Status: done. Evidence: `Pkg.referer`, `Pkg.ua`; `open(link, range, ref, agent)`; `inspect(link, ref, agent)`; `serve()` uses `pkg.referer`/`pkg.ua`; `ConnState` persists `pkg_referer`/`pkg_ua`.

T3 [S2,S4] Add `BrowserScreen` (named `BrowserScreen.kt`): toolbar, visible tabs, mobile/desktop mode, SuperPSX home/search, direct Mocha guard, popup blocking, chain-link same-tab JS. Route: inline. Status: done. Evidence: `app/src/main/java/com/example/ps4pkgmanager/BrowserScreen.kt`.

T4 [S2,S8] Integrate browser entry/exit with MainActivity, back handling, lifecycle, visible status. Route: inline. Status: done. Evidence: `openBrowser()`, `acceptBrowserPkg()`, `offerSuperpsx()`, `onBackPressed()`, `onDestroy()`, `say()`/`updateProgress()`/`refreshConn()` forwarding, `btnBrowser` in `activity_main.xml`.

T5 [S5,S6] Download capture, validation, PKG dialog, and send into the existing bridge. Route: inline. Status: done. Evidence: `DownloadListener` -> `onDownload` -> `validate()` (`inspect` with tab Referer/UA) -> "Enviar a PS4"/"Seguir navegando" -> `acceptBrowserPkg()` -> existing `send()`.

T6 [S1,S5,S7] Build, install if a device is available, run the real chain and the regression checks. Route: inline/manual. Status: blocked on device. Evidence: `assembleDebug` BUILD SUCCESSFUL (2026-12-10) with JDK 17 + Gradle 8.10; `adb devices` shows no attached device, so the real chain and regression checks could not run in this session.

T7 [S1,S4,S6] Automated coverage for risk item 6 (no test would catch a regression). Extracted pure JVM logic to `ChainPolicy`/`PkgNet` and added 15 JVM tests. Route: inline. Status: done. Evidence: `app/src/test/java/com/example/ps4pkgmanager/ChainPolicyTest.kt` (5 tests) and `PkgNetTest.kt` (10 tests); `testDebugUnitTest` BUILD SUCCESSFUL, 0 failures/0 errors/0 skipped.

T8 [S1,S5] Preserve the real SuperPSX referrer policy on the MoCha hop. Route: inline. Status: done. Evidence: `BrowserScreen.RELAX_LINKS` strips `target`, keeps the site's `referrerpolicy="origin"` and re-dispatches the click on the real anchor; `https://www.superpsx.com/dll-*` answers `Referrer-Policy: same-origin` and MoCha's verifier posts `pageReferrer: document.referrer`.

T9 [S10] Build-and-release workflow with automatic version bump, notes, and APK. Route: inline. Status: done. Evidence: `.github/workflows/build-apk.yml` (bump `versionCode`/`versionName`, `chore(release): ... [skip ci]` commit, tag, `gh release create --notes-file --latest` with APK attached, artifact upload); `activity_main.xml` footer `tvVersion`; `MainActivity` sets it from `packageManager.getPackageInfo(...).versionName`. YAML parses; `testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL.

## Log

L1 (user): "lo esencial mantener la esencia de navegador para que mocha detecte la cadena ademas debe estar ajustado para visualizar la web en version movil y como lo hace crome una opcion pra desktop pero lo mas importante es mantener lo que ya hace mandar la descarga a la consola como ya lo hace ahora mismo no solo debe funcionar par anavegar si no para poder enviar la url como ahora por ejmeplo yo tengo un pkg desde otras fuentes copio y pego y el comportamiento sperado seria igual que el de ahora mismo"

L2 (user): "mira entre a ca https://www.superpsx.com/god-of-war-ragnarok-fake-pkg/ luego aca https://www.superpsx.com/dll-gowrvps4/ elegi el link de https://mocha.my/share/QaFE15tJmP4kT1QTJxIYedbrd5UrUgcK y ahi empeso a descargar por eso el navegador debe pasar por todo eso para descaragr ... eso hay que hacer para poder generar descarga real"

L3 (user): "los enlaces de google drive viking fle entre otros ya funcionas actualmente solo el probelma es con mocha"

L4 (user): "si" (confirmed scope: direct providers intact; browser only for SuperPSX/Mocha).

L5 (decision): SuperPSX's page script hides download links (`spx-ow`) for desktop Chrome UAs without Client Hints. Desktop mode will widen the viewport to 980 CSS px while keeping the Android UA.

L6 (decision): The old `browse()`/`tryCapture()` fallback stays for non-SuperPSX hosts. The new browser is opened only for SuperPSX/Mocha; direct providers are not migrated.

L7 (progress): Feature document created before source edits. Baseline is the current working tree; user has pre-existing uncommitted UI changes that must not be overwritten.

L8 (decision): Direct `mocha.my/share/...` input is rejected in three places: `resolve()` (pasted URL / queue), `enqueueCurrent()` (queue add), and `BrowserScreen` address bar / `load()`. Each path shows the guard message and offers SuperPSX; no fabricated Referer is ever sent.

L9 (decision): The browser captures the real firing page as `Pkg.referer` and the WebView User-Agent as `Pkg.ua`. Both persist in `ConnState` so the PS4 relay keeps the correct context after the browser closes or the Activity is recreated.

L10 (implementation): Browser chain keeps native navigation: `target="_blank"` is stripped for SuperPSX/Mocha/`/dll-` links and clicks are forced to the same tab, so the page's real Referer reaches Mocha as in Chrome. Non-user-gesture popups are rejected; user-gesture popups become visible tabs (max 6).

L11 (build): Gradle wrapper JAR was corrupted in the local wrapper dist (`gradle-instrumentation-agent-8.10.jar` 1 byte). Downloaded a clean Gradle 8.10 distribution to `%LOCALAPPDATA%\Temp\opencode\gradle-8.10` and built with `JAVA_HOME=C:\Users\Admin\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2`. `assembleDebug` succeeded; APK at `app/build/outputs/apk/debug/app-debug.apk`.

L12 (fix): First compile failed on `singleLine = true` and `backgroundResource = ...` in `EditText.apply {}` (setter-only APIs); replaced with `setSingleLine(true)` and `setBackgroundResource(...)`.

L13 (pending): Device verification. `adb devices` is empty. Next step: install the APK, run the real chain `game page -> dll page -> Mocha -> Turnstile -> Descargar`, confirm `Enviar a PS4` relays the 84.4 GB PKG, then regression-test Google Drive, Vikingfile, and a direct link.

L14 (implementation): Download referer hardening. A popup that only starts a download may never navigate, so each tab tracks `lastChainUrl` (last SuperPSX/Mocha URL seen); capture uses the current chain URL or falls back to it instead of `about:blank`. Both APKs rebuilt after this change: `app/build/outputs/apk/debug/app-debug.apk` (1,233,195 bytes) and `app/build/outputs/apk/release/app-release.apk` (955,819 bytes).

L15 (tests): Risk item 6 covered at JVM level. Extracted `ChainPolicy` (host rules + referer selection) and `PkgNet` (open/inspect/directDrive) so the relay logic runs without Android; `MainActivity` and `BrowserScreen` now delegate to them with identical behavior. Added `ChainPolicyTest` (5) and `PkgNetTest` (10, with a loopback HTTP server) covering: Referer/UA across redirects, cookie forwarding, Range `bytes=0-127`, PKG parse (id/size/type/patch), every package type, HTML challenge -> NeedsBrowser, non-PKG rejection, HTTP errors, redirect limit, Drive/Vikingfile/Mocha behavior unchanged, and `cf-mitigated`. `testDebugUnitTest`: 15 tests, 0 failures, 0 errors, 0 skipped. Final `testDebugUnitTest assembleDebug assembleRelease`: BUILD SUCCESSFUL; APKs rebuilt (debug 1,234,968 bytes; release 957,127 bytes).

L16 (fix): Root cause of the persistent MoCha block: SuperPSX serves `/dll-*` with `Referrer-Policy: same-origin` and its own inline script marks the MoCha anchors with `referrerpolicy="origin"`; the previous `RELAX_LINKS` forced `window.location.href`, which applies the document policy and drops the Referer toward mocha.my, so `/api/turnstile/verify` posted `pageReferrer: null` and the server answered `blocked`. Fix: strip `target`, keep the anchor's `referrerpolicy="origin"` and re-dispatch the click on the real anchor, so the genuine `https://www.superpsx.com/` origin travels as the site intends; no header is fabricated. UI: header restored to the pre-browser version (no emoji), browser entry moved to a compact chip inside the connection card, footer now V0.5. Build: `testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL; APKs (debug 1,235,021 bytes; release 957,283 bytes).

L17 (implementation): Release pipeline. `.github/workflows/build-apk.yml` now runs on every push to `main` (and manual dispatch): reads `versionCode`/`versionName`, computes the next minor (V0.5 -> V0.6), applies the bump before compiling so the APK already carries the new version, builds `assembleRelease`, appends change list + version + size + SHA-256 to `release-notes.md`, commits the bump as `chore(release): PKG-BRIDGE V<next> [skip ci]`, pushes the tag `PKG-BRIDGE-V<next>`, and publishes the release with the APK attached (`--latest`), plus an Actions artifact. The footer is now dynamic: `tvVersion` reads `versionName` via `packageManager`, so no hardcoded version remains in the layout. Verified: YAML parses (1 job, 9 steps), XML valid with unique ids, `testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL (15 tests; debug 1,235,267 bytes; release 957,475 bytes). Published V0.6 from commit `5c55126`.

L18 (release): First automated release published. `PKG-BRIDGE V0.6` is latest; tag `PKG-BRIDGE-V0.6` on commit `74037cc`; release body lists the three commits since `PKG-BRIDGE-V0.5` plus the compare link and the APK metadata; asset `PKG-BRIDGE-V0.6.apk` (957,479 bytes, SHA-256 `91782479242cb9196e511a1500d29a8ea6bb079a3d8f895885a713c6c2afda02`); `main` now carries `versionCode = 6`, `versionName = "0.6"`. Gotcha: GitHub scans the entire head commit message for skip keywords, so the descriptive body that mentioned the skip token suppressed the first trigger; an empty clean commit started the run. Doc-only pushes can use a deliberate skip keyword to avoid burning a version.

L19 (fix UI): Replaced the native `AlertDialog`s with an app-styled dialog for the three flow confirmations: the PKG-ready dialog ("Enviar a PS4" / "Seguir navegando"), the SuperPSX-only guard in the browser ("Abrir SuperPSX" / "Cancelar"), and the MainActivity MoCha-offer dialog ("Abrir navegador" / "Cancelar"). New `AppDialogs.showAppDialog(...)` plus layout `dialog_app_action.xml`: dark card (`bg_card`), dimmed backdrop, bottom-anchored card, primary action with `bg_btn_primary`, secondary with `bg_chip`. Labels, callbacks and cancel behavior are unchanged. `import android.app.AlertDialog` removed from `BrowserScreen.kt` and `MainActivity.kt`. Build: `testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL; 15 tests, 0 failures; debug 1,179,368 bytes; release 959,735 bytes.
L20 (fix UI + lifecycle): Browser toolbar now uses vector icons instead of text glyphs: new `ic_back`, `ic_forward`, `ic_reload` drawables and existing `ic_close`; the tab close also uses `ic_close`. All listeners are unchanged (goBack, goForward, reloadOrStop, closeTab). The app dialog layout now uses a bottom-sheet background (`bg_dialog_sheet`, top corners rounded) and the title row includes an icon (`daIcon`, default `ic_plug`; `showAppDialog` accepts an optional `iconRes`). The PKG dialog message is now a single line: `PKG listo: <id> (<n> MB)`. `MainActivity.onDestroy` now closes the relay ServerSocket (`relay?.close(); relay = null`) so destroying the Activity disconnects the local relay; the PS4 download continues independently. Release workflow trigger is now `workflow_dispatch` only (user decided not to publish more releases; last release remains V0.8). Build: `testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL; 15 tests, 0 failures; APKs (debug 1,242,383 bytes; release 962,287 bytes).
L21 (release): The V0.8 release was recreated manually (tag `PKG-BRIDGE-V0.8` existed but the release had been removed). Release body lists changes since V0.7 (fix(ui) vector toolbar icons..., ci(release) stop publishing..., ci(release) exclude skip-token...) and the APK `PKG-BRIDGE-V0.8.apk` (962287 bytes, SHA-256 `8b16c9914879c5f5a11d668d0226695245d9d821404600c231a7670601e9f94b`). It is now the latest release.
L22 (fix UI): Removed the `bg_chip` background from the browser nav/close icon buttons (iconGlyph) so the vector icons (back, forward, reload, close) render like Chrome/Mozilla toolbar glyphs without chip backgrounds. The tab close keeps the tab chip background.
