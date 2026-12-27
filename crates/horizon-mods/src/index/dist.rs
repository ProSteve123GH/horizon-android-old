//! The mod registry's signed list (`registry.json`): the small envelope that
//! says where the index is served and pins it by SHA-256, so the index can
//! live in a content-addressed store instead of one GitHub Pages file.
//!
//! The list is a JSON envelope `{"payload": "<base64>", "signatures": [...]}`.
//! Its payload says where objects are served (`bases`), that it is the
//! registry's list (`role`), its `format` (2), and the index's `sha256` and
//! `size`.
//!
//! Signatures are NOT checked here yet: checking them is a follow-up in
//! `horizon-release-sign`. Today's trust model is the SHA-256 pin in this list
//! plus the per-file checks of [`crate::index::check_file`], the same as the
//! plain index fetch this replaces, which trusted TLS alone.
use crate::index::Index;
use sha2::{Digest, Sha256};
use std::{fs, io::Read};

/// The largest signed list this build reads.
pub const MAX_LIST: u64 = 1 << 20;
/// The largest index this build reads.
pub const MAX_INDEX: u64 = 16 << 20;

/// The index's size and SHA-256, as the list pins it.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Pin {
    pub sha256: String,
    pub size: u64,
}

/// A parsed signed list.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct List {
    /// Where objects are served, as templates with `{tag}` and `{file}`.
    pub bases: Vec<String>,
    /// The list's epoch and sequence number: 0 when it names none. Parsed but
    /// not enforced yet: the rollback checks come with signature verification
    /// (`horizon-release-sign`).
    pub epoch: u64,
    pub seq: u64,
    pub index: Pin,
}

impl List {
    /// Parses an envelope's text and checks what a reader relies on: the
    /// registry's role and format, `https://` bases, and a lowercase hex
    /// SHA-256 with a size for the index.
    pub fn parse(text: &str) -> Result<List, String> {
        let value: serde_json::Value =
            serde_json::from_str(text).map_err(|e| format!("not a mod registry list: {e}"))?;
        let encoded = value["payload"]
            .as_str()
            .ok_or_else(|| "the mod registry list has no payload".to_string())?;
        let payload: serde_json::Value = serde_json::from_slice(&decode(encoded)?)
            .map_err(|e| format!("the mod registry list's payload: {e}"))?;
        if payload["format"].as_u64() != Some(2) {
            return Err(format!(
                "the mod registry list is format {}; this build reads 2",
                payload["format"]
            ));
        }
        if payload["role"].as_str() != Some("registry") {
            return Err(format!(
                "the mod registry list is for {:?}, not the registry",
                payload["role"]
            ));
        }
        let bases: Vec<String> = match payload["bases"].as_array() {
            Some(list) => list
                .iter()
                .map(|b| {
                    b.as_str().map(str::to_owned).ok_or_else(|| {
                        "the mod registry list has a base that isn't text".to_string()
                    })
                })
                .collect::<Result<_, _>>()?,
            None => Vec::new(),
        };
        if bases.is_empty() {
            return Err("the mod registry list names nowhere to fetch from".into());
        }
        for base in &bases {
            check_base(base)?;
        }
        let sha256 = payload["index"]["sha256"].as_str().unwrap_or_default();
        let is_hex = sha256.len() == 64
            && sha256
                .bytes()
                .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b));
        if !is_hex {
            return Err(format!("{sha256:?} is not a lowercase hex SHA-256"));
        }
        let size = payload["index"]["size"].as_u64().unwrap_or(0);
        if size == 0 || size > MAX_INDEX {
            return Err(format!(
                "the index's size {size} is not 1 byte to {} MiB",
                MAX_INDEX >> 20
            ));
        }
        Ok(List {
            bases,
            epoch: payload["epoch"].as_u64().unwrap_or(0),
            seq: payload["seq"].as_u64().unwrap_or(0),
            index: Pin {
                sha256: sha256.to_owned(),
                size,
            },
        })
    }

    /// Where the index is: the first base filled in with the index object's
    /// hash, when it is an `https://` address without whitespace.
    pub fn index_url(&self) -> Result<String, String> {
        for base in &self.bases {
            let url = fill(base, "objects", &self.index.sha256);
            if url.starts_with("https://") && !url.chars().any(char::is_whitespace) {
                return Ok(url);
            }
        }
        Err("the mod registry list names no https:// place for its index".into())
    }

    /// Whether `bytes` is the index the list pins: its size and SHA-256.
    pub fn check(&self, bytes: &[u8]) -> Result<(), String> {
        if bytes.len() as u64 != self.index.size {
            return Err(format!(
                "the index is {} bytes, the registry list says {}",
                bytes.len(),
                self.index.size
            ));
        }
        if super::hex(&Sha256::digest(bytes)) != self.index.sha256 {
            return Err("the index's SHA-256 isn't the one the registry list pins".into());
        }
        Ok(())
    }
}

/// `template` with its `{tag}` and `{file}` placeholders filled in.
pub fn fill(template: &str, tag: &str, file: &str) -> String {
    template.replace("{tag}", tag).replace("{file}", file)
}

/// A payload's base64, in the alphabets a writer may have used.
fn decode(text: &str) -> Result<Vec<u8>, String> {
    use base64::Engine as _;
    use base64::engine::general_purpose::{STANDARD, URL_SAFE, URL_SAFE_NO_PAD};
    STANDARD
        .decode(text)
        .or_else(|_| URL_SAFE.decode(text))
        .or_else(|_| URL_SAFE_NO_PAD.decode(text))
        .map_err(|_| "the mod registry list's payload isn't base64".to_string())
}

/// One base: an `https://` address with a host, no whitespace or user name,
/// and a `{file}` placeholder.
fn check_base(url: &str) -> Result<(), String> {
    let rest = match url.strip_prefix("https://") {
        Some(rest) if !rest.is_empty() => rest,
        _ => return Err(format!("{url:?} is not an https:// address")),
    };
    if url.chars().any(char::is_whitespace) {
        return Err(format!("{url:?} has whitespace"));
    }
    if rest.split('/').next().unwrap_or_default().contains('@') {
        return Err(format!("{url:?} has a user name"));
    }
    if !url.contains("{file}") {
        return Err(format!("{url:?} has no {{file}} placeholder"));
    }
    Ok(())
}

/// Reads the index at `at`: a local file or a plain index at an `https://`
/// address as they are, or a signed list's address, whose index is fetched
/// from the base it names and checked against its pin. Returns the index and
/// the text it was read from (what a caller keeps in its cache).
///
/// `get` downloads at most its second argument's bytes from an address.
pub fn load(
    at: &str,
    get: &dyn Fn(&str, u64) -> Result<Vec<u8>, String>,
) -> Result<(Index, String), String> {
    if !at.starts_with("https://") {
        let path = at.strip_prefix("file://").unwrap_or(at);
        let mut file = fs::File::open(path).map_err(|e| format!("{path}: {e}"))?;
        let mut bytes = Vec::new();
        file.by_ref()
            .take(MAX_INDEX.saturating_add(1))
            .read_to_end(&mut bytes)
            .map_err(|e| format!("{path}: {e}"))?;
        if bytes.len() as u64 > MAX_INDEX {
            return Err(format!("{path} is larger than {MAX_INDEX} bytes"));
        }
        let text = String::from_utf8(bytes)
            .map_err(|_| "the mod registry index isn't text".to_string())?;
        return Ok((Index::parse_local(&text)?, text));
    }
    let bytes = get(at, MAX_INDEX)?;
    let text =
        String::from_utf8(bytes).map_err(|_| "the mod registry index isn't text".to_string())?;
    // An envelope has a top-level payload; anything else is the plain index
    // both readers had before.
    let envelope = serde_json::from_str::<serde_json::Value>(&text)
        .ok()
        .is_some_and(|value| value.get("payload").is_some());
    if !envelope {
        return Ok((Index::parse(&text)?, text));
    }
    if text.len() as u64 > MAX_LIST {
        return Err(format!(
            "the mod registry list is larger than {MAX_LIST} bytes"
        ));
    }
    let list = List::parse(&text)?;
    let url = list.index_url()?;
    let index = get(&url, list.index.size.saturating_add(1))?;
    list.check(&index)?;
    let text =
        String::from_utf8(index).map_err(|_| "the mod registry index isn't text".to_string())?;
    Ok((Index::parse(&text)?, text))
}

/// [`load`] of `list`, else of the plain index at `legacy`: a registry that
/// hasn't published its list yet still works, and the legacy error is the one
/// a caller reads.
pub fn load_or_legacy(
    list: &str,
    legacy: &str,
    get: &dyn Fn(&str, u64) -> Result<Vec<u8>, String>,
) -> Result<(Index, String), String> {
    match load(list, get) {
        Ok(index) => Ok(index),
        Err(_) => load(legacy, get),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The registry's sample index, the bytes every pin here is made from.
    fn fixture() -> &'static str {
        include_str!("../../tests/index/index-v1.json")
    }

    fn pin() -> Pin {
        Pin {
            sha256: crate::index::sha256(fixture().as_bytes()),
            size: fixture().len() as u64,
        }
    }

    fn payload() -> serde_json::Value {
        serde_json::json!({
            "format": 2,
            "role": "registry",
            "bases": ["https://example.test/mods/{tag}/{file}"],
            "epoch": 7,
            "seq": 42,
            "index": { "sha256": pin().sha256, "size": pin().size },
        })
    }

    /// The envelope around `payload`, as `registry.json` writes it.
    fn envelope(payload: serde_json::Value) -> String {
        use base64::Engine as _;
        let encoded = base64::engine::general_purpose::STANDARD.encode(payload.to_string());
        serde_json::json!({ "payload": encoded, "signatures": [] }).to_string()
    }

    #[test]
    fn parses_a_list() {
        let list = List::parse(&envelope(payload())).unwrap();
        assert_eq!(list.bases, ["https://example.test/mods/{tag}/{file}"]);
        assert_eq!((list.epoch, list.seq), (7, 42));
        assert_eq!(list.index, pin());
        assert_eq!(
            list.index_url().unwrap(),
            format!("https://example.test/mods/objects/{}", pin().sha256)
        );
    }

    #[test]
    fn parses_a_url_safe_payload_and_defaults_epoch_seq() {
        use base64::Engine as _;
        let mut payload = payload();
        payload["epoch"] = serde_json::Value::Null;
        payload["seq"] = serde_json::Value::Null;
        // URL_SAFE_NO_PAD: no padding, and '-'/'_' for '+'/'/'.
        let encoded = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(payload.to_string());
        let text = serde_json::json!({ "payload": encoded }).to_string();
        let list = List::parse(&text).unwrap();
        assert_eq!((list.epoch, list.seq), (0, 0));
    }

    #[test]
    fn refuses_a_list_that_is_not_the_registrys() {
        let refuse = |change: &dyn Fn(&mut serde_json::Value)| {
            let mut payload = payload();
            change(&mut payload);
            assert!(
                List::parse(&envelope(payload)).is_err(),
                "should refuse the changed payload"
            );
        };
        refuse(&|p| p["format"] = 3.into());
        refuse(&|p| p["role"] = "other".into());
        refuse(&|p| p["bases"] = serde_json::json!([]));
        refuse(&|p| p["bases"] = serde_json::json!(["http://example.test/mods/{tag}/{file}"]));
        refuse(&|p| p["bases"] = serde_json::json!(["https://"]));
        refuse(&|p| p["bases"] = serde_json::json!(["https://example.test/mods"]));
        refuse(&|p| p["bases"] = serde_json::json!(["https://user@example.test/mods/{file}"]));
        refuse(&|p| p["bases"] = serde_json::json!(["https://example.test/mo ds/{file}"]));
        refuse(&|p| p["index"]["sha256"] = "G".repeat(64).into());
        refuse(&|p| p["index"]["sha256"] = "abc".into());
        refuse(&|p| p["index"]["size"] = 0.into());
        refuse(&|p| p["index"]["size"] = (MAX_INDEX + 1).into());
    }

    #[test]
    fn fills_a_template() {
        assert_eq!(
            fill("https://example.test/{tag}/{file}", "objects", "abc"),
            "https://example.test/objects/abc"
        );
    }

    #[test]
    fn checks_the_pinned_index() {
        let list = List {
            bases: vec!["https://example.test/{tag}/{file}".into()],
            epoch: 0,
            seq: 0,
            index: pin(),
        };
        let bytes = fixture().as_bytes();
        assert!(list.check(bytes).is_ok());
        let mut flipped = bytes.to_vec();
        flipped[0] ^= 1;
        assert!(list.check(&flipped).is_err());
        assert!(list.check(&bytes[..bytes.len() - 1]).is_err());
    }

    #[test]
    fn loads_a_plain_index() {
        let get = |at: &str, _max: u64| match at {
            "https://example.test/index.json" => Ok(fixture().as_bytes().to_vec()),
            other => Err(format!("unexpected {other}")),
        };
        let (index, text) = load("https://example.test/index.json", &get).unwrap();
        assert_eq!(text, fixture());
        assert_eq!(index.schema, 1);
    }

    #[test]
    fn loads_the_index_a_list_pins() {
        let list = envelope(payload());
        let url = List::parse(&list).unwrap().index_url().unwrap();
        let text = fixture().to_owned();
        let get = move |at: &str, _max: u64| match at {
            "https://example.test/registry.json" => Ok(list.clone().into_bytes()),
            u if u == url.as_str() => Ok(text.clone().into_bytes()),
            other => Err(format!("unexpected {other}")),
        };
        let (index, text) = load("https://example.test/registry.json", &get).unwrap();
        assert_eq!(text, fixture());
        assert_eq!(index.schema, 1);
    }

    #[test]
    fn falls_back_to_the_legacy_index() {
        let get = |at: &str, _max: u64| match at {
            "https://example.test/legacy.json" => Ok(fixture().as_bytes().to_vec()),
            other => Err(format!("unexpected {other}")),
        };
        let (index, text) = load_or_legacy(
            "https://example.test/registry.json",
            "https://example.test/legacy.json",
            &get,
        )
        .unwrap();
        assert_eq!(text, fixture());
        assert_eq!(index.schema, 1);
    }

    #[test]
    fn refuses_an_index_that_is_not_the_pinned_one() {
        let list = envelope(payload());
        let url = List::parse(&list).unwrap().index_url().unwrap();
        let mut wrong = fixture().as_bytes().to_vec();
        wrong[0] ^= 1;
        let get = move |at: &str, _max: u64| match at {
            "https://example.test/registry.json" => Ok(list.clone().into_bytes()),
            u if u == url.as_str() => Ok(wrong.clone()),
            other => Err(format!("unexpected {other}")),
        };
        let err = load("https://example.test/registry.json", &get).unwrap_err();
        assert!(err.contains("SHA-256"), "{err}");
    }

    #[test]
    fn reports_the_legacy_error_when_both_fail() {
        let get = |at: &str, _max: u64| match at {
            "https://example.test/registry.json" => Err("the list failed".to_string()),
            "https://example.test/legacy.json" => Err("the legacy failed".to_string()),
            other => Err(format!("unexpected {other}")),
        };
        let err = load_or_legacy(
            "https://example.test/registry.json",
            "https://example.test/legacy.json",
            &get,
        )
        .unwrap_err();
        assert_eq!(err, "the legacy failed");
    }

    #[test]
    fn refuses_a_payload_that_is_not_an_object() {
        use base64::Engine as _;
        let encoded = base64::engine::general_purpose::STANDARD.encode("[1, 2]");
        let text = serde_json::json!({ "payload": encoded }).to_string();
        assert!(List::parse(&text).is_err());
    }

    #[test]
    fn reports_an_envelopes_own_error() {
        let mut payload = payload();
        payload["format"] = 3.into();
        let text = envelope(payload);
        let get = |at: &str, _max: u64| match at {
            "https://example.test/registry.json" => Ok(text.clone().into_bytes()),
            other => Err(format!("unexpected {other}")),
        };
        let err = load("https://example.test/registry.json", &get).unwrap_err();
        assert!(err.contains("format 3"), "{err}");
    }

    #[test]
    fn refuses_an_oversized_list() {
        let text = envelope(payload());
        let padded = format!(
            "{}, \"pad\": \"{}\"}}",
            text.trim_end_matches('}'),
            "x".repeat(MAX_LIST as usize)
        );
        let get = |at: &str, _max: u64| match at {
            "https://example.test/registry.json" => Ok(padded.clone().into_bytes()),
            other => Err(format!("unexpected {other}")),
        };
        let err = load("https://example.test/registry.json", &get).unwrap_err();
        assert!(err.contains("larger than"), "{err}");
    }
}
