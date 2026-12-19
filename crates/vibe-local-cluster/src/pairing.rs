//! First-time pairing between two grid devices.
//!
//! Flow: the two devices exchange ids and a fresh nonce over the
//! (untrusted) discovery channel, both derive the same 6-digit
//! confirmation code with [`pairing_code`] and show it; the user
//! confirms the codes match on both screens. Only then do they record
//! each other in a [`PairingRegistry`] with a per-device key. A device
//! that is not in the registry — a stranger — is rejected, however it
//! asks.
//!
//! The code is a *confirmation* value, not a secret: it proves both
//! screens are talking about the same pairing session (same two device
//! ids + same nonce), so a third device cannot silently insert itself.
//! The long-term credential is the per-device key, stored only as its
//! SHA-256 hash and compared in constant time.

use std::collections::BTreeMap;
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use vibe_local_core::util::constant_time_eq;

/// How long a pairing code stays valid by default.
pub const PAIRING_CODE_TTL: Duration = Duration::from_secs(120);
/// Wrong-code attempts allowed before the session locks.
pub const PAIRING_MAX_ATTEMPTS: u32 = 5;
/// Bytes in a per-device key.
pub const DEVICE_KEY_BYTES: usize = 32;

/// Derive the 6-digit confirmation code both devices display.
///
/// Deterministic in (device_a, device_b, nonce) and order-independent:
/// each side passes (self, peer) and gets the same code. The nonce must
/// be fresh per pairing attempt (e.g. 16 random bytes from the
/// initiator) or the same pair of devices would show the same code
/// forever.
pub fn pairing_code(device_a: &str, device_b: &str, nonce: &[u8]) -> String {
    let (first, second) = if device_a <= device_b {
        (device_a, device_b)
    } else {
        (device_b, device_a)
    };
    let mut hasher = Sha256::new();
    // Domain-separated, length-prefixed so ("ab","c") and ("a","bc")
    // cannot collide.
    hasher.update(b"vibe-grid-pairing-v1\0");
    for part in [first.as_bytes(), second.as_bytes(), nonce] {
        hasher.update((part.len() as u64).to_le_bytes());
        hasher.update(part);
    }
    let digest = hasher.finalize();
    let mut buf = [0u8; 8];
    buf.copy_from_slice(&digest[..8]);
    // Modulo bias over 10^6 values from a 64-bit draw is negligible for
    // a user-compared confirmation code.
    format!("{:06}", u64::from_le_bytes(buf) % 1_000_000)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PairingError {
    /// Code did not match; the session is still usable.
    Mismatch { attempts_left: u32 },
    /// Too many wrong codes; start a fresh pairing session.
    TooManyAttempts,
    /// The code's lifetime ran out; start a fresh pairing session.
    Expired,
    /// This session already succeeded; codes are single-use.
    AlreadyUsed,
}

impl std::fmt::Display for PairingError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            PairingError::Mismatch { attempts_left } => {
                write!(f, "pairing code mismatch ({attempts_left} attempts left)")
            }
            PairingError::TooManyAttempts => write!(f, "too many pairing attempts"),
            PairingError::Expired => write!(f, "pairing code expired"),
            PairingError::AlreadyUsed => write!(f, "pairing code already used"),
        }
    }
}

impl std::error::Error for PairingError {}

/// One in-flight pairing attempt on the confirming side.
#[derive(Debug, Clone)]
pub struct PairingSession {
    expected_code: String,
    expires_at: Instant,
    attempts: u32,
    max_attempts: u32,
    used: bool,
}

impl PairingSession {
    pub fn new(device_a: &str, device_b: &str, nonce: &[u8]) -> Self {
        Self::with_limits(
            device_a,
            device_b,
            nonce,
            PAIRING_CODE_TTL,
            PAIRING_MAX_ATTEMPTS,
        )
    }

    pub fn with_limits(
        device_a: &str,
        device_b: &str,
        nonce: &[u8],
        ttl: Duration,
        max_attempts: u32,
    ) -> Self {
        PairingSession {
            expected_code: pairing_code(device_a, device_b, nonce),
            expires_at: Instant::now() + ttl,
            attempts: 0,
            max_attempts: max_attempts.max(1),
            used: false,
        }
    }

    /// The code to show on this device's screen.
    pub fn code(&self) -> &str {
        &self.expected_code
    }

    /// Check the code the user confirmed / typed, as of `now`.
    /// Success consumes the session.
    pub fn verify_at(&mut self, candidate: &str, now: Instant) -> Result<(), PairingError> {
        if self.used {
            return Err(PairingError::AlreadyUsed);
        }
        if now >= self.expires_at {
            return Err(PairingError::Expired);
        }
        if self.attempts >= self.max_attempts {
            return Err(PairingError::TooManyAttempts);
        }
        if constant_time_eq(candidate.as_bytes(), self.expected_code.as_bytes()) {
            self.used = true;
            return Ok(());
        }
        self.attempts += 1;
        if self.attempts >= self.max_attempts {
            return Err(PairingError::TooManyAttempts);
        }
        Err(PairingError::Mismatch {
            attempts_left: self.max_attempts - self.attempts,
        })
    }

    pub fn verify(&mut self, candidate: &str) -> Result<(), PairingError> {
        self.verify_at(candidate, Instant::now())
    }
}

/// Generate a fresh per-device key. Returns `None` if the OS CSPRNG is
/// unavailable — pairing must fail closed, never fall back to a
/// predictable key.
pub fn generate_device_key() -> Option<Vec<u8>> {
    let mut key = vec![0u8; DEVICE_KEY_BYTES];
    getrandom::getrandom(&mut key).ok()?;
    Some(key)
}

fn key_hash_hex(key: &[u8]) -> String {
    let digest = Sha256::digest(key);
    digest.iter().map(|b| format!("{b:02x}")).collect()
}

/// A paired peer: its id and the hash of its per-device key. The raw
/// key is never stored.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PairedDevice {
    pub device_id: String,
    /// Hex SHA-256 of the device's key.
    pub key_hash: String,
    #[serde(default)]
    pub paired_at_unix: u64,
}

impl PairedDevice {
    pub fn new(device_id: &str, key: &[u8], paired_at_unix: u64) -> Self {
        PairedDevice {
            device_id: device_id.to_string(),
            key_hash: key_hash_hex(key),
            paired_at_unix,
        }
    }

    pub fn verify_key(&self, candidate: &[u8]) -> bool {
        !candidate.is_empty()
            && constant_time_eq(key_hash_hex(candidate).as_bytes(), self.key_hash.as_bytes())
    }
}

/// The set of devices this device has paired with. Anything not in here
/// is a stranger and must not connect.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
pub struct PairingRegistry {
    devices: BTreeMap<String, PairedDevice>,
}

impl PairingRegistry {
    pub fn new() -> Self {
        Self::default()
    }

    /// Record (or re-key) a paired device after a confirmed pairing.
    pub fn pair(&mut self, device: PairedDevice) {
        self.devices.insert(device.device_id.clone(), device);
    }

    /// Forget a device; returns whether it was paired.
    pub fn unpair(&mut self, device_id: &str) -> bool {
        self.devices.remove(device_id).is_some()
    }

    pub fn is_paired(&self, device_id: &str) -> bool {
        self.devices.contains_key(device_id)
    }

    pub fn get(&self, device_id: &str) -> Option<&PairedDevice> {
        self.devices.get(device_id)
    }

    pub fn device_ids(&self) -> impl Iterator<Item = &str> {
        self.devices.keys().map(String::as_str)
    }

    /// Authorize a connecting device: it must be paired *and* present
    /// its per-device key. Unknown ids and wrong/absent keys are
    /// rejected alike.
    pub fn authorize(&self, device_id: &str, key: Option<&[u8]>) -> bool {
        match (self.devices.get(device_id), key) {
            (Some(device), Some(key)) => device.verify_key(key),
            _ => false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn code_is_six_digits_deterministic_and_order_independent() {
        let nonce = b"nonce-0123456789";
        let a = pairing_code("phone-1", "pc-1", nonce);
        // Each side passes (self, peer): opposite orders, same code.
        let b = pairing_code("pc-1", "phone-1", nonce);
        assert_eq!(a, b);
        assert_eq!(a.len(), 6);
        assert!(a.bytes().all(|c| c.is_ascii_digit()), "{a}");
        // Deterministic across calls.
        assert_eq!(a, pairing_code("phone-1", "pc-1", nonce));
        // A fresh nonce (or a different peer) changes the code, so a
        // stranger cannot replay yesterday's confirmation.
        assert_ne!(a, pairing_code("phone-1", "pc-1", b"nonce-9876543210"));
        assert_ne!(a, pairing_code("phone-1", "stranger", nonce));
        // Length-prefixing: ambiguous splits must not collide.
        assert_ne!(
            pairing_code("ab", "c", nonce),
            pairing_code("a", "bc", nonce)
        );
    }

    #[test]
    fn session_accepts_matching_code_once() {
        let mut s = PairingSession::new("phone-1", "pc-1", b"n1");
        let code = s.code().to_string();
        assert!(s.verify(&code).is_ok());
        // Single-use: replaying the same code fails.
        assert_eq!(s.verify(&code), Err(PairingError::AlreadyUsed));
    }

    #[test]
    fn session_expires() {
        let mut s = PairingSession::with_limits(
            "phone-1",
            "pc-1",
            b"n1",
            Duration::from_secs(30),
            PAIRING_MAX_ATTEMPTS,
        );
        let code = s.code().to_string();
        let later = Instant::now() + Duration::from_secs(31);
        assert_eq!(s.verify_at(&code, later), Err(PairingError::Expired));
    }

    #[test]
    fn session_locks_after_max_attempts() {
        let mut s = PairingSession::with_limits("phone-1", "pc-1", b"n1", PAIRING_CODE_TTL, 3);
        let code = s.code().to_string();
        let wrong = if code == "000000" { "111111" } else { "000000" };
        assert_eq!(
            s.verify(wrong),
            Err(PairingError::Mismatch { attempts_left: 2 })
        );
        assert_eq!(
            s.verify(wrong),
            Err(PairingError::Mismatch { attempts_left: 1 })
        );
        // A correct code still works before the limit...
        assert!(s.verify(&code).is_ok());

        let mut s = PairingSession::with_limits("phone-1", "pc-1", b"n1", PAIRING_CODE_TTL, 3);
        let code = s.code().to_string();
        for _ in 0..2 {
            assert!(matches!(
                s.verify(wrong),
                Err(PairingError::Mismatch { .. })
            ));
        }
        assert_eq!(s.verify(wrong), Err(PairingError::TooManyAttempts));
        // ...but once locked, even the right code is refused.
        assert_eq!(s.verify(&code), Err(PairingError::TooManyAttempts));
    }

    #[test]
    fn registry_rejects_strangers_and_wrong_keys() {
        let key = generate_device_key().expect("CSPRNG");
        assert_eq!(key.len(), DEVICE_KEY_BYTES);
        let mut reg = PairingRegistry::new();
        // Stranger: never paired, whatever key it presents.
        assert!(!reg.authorize("stranger", Some(&key)));
        assert!(!reg.authorize("stranger", None));
        assert!(!reg.is_paired("stranger"));

        reg.pair(PairedDevice::new("pc-1", &key, 1_700_000_000));
        assert!(reg.is_paired("pc-1"));
        assert!(reg.authorize("pc-1", Some(&key)));
        // Paired id with wrong / absent / empty key: rejected.
        let other = generate_device_key().expect("CSPRNG");
        assert!(!reg.authorize("pc-1", Some(&other)));
        assert!(!reg.authorize("pc-1", None));
        assert!(!reg.authorize("pc-1", Some(&[])));
        // The stored record holds a hash, never the raw key.
        let record = reg.get("pc-1").unwrap();
        assert_eq!(record.key_hash.len(), 64);
        assert_ne!(record.key_hash.as_bytes(), key.as_slice());

        // Unpairing revokes access immediately.
        assert!(reg.unpair("pc-1"));
        assert!(!reg.authorize("pc-1", Some(&key)));
        assert!(!reg.unpair("pc-1"));
    }

    #[test]
    fn registry_roundtrips_through_json() {
        let mut reg = PairingRegistry::new();
        reg.pair(PairedDevice::new("phone-1", b"key-material", 42));
        let back: PairingRegistry =
            serde_json::from_str(&serde_json::to_string(&reg).unwrap()).unwrap();
        assert_eq!(back, reg);
        assert!(back.authorize("phone-1", Some(b"key-material")));
    }
}
