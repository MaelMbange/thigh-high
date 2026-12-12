//! Rust side of the Flutter app (mobile/flutter), mainly for iOS.
//!
//! Everything under `api` is exposed to Dart by flutter_rust_bridge; run
//! `flutter_rust_bridge_codegen generate` in mobile/flutter after changing it.

pub mod api;
mod decoder;
mod frb_generated;
mod player;
