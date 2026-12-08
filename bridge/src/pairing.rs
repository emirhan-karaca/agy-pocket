use crate::auth::verify_token;
use anyhow::{Context, Result};
use rand::Rng;
use serde::{Deserialize, Serialize};
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

pub const PAIR_CODE_TTL_SECS: u64 = 600; // 10 minutes
pub const MAX_FAILED_ATTEMPTS: u32 = 5;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PendingPairFile {
    pub code: String,
    pub expires_at_unix: u64,
}

#[derive(Debug, PartialEq, Eq)]
pub enum ClaimError {
    NoActiveCode,
    Expired,
    LockedOut,
    InvalidCode,
}

struct AttemptState {
    tracked_code: String,
    failed_attempts: u32,
}

/// Manages single-use, time-limited 6-digit pairing codes shared cleanly between
/// `agy-bridge pair` and a running `agy-bridge serve` daemon via a 0600-permissioned file.
pub struct PairingCodeStore {
    pair_file_path: PathBuf,
    attempts: Mutex<AttemptState>,
}

impl PairingCodeStore {
    pub fn from_config_path(config_path: &Path) -> Self {
        let pair_file_path = config_path
            .parent()
            .unwrap_or_else(|| Path::new("."))
            .join("pending_pair.json");
        Self {
            pair_file_path,
            attempts: Mutex::new(AttemptState {
                tracked_code: String::new(),
                failed_attempts: 0,
            }),
        }
    }

    pub fn generate_and_persist(&self) -> Result<PendingPairFile> {
        let num: u32 = rand::rng().random_range(0..1_000_000);
        let code = format!("{:06}", num);
        let expires_at_unix = unix_now_secs() + PAIR_CODE_TTL_SECS;
        let record = PendingPairFile {
            code,
            expires_at_unix,
        };

        if let Some(parent) = self.pair_file_path.parent() {
            fs::create_dir_all(parent)
                .with_context(|| format!("Failed to create pairing dir {}", parent.display()))?;
        }
        let json = serde_json::to_string_pretty(&record)?;
        write_private_file(&self.pair_file_path, json.as_bytes()).with_context(|| {
            format!(
                "Failed to write pending pairing code to {}",
                self.pair_file_path.display()
            )
        })?;

        let mut guard = self.attempts.lock().unwrap_or_else(|e| e.into_inner());
        guard.tracked_code = record.code.clone();
        guard.failed_attempts = 0;

        Ok(record)
    }

    pub fn active_code_if_valid(&self) -> Option<PendingPairFile> {
        let raw = fs::read_to_string(&self.pair_file_path).ok()?;
        let parsed: PendingPairFile = serde_json::from_str(&raw).ok()?;
        if parsed.expires_at_unix <= unix_now_secs() {
            let _ = fs::remove_file(&self.pair_file_path);
            return None;
        }
        Some(parsed)
    }

    pub fn claim(&self, submitted_raw: &str) -> std::result::Result<(), ClaimError> {
        let normalized: String = submitted_raw
            .chars()
            .filter(|c| c.is_ascii_digit())
            .collect();
        if normalized.len() != 6 {
            return Err(ClaimError::InvalidCode);
        }

        let raw = fs::read_to_string(&self.pair_file_path).map_err(|_| ClaimError::NoActiveCode)?;
        let record: PendingPairFile =
            serde_json::from_str(&raw).map_err(|_| ClaimError::NoActiveCode)?;

        if record.expires_at_unix <= unix_now_secs() {
            let _ = fs::remove_file(&self.pair_file_path);
            return Err(ClaimError::Expired);
        }

        let mut guard = self.attempts.lock().unwrap_or_else(|e| e.into_inner());
        if guard.tracked_code != record.code {
            guard.tracked_code = record.code.clone();
            guard.failed_attempts = 0;
        }

        if guard.failed_attempts >= MAX_FAILED_ATTEMPTS {
            let _ = fs::remove_file(&self.pair_file_path);
            return Err(ClaimError::LockedOut);
        }

        if !verify_token(&normalized, &record.code) {
            guard.failed_attempts += 1;
            if guard.failed_attempts >= MAX_FAILED_ATTEMPTS {
                let _ = fs::remove_file(&self.pair_file_path);
                return Err(ClaimError::LockedOut);
            }
            return Err(ClaimError::InvalidCode);
        }

        // Single-use: burn code immediately on successful claim
        let _ = fs::remove_file(&self.pair_file_path);
        guard.tracked_code.clear();
        guard.failed_attempts = 0;
        Ok(())
    }
}

pub fn format_display_code(code: &str) -> String {
    if code.len() == 6 {
        format!("{}-{}", &code[0..3], &code[3..6])
    } else {
        code.to_string()
    }
}

fn unix_now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn write_private_file(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let mut opts = OpenOptions::new();
    opts.write(true).create(true).truncate(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        opts.mode(0o600);
    }
    let mut file = opts.open(path)?;
    file.write_all(bytes)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = fs::set_permissions(path, fs::Permissions::from_mode(0o600));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    #[test]
    fn single_use_pin_claims_once_and_locks_after_five_failures() {
        let dir = tempdir().unwrap();
        let store = PairingCodeStore::from_config_path(&dir.path().join("config.json"));

        let rec = store.generate_and_persist().unwrap();
        let formatted = format_display_code(&rec.code);
        assert_eq!(formatted.len(), 7);

        // Wrong code fails
        assert!(store.claim("000000").is_err());
        // Correct formatted code succeeds once
        assert_eq!(store.claim(&formatted), Ok(()));
        // Replay of same code fails because it was burned
        assert_eq!(store.claim(&rec.code), Err(ClaimError::NoActiveCode));

        // Fresh code locks out on 5th failed attempt
        let rec2 = store.generate_and_persist().unwrap();
        let wrong = if rec2.code == "111111" {
            "222222"
        } else {
            "111111"
        };
        for _ in 0..4 {
            assert_eq!(store.claim(wrong), Err(ClaimError::InvalidCode));
        }
        assert_eq!(store.claim(wrong), Err(ClaimError::LockedOut));
        assert_eq!(store.claim(&rec2.code), Err(ClaimError::NoActiveCode));
    }
}
