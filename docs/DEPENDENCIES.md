# Dependencies and licences

The project itself is under the [Noncommercial Shared Source License 1.0.0](../LICENSE), with
[an agreement](../COMMERCIAL.md) for commercial use; its author also sells it. So whatever it depends on has to allow
selling, and must not ask for the project's own code to be open. Everything it currently
depends on is Apache-2.0 or public domain, so the whole build is redistributable with no
restrictions beyond attribution.

Versions are pinned in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml).

## In use now

| Dependency | Version | Licence | Why |
|---|---|---|---|
| [Kotlin](https://github.com/JetBrains/kotlin) stdlib + Multiplatform | 2.2.21 | Apache-2.0 | Language and the shared-core toolchain. |
| [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) (json) | 1.9.0 | Apache-2.0 | JSON for the manifest, snapshot, settings and the typed value objects. Operation and field-value codecs are hand-written on top of its `JsonElement` tree, so unrecognised shapes survive a round trip. |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 1.10.2 | Apache-2.0 | Structured concurrency; `StateFlow` for observable settings and UI state. |
| [Okio](https://github.com/square/okio) | 3.18.2 | Apache-2.0 | Multiplatform filesystem and buffers. The reason the shared core needs no `expect`/`actual` for I/O, and its `FakeFileSystem` is what makes the format tests fast and deterministic. |
| [SQLDelight](https://github.com/sqldelight/sqldelight) | 2.1.0 | Apache-2.0 | Typed SQL for the library index, with Android and JDBC drivers from one schema. |
| [Koin](https://github.com/InsertKoinIO/koin) | 4.1.1 | Apache-2.0 | Dependency injection, small enough not to need code generation. |
| [AndroidX Core](https://developer.android.com/jetpack/androidx) (`core-ktx`) | 1.18.0 | Apache-2.0 | Platform conveniences. Held at 1.18 because 1.19 requires compileSdk 37 and AGP 9. |
| [AndroidX Activity](https://developer.android.com/jetpack/androidx) (`activity-compose`) | 1.12.4 | Apache-2.0 | Compose host activity, edge-to-edge, predictive back. |
| [AndroidX Lifecycle](https://developer.android.com/jetpack/androidx) | 2.10.0 | Apache-2.0 | `ViewModel` and its Compose integration. |
| [Jetpack Compose](https://developer.android.com/jetpack/compose) (BOM) | 2025.12.01 | Apache-2.0 | UI toolkit: `ui`, `material3`. |
| [Android Gradle Plugin](https://developer.android.com/build) | 8.13.2 | Apache-2.0 | Build. |
| [Gradle](https://gradle.org) | 8.14.3 | Apache-2.0 | Build, via the committed wrapper. |
| SQLite | bundled with Android | Public domain | Storage engine behind SQLDelight. |
| [Material Symbols](https://github.com/google/material-design-icons) Rounded, weight 400 (paths from `@material-symbols/svg-400` 0.51.0) | fetched 2026-12 | Apache-2.0 | Every icon in the app, copied as path data into `androidApp/src/commonMain/composeResources/drawable/ic_*.xml`. Not a dependency - no artifact is resolved and nothing is linked. See below. |

### The watch (milestone 14c)

| Dependency | Version | Licence | Why |
|---|---|---|---|
| Google Play services `play-services-wearable` | 20.0.1 | Google's own ([Android SDK terms](https://developer.android.com/studio/terms.html)), free of charge, not open source | The Wearable Data Layer, the only way from a phone to its watch that works with the app closed. In the phone app and the watch app. |
| Google Play services `play-services-code-scanner` | 16.1.0 | Google's own ([ML Kit terms](https://developers.google.com/ml-kit/terms)), free of charge, not open source | Reads the QR code of an invitation on Google's own screen, so the app needs no permission for the camera. The picture stays on the device. Without Play services an invitation is pasted. |
| [Compose for Wear OS](https://developer.android.com/jetpack/androidx/releases/wear-compose) (`compose-foundation`, `compose-material3`) | 1.6.2 | Apache-2.0 | The list on a round screen, swiping back, the bezel. Only in the watch app. 1.7 needs compileSdk 37 and a newer build plugin. |

### Shared screens, and Windows and Linux

| Dependency | Version | Licence | Why |
|---|---|---|---|
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) (runtime, foundation, ui, resources) | 1.10.0 | Apache-2.0 | The same screens on every system. On Android it is Google's own Compose underneath. |
| Compose Multiplatform `material3` | 1.9.0 | Apache-2.0 | As above. |
| JetBrains `lifecycle` (viewmodel, runtime) | 2.9.6 | Apache-2.0 | View models outside Android. |
| [ZXing](https://github.com/zxing/zxing) `core` | 3.5.3 | Apache-2.0 | Makes the QR code of an invitation, on Android and on a computer. |
| [Skiko](https://github.com/JetBrains/skiko) / Skia | 0.9.37.3 | Apache-2.0 / BSD-3-Clause | Draws on a computer. Comes with Compose Multiplatform. |
| `kotlinx-coroutines-swing` | 1.10.2 | Apache-2.0 | The window's thread. |
| [Apache PDFBox](https://pdfbox.apache.org) | 3.0.5 | Apache-2.0 | Reads, draws and writes PDFs on a computer. |
| `jbig2-imageio` | 3.0.4 | Apache-2.0 | One kind of picture found in scanned PDFs. |
| `sqldelight-sqlite-driver`, with [sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) | 2.1.0 | Apache-2.0 | The library's list on a computer. |
| [JNA](https://github.com/java-native-access/jna) (`jna-platform`) | 5.18.1 | Apache-2.0 (or LGPL-2.1, at our choice) | Asks Windows to encrypt the sign-in. |
| `kotlinx-serialization-json` | 1.9.0 | Apache-2.0 | Reads what Google and Microsoft answer. Already used by the core. |
| OpenJDK, put into the package | 21 | GPL-2.0 with the Classpath Exception | Runs the app. The exception is what allows an app under any licence to ship with it. |

The try-out Windows folder also has Microsoft's C++ runtime files, which Microsoft allows to be passed on with an app.

### The server for writing together

In the module `server`, and with it in the computers' app and in the Android app.

| Dependency | Version | Licence | Why |
|---|---|---|---|
| `ktor-server-cio`, `ktor-server-websockets` | 3.3.3 | Apache-2.0 | Listens for the devices and passes on what they send. |

### iPad and iPhone

| Dependency | Version | Licence | Why |
|---|---|---|---|
| `ktor-client-darwin` | 3.3.3 | Apache-2.0 | Requests to the clouds, by the system's own networking. |
| `sqldelight-native-driver`, with [SQLiter](https://github.com/touchlab/SQLiter) | 2.1.0 | Apache-2.0 | The library's list, in the system's own SQLite. |
| [XcodeGen](https://github.com/yonaskolb/XcodeGen) | newest | MIT | Makes the Xcode project from `iosApp/project.yml`. A tool only, nothing of it is in the app. |

PDF, sound, camera, Face ID, encryption and sign-in are by Apple's own libraries, which come with the system.

### Test-only

| Dependency | Version | Licence |
|---|---|---|
| `kotlin-test` | 2.2.21 | Apache-2.0 |
| `okio-fakefilesystem` | 3.18.2 | Apache-2.0 |
| `kotlinx-coroutines-test` | 1.10.2 | Apache-2.0 |
| `sqldelight-sqlite-driver` (JDBC) | 2.1.0 | Apache-2.0 |
| [JUnit 4](https://github.com/junit-team/junit4) | 4.13.2 | EPL-1.0 | — the runner Robolectric needs. Test-only, never shipped. |
| [Robolectric](https://github.com/robolectric/robolectric) | 4.13 | Apache-2.0 | — real `android.*` classes on the JVM. See below. |
| `org.robolectric:android-all-instrumented` | 14-robolectric-10818077-i6 | Apache-2.0 | — the instrumented Android runtime Robolectric runs against. |
| `androidx.compose.ui:ui-test-junit4` | via BOM | Apache-2.0 | — drives the real composables on the JVM under Robolectric. Added after two device reports whose causes were both in Compose wiring that nothing here could see. |
| [Accessibility Test Framework](https://github.com/google/Accessibility-Test-Framework-for-Android) | 4.1.1 | Apache-2.0 | — Google's checks for names and touch targets, run on every screen. Test-only, never shipped. |
| `androidx.compose.ui:ui-test-manifest` | via BOM | Apache-2.0 | — the activity the test rule hosts the composition in. `debugImplementation`, so it is never in a release build. |

### Why Robolectric, and the one piece of build plumbing it needed

Four of the five defects reported against milestone 2 were in the Android input and layout code,
which had no tests because there is no device or emulator in this build environment. That was the
wrong conclusion: the bugs were decisions about pointer events, not pixels, and Robolectric
provides real `MotionEvent`s on the JVM. Milestone 3 added 38 tests on that basis.

Robolectric normally downloads its Android runtime jar *itself*, from inside the test JVM, the
first time a test runs. That needs network access at test time and fails in a sandbox. So the jar
is declared as an ordinary Gradle dependency (`androidRuntimeForTests` in
`androidApp/build.gradle.kts`), staged into the build directory, and handed to Robolectric through
its offline mode. Tests are pinned to `sdk = 34`, the newest this Robolectric supports, while the
app targets 36.

Note the licence: **JUnit 4 is EPL-1.0, not Apache-2.0.** It is a test-only dependency and is never
packaged into the APK, so it does not affect what the app can be distributed under - but it is the
first dependency in the project that is not Apache-2.0 or public domain, which is worth knowing
before anything else is added.

### Native graphics mode, and what it made testable

Robolectric's default `Paint` is a stub: it reports every glyph as zero wide and every font metric
as zero. Milestone 4's first full run of the text tests failed four assertions for that one reason,
and they would all have passed *vacuously* if they had been written more loosely — every caret
landing at offset zero satisfies a test that only checks the caret moved somewhere.

`@GraphicsMode(GraphicsMode.Mode.NATIVE)` gives real Skia text measurement, and it works offline
with the runtime already staged, so it needed no new dependency and no network access. With it, the
glyph-metrics seam, the layout engine against a real font, and hit-testing are all testable here
rather than only on a device — including the one hazard the shared code cannot catch, which is that
`Paint` measures ascent *upwards as a negative number* while the engine wants it positive.

It is used only on the text test classes. The ink tests run in the default mode, where they do not
need it. It is slower, and worth knowing that it also means the *ordinary* Compose rendering path
could be tested this way, which milestone 3 said was impossible and which has not been done.
### Why icons are copied rather than depended on

The icons are path data from Google's Material Symbols Rounded set, one small vector drawable each,
with the symbol's name and the licence in a comment at the top of the file.

The alternative was `androidx.compose.material:material-icons-extended`. It was not taken: it carries
several thousand icons for the sake of under a hundred, it is an older drawing of them, and it is frozen
upstream. Its small sibling, `material-icons-core`, was used until milestone 9b and is gone now that
one family covers the whole app.

The cost is that they do not update, and that another icon is a small manual job rather than one
import. The licence requires attribution, which the comments and this row provide.

One icon is **not** from that set: `ic_pane_split.xml`, the split-pane glyph milestone 5 needed, is
two rectangles written by hand. The frozen Material set has no split glyph, and two bars is simple
enough geometry that drawing it here is honest where hand-writing a real glyph's curves from memory
would not be. Its comment says so.

## Milestone 6: nothing added

Images, scanning, sticky notes, PDF import and templates added **no dependency**. What it uses
instead, and why:

| Need | Used | Why not a library |
|---|---|---|
| Content hash for asset names | Okio's `ByteString.sha256()` (already a dependency) | Nothing to add. |
| Showing a PDF page | `android.graphics.pdf.PdfRenderer`, part of Android (API 21+) | A bundled PDF engine (PDFium, MuPDF) adds native code for every architecture shipped - sizes not measured here - and MuPDF is AGPL-licensed, which the project's Apache-2.0 choice would have to be weighed against. `PdfRenderer` renders pages and nothing else: no text selection, no links, no forms. That is enough to mark a PDF up; it is not enough for a PDF *reader*, and this is where it would be revisited. |
| Camera | The system camera app, through `ActivityResultContracts.TakePicture` | Needs no `CAMERA` permission and no camera library. The cost is that photo quality is whatever the device's camera app gives. |
| Photo orientation | `android.media.ExifInterface` (framework) | Reading one tag. |
| Finding and flattening a page | Our own code in `core/scan` | OpenCV (Apache-2.0) would do this and much more, at the cost of its native libraries in every architecture shipped (not measured here). ML Kit's document scanner is better still but is proprietary, needs Google Play services, and cannot be tested here. You chose our own; the cost is that it is plainer than either. |

## Added in milestone 7

| Dependency | Licence | Used for | Cost |
|---|---|---|---|
| [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) 2.0.27.0 (`com.tom-roush:pdfbox-android`) | Apache-2.0 | One job: laying a note's marks over the *original* pages of an annotated PDF (`PdfOriginalMerger`). | The artifact is **3.2 MB**. Its BouncyCastle dependency (about **11 MB** of jars; MIT-style licence) is **excluded** in `androidApp/build.gradle.kts` - it exists to open encrypted PDFs, which `PdfRenderer` refuses, so one never reaches a note. The build does no code shrinking, so these are unshrunk figures; the APK has not been built or measured. It is a port with known quirks: its page import mishandled rotated pages (worked round and tested) and it needs `PDFBoxResourceLoader.init` before fonts. |

Everything else about export is code in this repository: the Word writer (`DocxExporter`), the plan
for which rectangles of a page go on which sheet (`ExportPlanner`), and the PDF *pages*, which
Android's own `PdfDocument` writes.

**Alternatives weighed for the annotated PDF:** flatten the original to a picture (no new library,
but its text and vector lines are lost and the file is larger) - the option you passed over; a
PDF-writing library for *everything* (PdfBox can draw paths and text, but then the screen's painters
could not be reused, and fonts would have to be embedded by hand).

## Added in milestone 8

| Dependency | Licence | Used for | Cost |
|---|---|---|---|
| [ML Kit Digital Ink Recognition](https://developers.google.com/ml-kit/digital-ink-recognition) 18.1.0 (`com.google.mlkit:digital-ink-recognition`) | **Proprietary** ([ML Kit terms](https://developers.google.com/ml-kit/terms)) | Reading handwriting, on the device. Used in one file, `MlKitRecognizer`, behind `HandwritingRecognizer`. | The library is **11.9 MB**; each language's model is a separate download (about 20 MB, Google's figure) fetched only when the person switches recognition on. Needs Google Play services. **Never run here** - compiled against its real API only. |
| [ML Kit Digital Ink Recognition for iOS](https://developers.google.com/ml-kit/vision/digital-ink-recognition/ios) (`GoogleMLKit/DigitalInkRecognition` 9.0.0, through CocoaPods), added in milestone 11b | **Proprietary** ([ML Kit terms](https://developers.google.com/ml-kit/terms)). It brings along, all Apache-2.0 unless said otherwise, GoogleDataTransport, GoogleToolboxForMac, GoogleUtilities, GTMSessionFetcher, PromisesObjC, nanopb (zlib licence) and SSZipArchive (MIT), and Google's own MLKitCommon and MLKitMDD | The same on the iPad. Used in one file, `GoogleInk.swift`, behind `InkReader`. | About **10 MB** more to download and 34 MB more once installed, measured on an app with nothing else in it; each language's model is fetched once (about 20 MB, Google's figure). Needs iPadOS 15.5. Run on a Mac with the real models, not yet on an iPad. |

Everything else in milestone 8 is our own code: search, stroke grouping, time tracking, the audio
sync, and the recorder and player, which are the platform's `MediaRecorder` and `MediaPlayer`.

## Added in milestone 9: sync

| Dependency | Licence | Used for | Cost |
|---|---|---|---|
| [Ktor](https://github.com/ktorio/ktor) client 3.3.3, with its OkHttp engine in the app | Apache-2.0 | Every request to Google Drive, OneDrive and a NAS. The storages are shared code (`core/sync/cloud`) and are tested against stand-in servers with Ktor's mock engine. | WebDAV for a NAS needed no other library: its lists are read by our own code (`DavListing`). |
| [WorkManager](https://developer.android.com/jetpack/androidx/releases/work) 2.11.2 | Apache-2.0 | One more sync after the app is left, once the network allows it. | |
| `com.google.android.gms:play-services-auth` 22.0.0 | **Proprietary** ([Google APIs terms](https://developers.google.com/terms), [Android SDK licence](https://developer.android.com/studio/terms.html)) | Signing in to Google Drive. Used in one file, `GoogleDriveProvider`, behind `CloudProvider`. | Needs Google Play services on the device; without them the other storages still work. Google does not allow its sign-in page inside an app, and this is its supported way on Android. |
| `kotlinx-coroutines-play-services` | Apache-2.0 | Waiting for the above. | |
| [AppAuth for Android](https://github.com/openid/AppAuth-Android) 0.11.1 | Apache-2.0 | Signing in to OneDrive in the browser. Used in one file, `OneDriveProvider`. | Chosen over Microsoft's MSAL (MIT): it is small, works with any service that speaks OAuth, and needs no signature hash in the manifest. |

The five cloud and sync icons are Material Symbols (Apache-2.0), like the others.

Everything else is our own code: what is sent, merging, folding, retrying, and encrypting the OneDrive
sign-in with a key in the Android Keystore.

## Added in milestone 9: locked notes

No library. The fingerprint uses Android's own `BiometricPrompt` and Keystore; `androidx.biometric` (Apache-2.0)
would add support for versions before Android 10, which the app does not run on. The encryption (AES-256-GCM, PBKDF2-HMAC-SHA256, HMAC-SHA256) is the platform's own `javax.crypto`,
behind the `Crypto` interface.

| Taken from | Licence | Used for |
|---|---|---|
| The English and Czech word lists of [BIP-39](https://github.com/bitcoin/bips/tree/master/bip-0039) | MIT | The recovery code. Unchanged, in one file, `Bip39Words.kt`; a test compares their fingerprints. |

## Added in milestone 8b: the network for handwritten maths

No library: the network is run by our own code (`SymbolModel`). It was trained for this app, from the data below only; the full record is
[`ATTRIBUTION.md`](../androidApp/src/androidMain/assets/maths/ATTRIBUTION.md), which is in the app beside the network, and the notice it asks for is at Settings ▸ About.

| Data | Licence | Used for |
|---|---|---|
| HWRT database of handwritten symbols (Martin Thoma) | ODbL 1.0 | Training |
| [detexify-data](https://github.com/kirel/detexify-data) (Daniel Kirsch) | ODbL 1.0 | Training, for signs with few samples |
| UJI Pen Characters, version 2 (Prat, Castro, Llorens, Marzal, Vilar) | CC BY 4.0 | Training, letters and digits |

150 of the drawings are in `core/src/jvmTest/resources/maths/symbols-check.json`, for the tests. That file is an extract of these data and
stays under their licences; it is not in the app. Whether the ODbL's share-alike reaches a trained network is not settled. **Have it looked at before NoteApp is sold.**

## Deliberately not used

| | Why not |
|---|---|
| A navigation library | Milestone 5 built the thing it would have had to model: a *tree* of panes, each holding a strip of tabs, restored from a file on launch (`core/workspace`). The libraries that come closest model a stack of screens, which is what this deliberately is not — there is no back stack, and "where am I" is one serialisable value rather than a navigation state. Adopting one would have meant tearing it out. |
| `java.util.zip` for the `.inknote` container | The container is hand-written instead, which is the one place the "prefer a library" rule is knowingly broken. A note exported on one device must open **identically** on another, and later milestones add iOS and Windows; letting each platform's zip implementation pick its own compression level, entry order and metadata would break the deterministic packaging that sync depends on. The format is small, frozen and fully specified. `java.util.zip` *is* used for the DEFLATE stream itself, behind an interface. |
| `material-icons-extended` | See above: an older, frozen drawing of the same icons, and thousands of them. |
| `kotlinx-datetime` | Only epoch milliseconds are needed, and the library's `Instant` is mid-migration into `kotlin.time`. A one-method `Clock` interface avoids the churn. |
| Apache POI for DOCX | Far too heavy for a device. Milestone 7 generates OOXML directly in shared code (`DocxExporter`), checked with python-docx and LibreOffice. |

## Planned, with licences checked in advance

Nothing here is a dependency yet. Listed so the licence position is known before the work starts.

| Dependency | Milestone | Licence | Note |
|---|---|---|---|
| `androidx.ink` | **deferred** | Apache-2.0 | 1.1.0-alpha11 investigated in detail during milestone 2 and **not adopted** — see below. Would bring `graphics-core` and `input-motionprediction` transitively. |
| `androidx.graphics:graphics-core` | **1.0.4, added** | Apache-2.0 | Front-buffered low-latency rendering. **Added on this branch** and used with our own renderer (`LowLatencyInkSurface`), not with `androidx.ink`. Stable (1.0.x, not alpha). Brings no new Java dependencies — its four are already in the build — but it **is** partly native: `libgraphics-core.so`, 104–219 KB per ABI, ~0.7 MB across all four in a debug APK. |
| `androidx.input:input-motionprediction` | deferred | Apache-2.0 | Hardware-aware motion prediction. A shared-code predictor is in place meanwhile. |
| Android `PdfRenderer` | 6 | Apache-2.0 | Platform API; no dependency added. |
| **ML Kit Digital Ink Recognition** | 8 | **Proprietary** ([ML Kit terms](https://developers.google.com/ml-kit/terms)) | **One of two non-free dependencies**, with `play-services-auth` above. On-device, no network, but not open source. Isolated behind a `HandwritingRecognizer` interface so a build without it is a configuration change, not a fork — which matters for the desktop target where ML Kit does not run at all. |

## The `androidx.ink` decision

Milestone 2 was expected to adopt `androidx.ink`. The artifacts were pulled and the API read rather
than assumed: it is real and capable, `InProgressStrokesView` performs the front-buffered rendering
itself, and it pulls in `graphics-core` and `input-motionprediction` transitively. So the spec's
plan is sound and the dependency is licence-clean.

It was **not** added, because the parts of it that matter cannot be verified without a device: it is
native-backed and alpha, its in-progress renderer would have to be visually matched to ours to avoid
the stroke changing at the moment of hand-off, and its `StockBrushes` cover four of our seven pens.
Adding several megabytes of unverifiable native code to the most latency-sensitive path in the app
was the wrong trade to make blind.

The full reasoning and three options for closing the gap are in
[§4 of the milestone 2 record](milestones/M2-ink-engine.md#4-the-one-real-gap-low-latency-rendering).
Nothing about the decision is irreversible: strokes are stored engine-neutrally, and the live
preview is already separate from committed rendering.

### What this branch did instead

`graphics-core` alone was added, and the front buffer is driven by **our** renderer — the option
that keeps the one property the hand-off risk came from: *the same geometry code draws the live
stroke and the committed stroke*, so there is nothing to visually match and nothing to change at
commit. It is also the smaller dependency of the two, and stable rather than alpha.

Worth being straight about one thing: `androidx.ink` was partly faulted for being native-backed, and
`graphics-core` has native code too. The difference is size and maturity, not purity — a ~200 KB
stable buffer-management library whose Kotlin surface we drive, against a multi-megabyte alpha
rendering engine that would own the appearance of the ink itself. The second is the one that could
not be verified without a device.

`androidx.ink` remains deferred rather than rejected. If a device shows our renderer is not fast
enough, adopting it is still a contained change, and this branch exists precisely so the comparison
can be made on hardware. See [the branch record](milestones/M2b-front-buffered-ink.md).

## One place this went the other way: writing `.xlsx`

The rule on this list is "prefer a well-maintained library". Exporting a table as a spreadsheet is
the one place in the project where it was not followed, and this is the argument.

The usual library is **Apache POI** (Apache-2.0, so the licence is not the problem). It is tens of
megabytes with a stack of transitive dependencies, it is JVM-only rather than multiplatform, and it
would be carried by every user of a note app in order to write a grid of strings. An `.xlsx` is a
zip of five small XML parts; what is needed here is one sheet of inline strings. `XlsxWriter` is
about a hundred lines of core code with no dependency at all, and it is read back in its tests by
`java.util.zip` — the same question Excel asks of the archive.

The honest cost is that nothing has opened one of these files in Excel yet; KNOWN_ISSUES says so,
and names the two likely culprits if a reader refuses it. If one does, adopting POI behind the same
`XlsxWriter.write` call is a contained change.

Reading `.xlsx` and `.pptx` files goes the same way, in `core/office`. POI would have the same cost, and does not run on an
iPad at all. Added is a small reader of XML, for Kotlin has none that is the same on every platform; the zip and its
packing were there already. It acts on no document type and looks at sizes before it unpacks, so a
file made to do harm cannot open other files or fill the memory.

## Checking this list

```bash
./gradlew :androidApp:dependencies --configuration releaseRuntimeClasspath
./gradlew :core:dependencies
```

If you add a dependency, add a row here in the same commit, with its licence. A dependency whose
licence does not allow that (GPL, AGPL, SSPL, or a licence forbidding redistribution)
must not be added — it would make the published build undistributable.
