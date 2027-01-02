# Languages

The app speaks English, Czech, German, Spanish, Polish, Italian, French, Chinese (simplified), Japanese and Ukrainian. **Settings → Look and layout → Language** offers *Same as the
device* and every language there is a translation for. From Android 13 the same choice is also in
Android's own settings, under the app's *Language*.

## Adding one

For Slovak, say:

1. Copy `androidApp/src/commonMain/composeResources/values/strings.xml` to `androidApp/src/commonMain/composeResources/values-sk/strings.xml`
   and translate what is between the tags. Leave the names, and marks such as `%1$s`, as they are; the
   marks may change places.
2. Add `<locale android:name="sk" />` to `androidApp/src/androidMain/res/xml/locales_config.xml`.
3. Add `"sk"` at the same place in `AppLanguage.OFFERED` (iPad and computers) and in `CFBundleLocalizations` in `iosApp/project.yml`, and copy
   `iosApp/iosApp/en.lproj` to `sk.lproj`: it holds what the iPad says when it asks for the camera or the microphone.
   If numbers or dates in a spreadsheet are written in another way there, add a line to `numberLookFor`.
4. The watch app has a few texts of its own: copy `watchApp/src/main/res/values/strings.xml` to `values-sk/` there too, without `app_name`.
5. Run `./gradlew :androidApp:testDebugUnitTest --tests '*LanguagesTest'`.

Settings then lists the language under its own name.

`LanguagesTest` says what is wrong, by name: a text that is missing, empty or left over, a mark that
got lost, a count without all the forms its language needs. Slovak needs `one`, `few`, `many` and
`other`, as Czech does; German needs `one` and `other`, French, Spanish and Italian also `many`, and Japanese and Chinese only `other`.

The texts called `words_…` are not shown. They are the other words by which the search in Settings
finds a setting, separated by spaces, so put in what a person would type rather than a translation.

## Who translated it

German, Spanish, Polish, Italian, French, Chinese, Japanese and Ukrainian were translated by Claude in January 2027 and have not been read by
anyone who grew up with the language. Corrections go straight into the file. The person is addressed as *du, tú, tu* in German, Spanish and
Italian, as *vous* and *ви* in French and Ukrainian.

## Writing new text

- A new text needs a translation in **every** language, or `LanguagesTest` fails.

- In a composable, `stringResource(Res.string.…)`. Anywhere else - view models, exports, recordings -
  `appText(Res.string.…)`, and `appCount(Res.plurals.…, n)` for a number of something.
- Text written into the code would stay English everywhere, so `LanguagesTest` fails on it. The few
  that are really not shown are listed there.
- The shared core has no resources. It either says *which* problem it was (`PageRange.Problem`) or
  gives a name in English that `language/CoreNames.kt` looks up (paper colours, templates).

## What does not change with the language

- Your notes, folders and own templates. Starter text of a built-in template is in the app's language
  at the moment the page is made, and is ordinary text from then on.
- The language your **handwriting** is read in, which has its own setting under Handwriting: English, Czech, German or Slovak.
- Names of the `.inknote` copies beside the notes: an untitled one stays `Untitled note`, because
  renaming files when a setting changes would be worse.
