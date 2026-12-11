use flutter_rust_bridge::frb;
use unicode_normalization::UnicodeNormalization;
use unicode_normalization::char::is_combining_mark;

/// Lower case without accents, so "beyonce" finds "Beyoncé" (same rule as
/// the Android app's searchKey).
#[frb(sync)]
pub fn search_key(text: String) -> String {
    text.nfd()
        .filter(|c| !is_combining_mark(*c))
        .collect::<String>()
        .to_lowercase()
}

#[cfg(test)]
mod tests {
    #[test]
    fn strips_accents_and_case() {
        assert_eq!(super::search_key("Beyoncé ÉTÉ".into()), "beyonce ete");
    }
}
