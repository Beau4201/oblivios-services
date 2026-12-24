// SPDX-License-Identifier: Apache-2.0
//! What the exit app told the daemon about the apps (ADR-186): the class of each app uid (Tor, masked, exempt) and the
//! companies the user chose to show the real address to. Safe Rust only, no I/O. Everything is bounded: the class table
//! by [`crate::control::MAX_CLASSES`], the override table by [`MAX_OVERRIDE_UIDS`] and [`crate::control::MAX_OVERRIDES`].

use crate::control::{valid_country, ErrorCode, Kind, UidClass, FIRST_APP_UID, MAX_CLASSES, MAX_OVERRIDES};
use std::collections::HashMap;
use std::sync::{Arc, RwLock};

/// The most uids that may carry an override at one time.
pub const MAX_OVERRIDE_UIDS: usize = 1024;
/// The most uids that may carry a country (the place of an Isolated app) at one time.
pub const MAX_COUNTRY_UIDS: usize = 1024;

/// Checks a class table the way the control server does before it stores it: at most [`MAX_CLASSES`] entries, every
/// range inside the app uids (`start >= FIRST_APP_UID`, `start <= end`), and the entries sorted and without overlap, so a
/// lookup is a binary search and no uid has two classes.
pub fn validate_classes(classes: &[UidClass]) -> Result<(), ErrorCode> {
    if classes.len() > MAX_CLASSES {
        return Err(ErrorCode::TooMany);
    }
    let mut next_free: u64 = u64::from(FIRST_APP_UID);
    for c in classes {
        // `next_free` starts at the first app uid, so a range below it fails the last test.
        if c.start > c.end || u64::from(c.start) < next_free {
            return Err(ErrorCode::BadValue);
        }
        next_free = u64::from(c.end) + 1;
    }
    Ok(())
}

/// Checks the company list of one override: at most [`MAX_OVERRIDES`] entries.
pub fn validate_overrides(companies: &[u32]) -> Result<(), ErrorCode> {
    if companies.len() > MAX_OVERRIDES {
        return Err(ErrorCode::TooMany);
    }
    Ok(())
}

#[derive(Debug, Default, Clone)]
pub struct Policy {
    classes: Vec<UidClass>,
    overrides: HashMap<u32, Vec<u32>>,
    countries: HashMap<u32, [u8; 2]>,
}

impl Policy {
    /// Replaces the class table. Refuses (and keeps the old table) when [`validate_classes`] does.
    pub fn set_classes(&mut self, classes: Vec<UidClass>) -> Result<(), ErrorCode> {
        validate_classes(&classes)?;
        self.classes = classes;
        Ok(())
    }

    /// Replaces the overrides of one uid; an empty list removes them. A uid below [`FIRST_APP_UID`] is refused, and so
    /// is a new uid once [`MAX_OVERRIDE_UIDS`] uids carry overrides.
    pub fn set_overrides(&mut self, uid: u32, companies: Vec<u32>) -> Result<(), ErrorCode> {
        validate_overrides(&companies)?;
        if uid < FIRST_APP_UID {
            return Err(ErrorCode::BadValue);
        }
        if companies.is_empty() {
            self.overrides.remove(&uid);
            return Ok(());
        }
        if !self.overrides.contains_key(&uid) && self.overrides.len() >= MAX_OVERRIDE_UIDS {
            return Err(ErrorCode::TooMany);
        }
        self.overrides.insert(uid, companies);
        Ok(())
    }

    /// Sets the country whose exit relays the connections of `uid` must use; `None` removes it. A uid below
    /// [`FIRST_APP_UID`] and a country that is not two capital letters are refused, and so is a new uid once
    /// [`MAX_COUNTRY_UIDS`] uids carry a country.
    pub fn set_country(&mut self, uid: u32, country: Option<[u8; 2]>) -> Result<(), ErrorCode> {
        if uid < FIRST_APP_UID || country.is_some_and(|c| !valid_country(c)) {
            return Err(ErrorCode::BadValue);
        }
        let Some(country) = country else {
            self.countries.remove(&uid);
            return Ok(());
        };
        if !self.countries.contains_key(&uid) && self.countries.len() >= MAX_COUNTRY_UIDS {
            return Err(ErrorCode::TooMany);
        }
        self.countries.insert(uid, country);
        Ok(())
    }

    /// Maps an Android SDK sandbox UID (app id 20000..=29999) back to its host app UID in the same user (audit H4); any other
    /// uid is its own host.
    pub(crate) fn host_uid(uid: u32) -> u32 {
        let app_id = uid % 100_000;
        if (20_000..=29_999).contains(&app_id) {
            uid - 10_000
        } else {
            uid
        }
    }

    /// The SDK sandbox uid of an ordinary app uid (app id 10000..=19999), the one whose circuits a change for the app must also
    /// renew (audit H5 and H4); `None` for any other uid.
    pub fn sandbox_of(uid: u32) -> Option<u32> {
        (10_000..=19_999).contains(&(uid % 100_000)).then(|| uid + 10_000)
    }

    /// The country chosen for the connections of `uid`: its own entry, else (for an SDK sandbox) the one of its host app.
    pub fn country_of(&self, uid: u32) -> Option<[u8; 2]> {
        self.countries.get(&uid).or_else(|| self.countries.get(&Self::host_uid(uid))).copied()
    }

    /// The class of `uid`: the range that covers it, else (for an SDK sandbox) the class of its host app; `None` when no
    /// range covers either. A sandbox is never left outside the class of its app by a table that lists only host uids.
    pub fn kind_of(&self, uid: u32) -> Option<Kind> {
        self.range_kind(uid).or_else(|| {
            let host = Self::host_uid(uid);
            if host == uid { None } else { self.range_kind(host) }
        })
    }

    fn range_kind(&self, uid: u32) -> Option<Kind> {
        // The table is sorted and disjoint: the candidate is the last range that starts at or before the uid.
        let after = self.classes.partition_point(|c| c.start <= uid);
        let c = self.classes.get(after.checked_sub(1)?)?;
        (uid <= c.end).then_some(c.kind)
    }

    /// True when the user chose to show the real address of `company` to the app `uid` (or, for an SDK sandbox, to its host app).
    pub fn overridden(&self, uid: u32, company: u32) -> bool {
        let has = |u: u32| self.overrides.get(&u).is_some_and(|v| v.contains(&company));
        has(uid) || has(Self::host_uid(uid))
    }

    /// True when some app is Tor or Masked: only then the Tor client is started. The daemon runs from boot with an
    /// unbootstrapped client that has contacted nobody; the first table with a class other than Exempt starts it.
    pub fn needs_tor(&self) -> bool {
        self.classes.iter().any(|c| c.kind != Kind::Exempt)
    }

    pub fn class_count(&self) -> usize {
        self.classes.len()
    }

    pub fn override_uid_count(&self) -> usize {
        self.overrides.len()
    }
}

/// The policy as the control server writes it and the packet path reads it.
pub type SharedPolicy = Arc<RwLock<Policy>>;

/// Returns when the table first has a class that needs the Tor client (checked every 250 ms). The daemon waits here before
/// it bootstraps: until the user has asked for something, the Tor client exists but has contacted nobody.
pub async fn wait_until_needed(policy: SharedPolicy) {
    while !policy.read().unwrap_or_else(std::sync::PoisonError::into_inner).needs_tor() {
        tokio::time::sleep(std::time::Duration::from_millis(250)).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn c(start: u32, end: u32, kind: Kind) -> UidClass {
        UidClass { start, end, kind }
    }

    #[test]
    fn the_tor_client_is_needed_only_for_a_tor_or_masked_class() {
        let mut p = Policy::default();
        assert!(!p.needs_tor(), "an empty policy");
        p.set_classes(vec![c(10050, 10050, Kind::Exempt)]).unwrap();
        assert!(!p.needs_tor(), "only the exempt apps");
        p.set_classes(vec![c(10050, 10050, Kind::Exempt), c(10100, 10100, Kind::Tor)]).unwrap();
        assert!(p.needs_tor(), "an app on Tor");
        p.set_classes(vec![c(10000, 10049, Kind::Masked), c(10050, 10050, Kind::Exempt)]).unwrap();
        assert!(p.needs_tor(), "masked destinations");
        p.set_classes(vec![]).unwrap();
        assert!(!p.needs_tor(), "an emptied table");
    }

    #[test]
    fn the_daemon_waits_for_the_first_class_that_needs_tor() {
        use std::time::{Duration, Instant};
        let rt = tokio::runtime::Builder::new_current_thread().enable_time().build().unwrap();
        let policy: SharedPolicy = Arc::new(RwLock::new(Policy::default()));
        let p2 = policy.clone();
        let start = Instant::now();
        let setter = std::thread::spawn(move || {
            std::thread::sleep(Duration::from_millis(400));
            // The exempt apps alone do not end the wait; the Tor app does.
            p2.write().unwrap().set_classes(vec![c(10050, 10050, Kind::Exempt)]).unwrap();
            std::thread::sleep(Duration::from_millis(400));
            p2.write().unwrap().set_classes(vec![c(10050, 10050, Kind::Exempt), c(10100, 10100, Kind::Tor)]).unwrap();
        });
        rt.block_on(wait_until_needed(policy.clone()));
        let waited = start.elapsed();
        setter.join().unwrap();
        assert!(waited >= Duration::from_millis(800), "it waited for the Tor class, not the exempt one: {waited:?}");
        assert!(waited < Duration::from_secs(2), "and ended soon after it: {waited:?}");
        // Already needed: it returns at once.
        let t = Instant::now();
        rt.block_on(wait_until_needed(policy));
        assert!(t.elapsed() < Duration::from_millis(100));
    }

    #[test]
    fn a_sorted_disjoint_table_inside_the_app_uids_is_valid() {
        assert_eq!(validate_classes(&[]), Ok(()));
        assert_eq!(validate_classes(&[c(10000, 10000, Kind::Tor)]), Ok(()));
        assert_eq!(
            validate_classes(&[c(10000, 10230, Kind::Masked), c(10231, 10231, Kind::Tor), c(10232, 19999, Kind::Masked)]),
            Ok(())
        );
        assert_eq!(validate_classes(&[c(10000, u32::MAX - 1, Kind::Masked)]), Ok(()));
    }

    #[test]
    fn a_range_below_the_first_app_uid_is_refused() {
        assert_eq!(validate_classes(&[c(9999, 10000, Kind::Tor)]), Err(ErrorCode::BadValue));
        assert_eq!(validate_classes(&[c(0, 0, Kind::Exempt)]), Err(ErrorCode::BadValue));
        assert_eq!(validate_classes(&[c(1000, 1000, Kind::Exempt)]), Err(ErrorCode::BadValue));
    }

    #[test]
    fn a_range_whose_start_is_after_its_end_is_refused() {
        assert_eq!(validate_classes(&[c(10010, 10009, Kind::Tor)]), Err(ErrorCode::BadValue));
    }

    #[test]
    fn overlapping_or_unsorted_ranges_are_refused() {
        // Overlap by one uid, of different kinds and of the same kind.
        assert_eq!(validate_classes(&[c(10000, 10010, Kind::Masked), c(10010, 10020, Kind::Tor)]), Err(ErrorCode::BadValue));
        assert_eq!(validate_classes(&[c(10000, 10010, Kind::Tor), c(10010, 10020, Kind::Tor)]), Err(ErrorCode::BadValue));
        // Unsorted.
        assert_eq!(validate_classes(&[c(10100, 10110, Kind::Tor), c(10000, 10010, Kind::Tor)]), Err(ErrorCode::BadValue));
        // Adjacent is fine.
        assert_eq!(validate_classes(&[c(10000, 10009, Kind::Masked), c(10010, 10020, Kind::Tor)]), Ok(()));
    }

    #[test]
    fn the_number_of_classes_is_bounded() {
        let ok: Vec<UidClass> = (0..MAX_CLASSES as u32).map(|i| c(10000 + 2 * i, 10000 + 2 * i, Kind::Tor)).collect();
        assert_eq!(validate_classes(&ok), Ok(()));
        let too_many: Vec<UidClass> = (0..MAX_CLASSES as u32 + 1).map(|i| c(10000 + 2 * i, 10000 + 2 * i, Kind::Tor)).collect();
        assert_eq!(validate_classes(&too_many), Err(ErrorCode::TooMany));
    }

    #[test]
    fn a_refused_table_leaves_the_old_one_in_place() {
        let mut p = Policy::default();
        p.set_classes(vec![c(10000, 10010, Kind::Tor)]).unwrap();
        assert_eq!(p.set_classes(vec![c(5, 6, Kind::Tor)]), Err(ErrorCode::BadValue));
        assert_eq!(p.kind_of(10005), Some(Kind::Tor));
        assert_eq!(p.class_count(), 1);
    }

    #[test]
    fn kind_of_finds_the_range_and_nothing_outside_it() {
        let mut p = Policy::default();
        p.set_classes(vec![c(10000, 10230, Kind::Masked), c(10231, 10231, Kind::Tor), c(10300, 10399, Kind::Exempt)]).unwrap();
        assert_eq!(p.kind_of(9999), None);
        assert_eq!(p.kind_of(10000), Some(Kind::Masked));
        assert_eq!(p.kind_of(10230), Some(Kind::Masked));
        assert_eq!(p.kind_of(10231), Some(Kind::Tor));
        assert_eq!(p.kind_of(10232), None, "a gap between two ranges has no class");
        assert_eq!(p.kind_of(10299), None);
        assert_eq!(p.kind_of(10300), Some(Kind::Exempt));
        assert_eq!(p.kind_of(10399), Some(Kind::Exempt));
        assert_eq!(p.kind_of(10400), None);
        assert_eq!(p.kind_of(u32::MAX), None);
        assert_eq!(Policy::default().kind_of(10000), None, "an empty table covers nothing");
    }

    #[test]
    fn an_sdk_sandbox_uid_has_the_class_the_country_and_the_overrides_of_its_host_app() {
        // Audit H4: the sandbox of the app with uid 10231 of user 0 is 20231; of the app 1110231 of user 11 it is 1120231.
        let mut p = Policy::default();
        p.set_classes(vec![c(10000, 10230, Kind::Masked), c(10231, 10231, Kind::Tor), c(10300, 10399, Kind::Exempt)]).unwrap();
        assert_eq!(p.kind_of(20231), Some(Kind::Tor));
        assert_eq!(p.kind_of(20000), Some(Kind::Masked));
        assert_eq!(p.kind_of(20300), Some(Kind::Exempt));
        assert_eq!(p.kind_of(20232), None, "the host app has no class");
        assert_eq!(p.kind_of(29999), None);
        assert_eq!(p.kind_of(19999), None, "an app uid is its own host");
        assert_eq!(p.kind_of(30231), None, "an app id of 30000 or more is no sandbox");
        p.set_country(10231, Some(*b"ES")).unwrap();
        assert_eq!(p.country_of(20231), Some(*b"ES"));
        assert_eq!(p.country_of(20232), None);
        assert_eq!(p.country_of(30231), None);
        p.set_overrides(10231, vec![3]).unwrap();
        assert!(p.overridden(20231, 3));
        assert!(!p.overridden(20231, 4));
        assert!(!p.overridden(20232, 3));
        let mut q = Policy::default();
        q.set_classes(vec![c(1_110_000, 1_119_999, Kind::Masked)]).unwrap();
        assert_eq!(q.kind_of(1_120_231), Some(Kind::Masked), "the same rule in user 11");
        assert_eq!(q.kind_of(1_130_231), None);
        assert_eq!(q.kind_of(20231), None, "the sandbox of user 0 is not in user 11");
        // A range or an entry for the sandbox uid itself wins over the host app.
        let mut r = Policy::default();
        r.set_classes(vec![c(10231, 10231, Kind::Tor), c(20231, 20231, Kind::Exempt)]).unwrap();
        assert_eq!(r.kind_of(10231), Some(Kind::Tor));
        assert_eq!(r.kind_of(20231), Some(Kind::Exempt));
        r.set_country(10231, Some(*b"ES")).unwrap();
        r.set_country(20231, Some(*b"FR")).unwrap();
        assert_eq!(r.country_of(20231), Some(*b"FR"));
        assert_eq!(r.country_of(10231), Some(*b"ES"));
    }

    #[test]
    fn the_sandbox_uid_of_an_app_is_ten_thousand_above_it_in_the_same_user_and_only_for_an_app() {
        assert_eq!(Policy::sandbox_of(10231), Some(20231));
        assert_eq!(Policy::sandbox_of(1_110_231), Some(1_120_231));
        assert_eq!(Policy::sandbox_of(10000), Some(20000));
        assert_eq!(Policy::sandbox_of(19999), Some(29999));
        assert_eq!(Policy::sandbox_of(9999), None, "a system uid");
        assert_eq!(Policy::sandbox_of(20231), None, "a sandbox has no sandbox");
        assert_eq!(Policy::sandbox_of(90000), None, "an isolated process");
        assert_eq!(Policy::sandbox_of(u32::MAX), None);
    }

    #[test]
    fn a_range_that_ends_at_the_top_is_found_without_overflow() {
        let mut p = Policy::default();
        p.set_classes(vec![c(10000, u32::MAX - 1, Kind::Masked)]).unwrap();
        assert_eq!(p.kind_of(u32::MAX - 1), Some(Kind::Masked));
        assert_eq!(p.kind_of(u32::MAX), None);
    }

    #[test]
    fn overrides_are_per_uid_and_company() {
        let mut p = Policy::default();
        p.set_overrides(10231, vec![3, 9]).unwrap();
        assert!(p.overridden(10231, 3));
        assert!(p.overridden(10231, 9));
        assert!(!p.overridden(10231, 4));
        assert!(!p.overridden(10232, 3));
        p.set_overrides(10231, vec![4]).unwrap();
        assert!(!p.overridden(10231, 3), "a new list replaces the old one");
        assert!(p.overridden(10231, 4));
        p.set_overrides(10231, vec![]).unwrap();
        assert!(!p.overridden(10231, 4));
        assert_eq!(p.override_uid_count(), 0, "an empty list removes the uid");
    }

    #[test]
    fn a_country_is_per_uid_and_can_be_removed() {
        let mut p = Policy::default();
        assert_eq!(p.country_of(10231), None);
        p.set_country(10231, Some(*b"ES")).unwrap();
        assert_eq!(p.country_of(10231), Some(*b"ES"));
        assert_eq!(p.country_of(10232), None, "another uid has none");
        p.set_country(10231, Some(*b"DE")).unwrap();
        assert_eq!(p.country_of(10231), Some(*b"DE"), "a new country replaces the old one");
        p.set_country(10231, None).unwrap();
        assert_eq!(p.country_of(10231), None);
        assert_eq!(p.set_country(10231, None), Ok(()), "removing what is not there is fine");
    }

    #[test]
    fn a_country_is_validated_and_bounded() {
        let mut p = Policy::default();
        assert_eq!(p.set_country(FIRST_APP_UID - 1, Some(*b"ES")), Err(ErrorCode::BadValue));
        assert_eq!(p.set_country(FIRST_APP_UID - 1, None), Err(ErrorCode::BadValue));
        assert_eq!(p.set_country(FIRST_APP_UID, Some(*b"es")), Err(ErrorCode::BadValue));
        assert_eq!(p.set_country(FIRST_APP_UID, Some(*b"E1")), Err(ErrorCode::BadValue));
        assert_eq!(p.country_of(FIRST_APP_UID), None, "a refused country leaves nothing behind");
        assert_eq!(p.set_country(FIRST_APP_UID, Some(*b"ES")), Ok(()), "the first app uid is an app");
        assert_eq!(MAX_COUNTRY_UIDS, 1024, "the documented limit");
        let mut q = Policy::default();
        for uid in 0..MAX_COUNTRY_UIDS as u32 {
            q.set_country(10000 + uid, Some(*b"ES")).unwrap();
        }
        assert_eq!(q.set_country(10000 + MAX_COUNTRY_UIDS as u32, Some(*b"ES")), Err(ErrorCode::TooMany));
        // An existing uid can still be changed or removed when the table is full.
        assert_eq!(q.set_country(10000, Some(*b"NL")), Ok(()));
        assert_eq!(q.set_country(10001, None), Ok(()));
        assert_eq!(q.set_country(10000 + MAX_COUNTRY_UIDS as u32, Some(*b"ES")), Ok(()));
    }

    #[test]
    fn overrides_are_bounded() {
        let mut p = Policy::default();
        let max: Vec<u32> = (0..MAX_OVERRIDES as u32).collect();
        assert_eq!(p.set_overrides(10000, max), Ok(()));
        let over: Vec<u32> = (0..MAX_OVERRIDES as u32 + 1).collect();
        assert_eq!(p.set_overrides(10000, over), Err(ErrorCode::TooMany));
        assert_eq!(p.set_overrides(9999, vec![1]), Err(ErrorCode::BadValue));
        let mut q = Policy::default();
        for uid in 0..MAX_OVERRIDE_UIDS as u32 {
            q.set_overrides(10000 + uid, vec![1]).unwrap();
        }
        assert_eq!(q.set_overrides(10000 + MAX_OVERRIDE_UIDS as u32, vec![1]), Err(ErrorCode::TooMany));
        // An existing uid can still be changed or removed when the table is full.
        assert_eq!(q.set_overrides(10000, vec![2]), Ok(()));
        assert_eq!(q.set_overrides(10001, vec![]), Ok(()));
        assert_eq!(q.set_overrides(10000 + MAX_OVERRIDE_UIDS as u32, vec![1]), Ok(()));
    }
}
