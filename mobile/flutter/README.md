# thigh-high — Flutter app (iOS)

A second mobile app, written in Flutter so it can run on iPhone. It sits next
to the native Android app in `mobile/android`, which stays the main Android
app: nothing here replaces it.

The Rust side is `crates/flutter`: it reuses `crates/core` (library, covers,
genre model) and `crates/cast` (broadcasts and jams), and adds an audio engine
(Symphonia + libopus for decoding, cpal for output) because iOS can't play the
Opus files yt-dlp produces. flutter_rust_bridge generates the Dart bindings in
`lib/src/rust`; after changing `crates/flutter/src/api`, run:

    flutter_rust_bridge_codegen generate

`rust_builder` is the cargokit plugin that builds the crate during
`flutter build`.

## Building for iPhone without a Mac

The `iOS` GitHub Actions workflow builds an unsigned `.ipa` on a macOS runner
(Actions tab, or any push touching the Flutter app or the Rust crates). To
install it: Sideloadly on Windows with a free Apple ID (re-install every 7
days), or TestFlight with a paid Apple Developer account.

## Testing in the Linux container

    flutter build linux --debug
    THIGH_HIGH_TEST_AUDIO=<folder with test.opus, test.mp3, ...> cargo test -p thigh_high_flutter

The engine test needs an output device (a PulseAudio null sink works).

Not available on iPhone: downloading from YouTube on the phone itself. Links
are sent to the PC or the Android phone, which download them and send the
tracks back.
