use std::path::Path;

use thigh_high_core::cover;

/// Colors as 0xAARRGGBB, ready for Dart's `Color(value)`.
pub struct CoverPalette {
    pub primary: u32,
    pub secondary: u32,
    pub tertiary: u32,
}

fn argb((r, g, b): cover::Rgb) -> u32 {
    0xFF00_0000 | (r as u32) << 16 | (g as u32) << 8 | b as u32
}

/// The embedded cover image (JPEG/PNG bytes), if the file has one.
pub fn cover_art(path: String) -> Option<Vec<u8>> {
    cover::cover_art(Path::new(&path))
}

/// The three main colors of a cover image, as the terminal app picks them.
pub fn cover_palette(image: Vec<u8>) -> Option<CoverPalette> {
    cover::palette(&image).map(|p| CoverPalette {
        primary: argb(p.primary),
        secondary: argb(p.secondary),
        tertiary: argb(p.tertiary),
    })
}

/// The palette used before any cover is known.
pub fn default_palette() -> CoverPalette {
    let p = cover::Palette::default();
    CoverPalette {
        primary: argb(p.primary),
        secondary: argb(p.secondary),
        tertiary: argb(p.tertiary),
    }
}
