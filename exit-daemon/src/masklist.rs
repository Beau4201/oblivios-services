// SPDX-License-Identifier: Apache-2.0
//! The mask list (ADR-181, ADR-186): which host names an app reaches through Tor when it is masked. The list is a file of
//! the system image, made from the Data Map classifier by `privacy/exit/tools/make-mask-list.py`; the daemon reads no list
//! from anywhere else. Safe Rust only.
//!
//! File format: a first line `exit-mask-list<TAB>1`, then one row per domain, `domain<TAB>company id<TAB>company name`,
//! sorted by domain. A row with company id 0 is a *protected* domain: a name under it is never masked, even when a less
//! specific row would mask it (the most specific row decides, as `Classifier.lookup` of the Data Map does).

use std::collections::HashMap;
use std::io::Read;
use std::path::Path;

/// Most rows a list may have, longest domain and name.
pub const MAX_ENTRIES: usize = 262_144;
/// The largest list file: the list of ADR-223 is 4.2 MB for 91,573 rows (about 45 bytes a row), so 16 MiB holds the row limit at
/// that average with room to spare; a file of rows at their longest would be far larger and is refused as unreadable.
pub const MAX_FILE: u64 = 16 * 1024 * 1024;
pub const MAX_DOMAIN: usize = 253;
pub const MAX_NAME: usize = 64;
pub const HEADER: &str = "exit-mask-list\t1";

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ListError {
    /// The first line is not the header.
    Header,
    /// A row that does not have three tab-separated fields, or a company id that is not a number up to 4294967295 (32 bits, ADR-223).
    Row(usize),
    /// A domain that is not lower-case letters, digits, hyphens and dots in labels of 1 to 63 bytes.
    Domain(usize),
    /// A name that is empty, longer than [`MAX_NAME`] or holds a control character.
    Name(usize),
    Duplicate(usize),
    TooMany,
    /// The file could not be opened or read whole, is not UTF-8 or is longer than [`MAX_FILE`].
    Unreadable,
}

#[derive(Debug, Clone, Default)]
pub struct MaskList {
    rows: HashMap<String, u32>,
}

fn valid_domain(d: &str) -> bool {
    !d.is_empty()
        && d.len() <= MAX_DOMAIN
        && d.split('.').all(|l| {
            !l.is_empty()
                && l.len() <= 63
                && !l.starts_with('-')
                && !l.ends_with('-')
                && l.bytes().all(|b| matches!(b, b'a'..=b'z' | b'0'..=b'9' | b'-'))
        })
}

/// A query name as the list sees it: lower case, one trailing dot removed. `None` for an empty or too long name.
///
/// ObliviOS (ADR-181): a query name is held to its length only. A wire label holds any byte, a dot too, and a name
/// that is not looked up goes direct, so nothing below a listed domain may take it out; list-file rows stay strict.
fn normalise(name: &str) -> Option<String> {
    let n = name.strip_suffix('.').unwrap_or(name);
    if n.is_empty() || n.len() > MAX_DOMAIN {
        return None;
    }
    Some(n.to_ascii_lowercase())
}

impl MaskList {
    pub fn parse(text: &str) -> Result<MaskList, ListError> {
        let mut lines = text.split('\n');
        if lines.next() != Some(HEADER) {
            return Err(ListError::Header);
        }
        let mut rows: HashMap<String, u32> = HashMap::new();
        for (i, line) in lines.enumerate() {
            let n = i + 2;
            if line.is_empty() {
                continue;
            }
            let mut f = line.split('\t');
            let (Some(domain), Some(id), Some(name), None) = (f.next(), f.next(), f.next(), f.next()) else {
                return Err(ListError::Row(n));
            };
            if !valid_domain(domain) {
                return Err(ListError::Domain(n));
            }
            if id.is_empty() || !id.bytes().all(|b| b.is_ascii_digit()) {
                return Err(ListError::Row(n));
            }
            let id: u32 = id.parse().map_err(|_| ListError::Row(n))?;
            if name.is_empty() || name.len() > MAX_NAME || name.chars().any(|c| c.is_control()) {
                return Err(ListError::Name(n));
            }
            if rows.len() >= MAX_ENTRIES {
                return Err(ListError::TooMany);
            }
            if rows.insert(domain.to_owned(), id).is_some() {
                return Err(ListError::Duplicate(n));
            }
        }
        Ok(MaskList { rows })
    }

    /// Reads and parses the list file. A file that cannot be read, is not UTF-8 or is longer than [`MAX_FILE`] is
    /// `Unreadable`: the daemon takes no list from a file it cannot read whole, and never a partial one.
    pub fn load(path: &Path) -> Result<MaskList, ListError> {
        let mut text = String::new();
        let file = std::fs::File::open(path).map_err(|_| ListError::Unreadable)?;
        file.take(MAX_FILE + 1).read_to_string(&mut text).map_err(|_| ListError::Unreadable)?;
        if text.len() as u64 > MAX_FILE {
            return Err(ListError::Unreadable);
        }
        MaskList::parse(&text)
    }

    pub fn len(&self) -> usize {
        self.rows.len()
    }

    pub fn is_empty(&self) -> bool {
        self.rows.is_empty()
    }

    /// The company a name is masked for: the row of the longest domain that the name is, or is a subdomain of, decides;
    /// a protected row (company 0) or no row at all gives `None`.
    pub fn classify(&self, name: &str) -> Option<u32> {
        let host = normalise(name)?;
        let mut rest = host.as_str();
        loop {
            if let Some(&id) = self.rows.get(rest) {
                return (id != 0).then_some(id);
            }
            rest = &rest[rest.find('.')? + 1..];
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn list(rows: &str) -> MaskList {
        MaskList::parse(&format!("{HEADER}\n{rows}")).unwrap()
    }

    const SAMPLE: &str = "ads.example.com\t7\tExample Ads\nexample.net\t8\tExample Net\ncdn.example.net\t0\tprotected\ngoogle.com\t0\tprotected\nadservice.google.com\t9\tGoogle ads\n";

    #[test]
    fn a_name_is_the_domain_or_below_it_at_a_label_boundary() {
        let l = list(SAMPLE);
        assert_eq!(l.classify("ads.example.com"), Some(7));
        assert_eq!(l.classify("x.y.ads.example.com"), Some(7));
        assert_eq!(l.classify("example.net"), Some(8));
        assert_eq!(l.classify("sub.example.net"), Some(8));
        assert_eq!(l.classify("notexample.net"), None, "a longer label is another domain");
        assert_eq!(l.classify("xads.example.com"), None);
        assert_eq!(l.classify("example.com"), None, "the parent of a row is not masked");
        assert_eq!(l.classify("net"), None);
        assert_eq!(l.classify("com"), None);
    }

    #[test]
    fn the_most_specific_row_decides_and_a_protected_row_shields_what_is_below_it() {
        let l = list(SAMPLE);
        assert_eq!(l.classify("cdn.example.net"), None, "protected below a masked domain");
        assert_eq!(l.classify("a.cdn.example.net"), None);
        assert_eq!(l.classify("www.example.net"), Some(8));
        assert_eq!(l.classify("www.google.com"), None);
        assert_eq!(l.classify("adservice.google.com"), Some(9), "a masked row below a protected one");
        assert_eq!(l.classify("x.adservice.google.com"), Some(9));
        assert_eq!(l.classify("accounts.google.com"), None);
    }

    #[test]
    fn case_and_one_trailing_dot_do_not_matter() {
        let l = list(SAMPLE);
        assert_eq!(l.classify("ADS.Example.COM"), Some(7));
        assert_eq!(l.classify("ads.example.com."), Some(7));
        assert_eq!(l.classify("ads.example.com.."), None, "two dots are not a name");
        assert_eq!(l.classify(".ads.example.com"), Some(7), "a wire label can hold a dot");
    }

    #[test]
    fn names_that_cannot_be_host_names_are_never_masked() {
        let l = list("example.com\t1\tE\n");
        for bad in ["", "."] {
            assert_eq!(l.classify(bad), None, "{bad:?}");
        }
        // The DNS library joins wire labels with dots, so a label "a." reads as an empty segment (CMP-AUD-23).
        for dotted in ["a..example.com", ".example.com"] {
            assert_eq!(l.classify(dotted), Some(1), "{dotted:?}");
        }
        // A DNS label holds any byte: an odd one below a masked row does not take the name out of the list (CMP-AUD-23).
        for odd in ["ex ample", "é", "a/b", "x\0", "-a", "a-", "*", "\x01"] {
            assert_eq!(l.classify(&format!("{odd}.example.com")), Some(1), "{odd:?}");
        }
        let long = format!("{}.example.com", "a".repeat(64));
        assert_eq!(l.classify(&long), Some(1), "the length of a label is the wire reader's business");
        let too_long = format!("{}.example.com", vec!["a".repeat(60); 5].join("."));
        assert!(too_long.len() > MAX_DOMAIN);
        assert_eq!(l.classify(&too_long), None);
    }

    #[test]
    fn an_underscore_in_a_query_label_is_a_host_name_but_not_a_list_row() {
        // Audit H3: `_` is valid in a DNS label (service names, tracker pixels); a query with one below a listed domain
        // is masked like any other name, while a row of the list keeps the strict grammar.
        let l = list("example.com\t1\tE\ntracker.net\t2\tT\n");
        for (name, company) in [
            ("a_b.example.com", 1),
            ("_443._https.example.com", 1),
            ("pixel_v2.ads.tracker.net", 2),
            ("A_B.Example.COM.", 1),
        ] {
            assert_eq!(l.classify(name), Some(company), "{name:?}");
        }
        assert_eq!(l.classify("a_b.other.org"), None, "an underscore name below an unlisted domain");
        assert_eq!(l.classify("a_-b.example.com"), Some(1), "an underscore may sit beside a hyphen inside the label");
        assert_eq!(l.classify("_-.example.com"), Some(1), "a hyphen at the end of a query label");
        assert_eq!(l.classify("-_.example.com"), Some(1), "a hyphen at the start of a query label");
        assert_eq!(l.classify("_.example.com"), Some(1), "a label of one underscore");
        assert_eq!(l.classify("a__b.example.com"), Some(1));
        assert_eq!(MaskList::parse(&format!("{HEADER}\na_b.com\t1\tN\n")).unwrap_err(), ListError::Domain(2));
    }

    #[test]
    fn the_parser_checks_every_field_and_names_the_line() {
        let h = |rows: &str| MaskList::parse(&format!("{HEADER}\n{rows}")).unwrap_err();
        assert_eq!(MaskList::parse("").unwrap_err(), ListError::Header);
        assert_eq!(MaskList::parse("exit-mask-list\t2\n").unwrap_err(), ListError::Header);
        assert_eq!(MaskList::parse("x\n").unwrap_err(), ListError::Header);
        assert_eq!(h("a.com\t1\n"), ListError::Row(2));
        assert_eq!(h("a.com\t1\tN\textra\n"), ListError::Row(2));
        assert_eq!(h("a.com\tx\tN\n"), ListError::Row(2));
        assert_eq!(h("a.com\t-1\tN\n"), ListError::Row(2));
        assert_eq!(h("a.com\t4294967296\tN\n"), ListError::Row(2));
        assert_eq!(h("a.com\t\tN\n"), ListError::Row(2));
        assert_eq!(h("a.com\t1\t\n"), ListError::Name(2));
        assert_eq!(h(&format!("a.com\t1\t{}\n", "n".repeat(65))), ListError::Name(2));
        assert_eq!(h("a.com\t1\tbad\u{7}name\n"), ListError::Name(2));
        assert_eq!(h("A.com\t1\tN\n"), ListError::Domain(2), "upper case is not in a list");
        assert_eq!(h("a..com\t1\tN\n"), ListError::Domain(2));
        assert_eq!(h("é.com\t1\tN\n"), ListError::Domain(2));
        assert_eq!(h("ok.com\t1\tN\nbad domain\t1\tN\n"), ListError::Domain(3));
        assert_eq!(h("a.com\t1\tN\na.com\t2\tM\n"), ListError::Duplicate(3));
        assert!(MaskList::parse(&format!("{HEADER}\na.com\t4294967295\t{}\n", "n".repeat(64))).is_ok());
        // a row is a host name: labels of at most 63 bytes, no hyphen at either end
        assert_eq!(h("-a.com\t1\tN\n"), ListError::Domain(2));
        assert_eq!(h("a-.com\t1\tN\n"), ListError::Domain(2));
        assert!(MaskList::parse(&format!("{HEADER}\n{}.com\t1\tx\n", "a".repeat(63))).is_ok());
        assert!(MaskList::parse(&format!("{HEADER}\n{}.com\t1\tx\n", "a".repeat(64))).is_err());
    }

    #[test]
    fn the_list_is_bounded() {
        let rows: String = (0..MAX_ENTRIES).map(|i| format!("d{i}.com\t1\tN\n")).collect();
        assert_eq!(MaskList::parse(&format!("{HEADER}\n{rows}")).unwrap().len(), MAX_ENTRIES);
        let more = format!("{rows}over.com\t1\tN\n");
        assert_eq!(MaskList::parse(&format!("{HEADER}\n{more}")).unwrap_err(), ListError::TooMany);
        let long_domain = format!("{}.com", "a".repeat(250));
        assert!(matches!(MaskList::parse(&format!("{HEADER}\n{long_domain}\t1\tN\n")), Err(ListError::Domain(2))));
    }

    #[test]
    fn blank_lines_are_ignored_and_an_empty_list_masks_nothing() {
        let l = MaskList::parse(&format!("{HEADER}\n\na.com\t1\tN\n\n")).unwrap();
        assert_eq!((l.len(), l.classify("a.com")), (1, Some(1)));
        let e = MaskList::parse(&format!("{HEADER}\n")).unwrap();
        assert!(e.is_empty());
        assert_eq!(e.classify("anything.example"), None);
    }

    #[test]
    fn the_limits_of_a_row_and_of_the_list_are_exact() {
        let a = |n: usize| "a".repeat(n);
        let d253 = format!("{}.{}.{}.{}", a(63), a(63), a(63), a(61));
        let d254 = format!("{}.{}.{}.{}", a(63), a(63), a(63), a(62));
        assert_eq!((d253.len(), d254.len()), (253, 254));
        assert!(MaskList::parse(&format!("{HEADER}\n{d253}\t1\tN\n")).is_ok(), "253 bytes");
        assert_eq!(MaskList::parse(&format!("{HEADER}\n{d254}\t1\tN\n")).unwrap_err(), ListError::Domain(2), "254 bytes");
        let rows = |n: usize| (0..n).map(|i| format!("d{i}.example\t{}\tN\n", 1 + i % 60000)).collect::<String>();
        assert_eq!(MaskList::parse(&format!("{HEADER}\n{}", rows(MAX_ENTRIES))).unwrap().len(), MAX_ENTRIES);
        assert_eq!(MaskList::parse(&format!("{HEADER}\n{}", rows(MAX_ENTRIES + 1))).unwrap_err(), ListError::TooMany);
        assert_eq!((MAX_ENTRIES, MAX_DOMAIN, MAX_NAME), (262_144, 253, 64));
    }

    #[test]
    fn a_company_id_is_plain_digits() {
        for id in ["+5", "-5", " 5", "5 ", "0x5", "4294967296", "", "5.0"] {
            assert!(MaskList::parse(&format!("{HEADER}\nx.example\t{id}\tN\n")).is_err(), "{id:?}");
        }
        // 32 bits (ADR-223): the ids above 65535 that the 16-bit list refused are rows now.
        for id in ["65535", "65536", "4294967295"] {
            assert!(MaskList::parse(&format!("{HEADER}\nx.example\t{id}\tN\n")).is_ok(), "{id:?}");
        }
    }

    fn temp_list(tag: &str, bytes: &[u8]) -> std::path::PathBuf {
        let p = std::env::temp_dir().join(format!("exitd-masklist-{}-{tag}", std::process::id()));
        std::fs::write(&p, bytes).unwrap();
        p
    }

    #[test]
    fn a_list_file_is_read_whole_or_not_at_all() {
        let ok = temp_list("ok", format!("{HEADER}\n{SAMPLE}").as_bytes());
        let l = MaskList::load(&ok).unwrap();
        assert_eq!((l.len(), l.classify("x.ads.example.com")), (5, Some(7)));
        // Missing file, not UTF-8, a bad header and a file one byte over the limit are each refused.
        assert_eq!(MaskList::load(&std::env::temp_dir().join("exitd-masklist-does-not-exist")).unwrap_err(), ListError::Unreadable);
        let bin = temp_list("bin", &[0xff, 0xfe, b'\n']);
        assert_eq!(MaskList::load(&bin).unwrap_err(), ListError::Unreadable);
        let bad = temp_list("bad", b"not-a-list\n");
        assert_eq!(MaskList::load(&bad).unwrap_err(), ListError::Header);
        let mut big = format!("{HEADER}\n").into_bytes();
        big.resize(MAX_FILE as usize + 1, b'\n');
        let over = temp_list("over", &big);
        assert_eq!(MaskList::load(&over).unwrap_err(), ListError::Unreadable);
        big.pop();
        let at_limit = temp_list("limit", &big);
        assert!(MaskList::load(&at_limit).unwrap().is_empty(), "exactly the limit is accepted");
        for p in [ok, bin, bad, over, at_limit] {
            std::fs::remove_file(p).unwrap();
        }
    }

    #[test]
    fn no_input_makes_the_parser_or_the_matcher_panic() {
        let l = list(SAMPLE);
        for byte in 0..=255u8 {
            let s = String::from_utf8_lossy(&[byte, b'.', b'c', b'o', b'm', byte]).into_owned();
            let _ = l.classify(&s);
            let _ = MaskList::parse(&s);
            let _ = MaskList::parse(&format!("{HEADER}\n{s}\t{byte}\t{s}\n"));
        }
        for n in 0..300 {
            let name = format!("{}.com", "a.".repeat(n));
            let _ = l.classify(&name);
        }
    }
}
