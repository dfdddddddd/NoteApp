# Milestone 11b: reading handwriting on the iPad (plan)

> **Status: built with Google's reader**, 2 January 2027, not yet tried on a real iPad. What is there, what was tested and what is left is in
> [progress.md](../../progress.md#reading-handwriting-on-the-ipad). Below is the plan as it was; what it calls *open* about Google's reader is answered there.

The iPad is to do what an Android tablet does: read what is written with the Pencil, find it with the search, and turn it into
typed text. Now it can only search what an Android device has read.

## What it will do

* **Turn into typed text**, in the lasso's menu, with the text shown before it takes the place of the writing.
* **Search**: handwriting made on the iPad is read in the background, or only when asked, as chosen in the settings.
* English, Czech, German and Slovak. The model of a language is fetched once, about 20 MB by Google's figure, and then reads without a network.
* What was read travels with the note, as it does now.

Not in it: Windows and Linux, and reading two languages in one note.

## Which reader

**Google's ML Kit first, Apple's as the backup.**

| | Google's ML Kit for iOS | Apple's `PKStrokeRecognizer` | Apple's Vision |
|---|---|---|---|
| Reads | The strokes | The strokes, also from a canvas of one's own | A picture of them |
| Czech | Yes | *Open.* Apple says 29 languages and names them only on the device. Its keyboard for handwriting has Czech, its *Copy as text* has not | In Live Text, yes; handwriting *open* |
| Slovak | Yes | *Open*; in none of Apple's lists | Not in the list of Live Text |
| Needs | iPadOS 15.5; the app needs 16 anyway | iPadOS 27 | Nothing new |
| Same readings as on Android | It should: the same maker, though that the models are the same is *open* | No | No |
| Size | Bigger app, and a download for each language | Nothing, it is part of the system | Nothing |
| Goes to Google | Kind of device, the languages chosen, how well it runs. The writing is not on Google's list | Nothing | Nothing |

Google reads all four languages, on every iPad the app is for. Apple's newer reader is simpler and private, but needs iPadOS 27 and
may lack Slovak and Czech. If Google's turns out not to fit, Apple's is next, for the languages it has. Vision comes last.

## What it depends on

* **How Google delivers it.** Only through CocoaPods, version 9.0.0. CocoaPods was to stop taking new versions on 2 December 2026;
  what is there stays. A later version will have to come another way. A Swift package made by others exists, but is not Google's.
* **The build.** The Xcode project is made by XcodeGen. CocoaPods adds a step after it and a workspace, which both workflows have to
  build instead of the project. The memory the release needs is taken by the Kotlin part, which this leaves alone.
* **The simulator.** Google's library has no part for simulators on the newer Macs, where the app is tried now. There the app has to be
  built without it, with a stand-in. The library itself can be tried on GitHub's Intel Mac, in a small test beside the app.
* **What it adds to the app.** The library is 76 MB before linking, for two kinds of processor. What is left of that in the app is *open*;
  the app is 28 MB now.
* **The licence.** Google's own terms, not open source, as on Android.
* **Apple's reader** needs Xcode 27. GitHub has it on Macs with Apple's processor only, and the release is built on an Intel one for its memory.

## How

1. **Try the library by itself.** A small test on the Intel Mac fetches Czech and English and reads a few written lines. Is the text right,
   are `č`, `ř` and `ů` there, how long does it take? The size of the app with and without it. *If this fails, stop and look at Apple's.*
2. **Build it in.** The pod, the workspace, both workflows. Without the library on a simulator.
3. **Connect it.** A reader in Swift, handed to the shared part as the encryption is (`CryptoKitBoxes`). It takes the place of `NoHandwriting` in
   `AppleModule.kt`. Strokes, one clock through a line and the size of the writing go in as in `MlKitRecognizer`. Fetching and deleting models too.
4. **Show what is hidden.** *Turn into typed text* and the languages in the settings (`Features.handwriting`). The search and the storing are there already.
5. **Say so.** DEPENDENCIES.md, KNOWN_ISSUES.md, the README, and in the settings what goes to Google.

## Done when

* Tests: the strokes handed over are those of Android, a model that is missing, a download that fails, a deleted model.
* In the simulator, with the stand-in: every button from the lasso to the typed text, and the settings.
* On the Intel Mac: the real library reads a Czech and an English line.
* On a real iPad, by the owner: how well it reads one's own writing in each language, how quickly, and that a note read on one device
  is found on the other.

## Where this comes from

[ML Kit for iOS](https://developers.google.com/ml-kit/vision/digital-ink-recognition/ios),
[its languages](https://developers.google.com/ml-kit/vision/digital-ink-recognition/base-models),
[its known issues](https://developers.google.com/ml-kit/known-issues),
[what it reports](https://developers.google.com/ml-kit/ios-data-disclosure),
[CocoaPods' plan](https://blog.cocoapods.org/CocoaPods-Specs-Repo/),
[Apple on PencilKit](https://developer.apple.com/videos/play/wwdc2026/203/),
[Apple's lists of languages](https://www.apple.com/ios/feature-availability/),
[Xcode 27 at GitHub](https://blog.github.com/changelog/2026-10-15-xcode-27-runner-image-generally-available/).
The size, the version and the kinds of processor were read from Google's own files.
