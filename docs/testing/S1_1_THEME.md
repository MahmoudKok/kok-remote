# S1.1 — Kok Remote theme foundation

## Local font inventory and selection

Source: `C:\Users\mahmoud\Downloads\IBM_Plex_Sans_Arabic,JetBrains_Mono,Space_Grotesk.zip`.
Selected entries were extracted directly into the project; the archive and unused entries were not copied.

| Family | Available in archive | Bundled static upright TTFs |
| --- | --- | --- |
| Space Grotesk | Static 300–700; variable weight TTF | 400 Regular, 500 Medium, 600 SemiBold |
| IBM Plex Sans Arabic | Static 100–700 TTF | 400 Regular, 500 Medium, 600 SemiBold |
| JetBrains Mono | Static 100–800 upright and italic; upright and italic variable TTFs | 400 Regular, 500 Medium |

Eight files under `app/src/main/res/font/`, named with lowercase snake_case. No required fonts are missing.
The selected weights were checked against each font's OS/2 table, rather than inferred only from filenames.
All selected files are static (no `fvar` table). IBM Plex includes Arabic glyphs and GSUB/GPOS shaping tables.
All eight include the English sample glyphs. JetBrains Mono and Space Grotesk do not include Arabic glyphs.

Original, unmodified SIL OFL notices:

- `docs/licenses/fonts/space_grotesk_ofl.txt`
- `docs/licenses/fonts/ibm_plex_sans_arabic_ofl.txt`
- `docs/licenses/fonts/jetbrains_mono_ofl.txt`

The main assets source set includes `docs/licenses`, so the APK also carries these notices under `assets/fonts/`.
Font and license bytes were compared against the original ZIP and the APK entries. No extra fonts or ZIP are packaged.
Fonts load from Android resources; no font provider, network permission, asset downloads, or dependency changes were introduced.

## Central typography API

`KokTypography.kt` owns all font families, weights, styles and the complete Material typography mapping.
It replaces the starter `Type.kt`. Sizes use `sp`, with zero letter spacing and line-height space for Arabic marks.

| Style | Size / line height | Weight |
| --- | --- | --- |
| display | 48 / 64sp | 500 |
| mainHeading | 32 / 48sp | 600 |
| screenTitle | 26 / 40sp | 600 |
| sectionTitle | 20 / 32sp | 500 |
| buttonLabel | 16 / 26sp | 600 |
| body | 15 / 26sp | 400 |
| secondaryBody | 13 / 24sp | 400 |
| technicalLabel | 12 / 22sp | 500, JetBrains Mono |

`terminal` uses 15sp regular mono; `log` uses 13sp regular mono.
For dynamic, translated or mixed text, pass `kokText(value)` to Compose `Text`.
It selects bundled IBM Plex for Arabic runs, marks, punctuation and join controls while inheriting the surrounding weight.
Latin text retains the surrounding Space Grotesk or JetBrains Mono style. This works without API 29-only native fallback APIs.
Pure Arabic text inputs can use `KokTypography.body.copy(fontFamily = KokTypography.arabic)`.
Future editable mixed-language fields need equivalent annotated visual/output transformation; this task adds no production text inputs.

Paragraph direction follows content, and layout direction follows the Android locale. The manifest already enables `supportsRtl`.
Strings are not reversed, and no application-wide LTR override is used. Existing dynamic host names, messages, status and logs use `kokText`.
This does not translate the existing English HID Lab interface. Scripts outside the selected fonts use Android's offline system fallback.
Arabic text inside technical output uses proportional IBM Plex; Latin technical text remains monospace.

## Theme and application integration

`KokColors.kt` replaces `Color.kt` and centralizes the exact required tokens:

- Background `#101114`, Surface `#191B20`, Card `#202228`, ElevatedSurface `#2B2E35`, Border `#363A43`.
- PrimaryText `#F4F5F6`, SecondaryText `#A6ADB8`, OnAccent `#101114`, Brand `#D3FB0D`.
- Home `#D3FB0D`, Presentation `#D5FF3F`, ComputerControl `#00E5FF`, Terminal `#5EF5BE`, ScreenCapture `#FF70B7`.
- Success `#5EF5BE`, Warning `#FFB454`, Error `#FF697E`, Info `#8ED9E6`.

`KokTheme.kt` replaces `Theme.kt`. Use `KokTheme(mode = KokMode.Terminal) { ... }` to switch accents.
Read additional tokens through `KokTheme.colors`; standard Material components receive the matching dark ColorScheme.
Accent surfaces mix 10% accent into Surface; semantic containers mix 12% semantic foreground into Surface.
Modes never change the neutral surfaces or semantic colors. Outlines for interactive controls use SecondaryText;
decorative outlineVariant uses Border. Wallpaper dynamic colors are disabled. Light mode is deferred.

`MainActivity.kt` applies KokTheme and dark system-bar icon styling.
`res/values/themes.xml` and `colors.xml` supply matching native startup/window colors.
`HidLabScreen.kt` changes only text styles, Arabic font spans, and semantic log colors.
Its structure, controls, event handlers and gestures are preserved. Log levels still appear in text as well as color.
Bluetooth controller, HID descriptors, report sender, logging engine, pairing and input behavior were not modified.
`app/build.gradle.kts` adds only the license assets source directory.

## Preview and validation

Open `app/src/debug/java/com/mahmoudkokeh/kokremote/ui/theme/KokThemePreview.kt` in Android Studio.
`KokThemePreview` is debug-only and has English and Arabic RTL / 150% font-scale preview configurations.
Its scrollable gallery includes core tokens, semantic text/containers, every type role, mixed English/Arabic,
technical output, and standard buttons, cards and read-only text fields in all five modes.
Use Interactive Preview to scroll the gallery. No navigation or production preview entry point was added.

Offline build command: `.\gradlew.bat assembleDebug --offline`.
Result: **BUILD SUCCESSFUL** using the existing cached toolchain and dependencies.
APK: `app/build/outputs/apk/debug/app-debug.apk`.

Verified statically: font weight metadata, Latin/Arabic sample coverage, Arabic shaping tables,
exact source-to-APK font/license bytes, no additional packaged fonts, and no packaged ZIP.
No physical-device or emulator rendering, bidi/shaping screenshot comparison, font-scale interaction,
or Bluetooth regression testing was performed. Preview configurations are supplied for visual verification;
successful compilation and font metadata checks do not establish device rendering results.
