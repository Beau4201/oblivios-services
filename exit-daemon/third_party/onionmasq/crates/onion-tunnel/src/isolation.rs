//! Utilities for circuit isolation.

use arti_client::isolation::IsolationHelper;
use arti_client::CountryCode;
use std::hash::{Hash, Hasher};

/// A reimplementation of the arti `IsolationToken`.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct OnionIsolationKey {
    /// The app ID returned from the scaffolding.
    pub app_id: u64,
    /// A per-app epoch value, which we can increment in order to refresh an app's circuits.
    pub app_epoch: u16,
    /// A global epoch value, which we can increment in order to refresh all circuits.
    pub global_epoch: u16,
    /// The exit country restriction for this flow, so circuits are never reused across country changes (audit H5).
    pub country_code: Option<CountryCode>,
}

// `CountryCode` has no `Hash`; the two letters stand in for it, as in `udp_tunnel/tunnel.rs`. Equal keys have equal codes
// and so equal letters, which is the contract of `Hash` against the derived `Eq`.
impl Hash for OnionIsolationKey {
    fn hash<H: Hasher>(&self, state: &mut H) {
        self.app_id.hash(state);
        self.app_epoch.hash(state);
        self.global_epoch.hash(state);
        self.country_code.as_ref().map(|cc| cc.get()).hash(state);
    }
}

impl IsolationHelper for OnionIsolationKey {
    fn compatible_same_type(&self, other: &Self) -> bool {
        self == other
    }

    fn join_same_type(&self, other: &Self) -> Option<Self> {
        if other == self {
            Some(*self)
        } else {
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::hash_map::DefaultHasher;

    fn key(country: Option<&str>) -> OnionIsolationKey {
        OnionIsolationKey {
            app_id: 10231,
            app_epoch: 1,
            global_epoch: 2,
            country_code: country.map(|c| c.parse().expect("a country code")),
        }
    }

    fn hash_of(k: &OnionIsolationKey) -> u64 {
        let mut h = DefaultHasher::new();
        k.hash(&mut h);
        h.finish()
    }

    // Audit H5: a circuit built under one exit country is never reused for a flow under another, or under none.
    #[test]
    fn circuits_are_shared_only_between_flows_of_one_country() {
        let es = key(Some("ES"));
        assert!(es.compatible_same_type(&key(Some("ES"))));
        assert!(!es.compatible_same_type(&key(Some("FR"))));
        assert!(!es.compatible_same_type(&key(None)));
        assert!(key(None).compatible_same_type(&key(None)));
        assert_eq!(es.join_same_type(&key(Some("ES"))), Some(es));
        assert_eq!(es.join_same_type(&key(Some("FR"))), None);
        assert_eq!(es.join_same_type(&key(None)), None);
    }

    #[test]
    fn equal_keys_hash_alike_and_the_country_is_part_of_the_hash() {
        assert_eq!(hash_of(&key(Some("ES"))), hash_of(&key(Some("ES"))));
        assert_eq!(hash_of(&key(None)), hash_of(&key(None)));
        assert_ne!(hash_of(&key(Some("ES"))), hash_of(&key(Some("FR"))));
        assert_ne!(hash_of(&key(Some("ES"))), hash_of(&key(None)));
    }
}
