use anyhow::{Context, Result};
use qrcode::{render::unicode, QrCode};
use rand::RngCore;
use serde::{Deserialize, Serialize};
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use url::Url;

pub const DEFAULT_PORT: u16 = 18420;
pub const DEFAULT_BIND: &str = "0.0.0.0";
pub const DEFAULT_EVENT_BUFFER: usize = 2048;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PersistedConfig {
    pub token: String,
    pub bind: String,
    pub port: u16,
    pub workspace_root: PathBuf,
    pub agy_bin: String,
    pub device_name: String,
    pub event_buffer_size: usize,
}

#[derive(Debug, Default, Clone)]
pub struct BridgeLoadOptions {
    pub config_path: Option<PathBuf>,
    pub bind_override: Option<String>,
    pub port_override: Option<u16>,
    pub token_override: Option<String>,
    pub workspace_override: Option<PathBuf>,
    pub agy_bin_override: Option<String>,
    pub device_name_override: Option<String>,
    pub mock_acp: bool,
    pub rotate_token: bool,
}

#[derive(Debug, Clone)]
pub struct BridgeConfig {
    pub token: String,
    pub bind: String,
    pub port: u16,
    pub workspace_root: PathBuf,
    pub agy_bin: String,
    pub agy_args: Vec<String>,
    pub device_name: String,
    pub event_buffer_size: usize,
    pub mock_acp: bool,
    pub config_path: PathBuf,
}

impl BridgeConfig {
    pub fn default_config_path() -> PathBuf {
        dirs::config_dir()
            .or_else(|| std::env::var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
            .unwrap_or_else(|| PathBuf::from("."))
            .join("agy-bridge")
            .join("config.json")
    }

    pub fn default_workspace_root() -> PathBuf {
        dirs::home_dir()
            .or_else(|| std::env::var_os("HOME").map(PathBuf::from))
            .map(|h| {
                let projects = h.join("projects");
                if projects.exists() {
                    projects
                } else {
                    h
                }
            })
            .unwrap_or_else(|| std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")))
    }

    pub fn generate_token() -> String {
        let mut bytes = [0u8; 32];
        rand::rng().fill_bytes(&mut bytes);
        hex::encode(bytes)
    }

    pub fn load_or_create(opts: BridgeLoadOptions) -> Result<Self> {
        let BridgeLoadOptions {
            config_path,
            bind_override,
            port_override,
            token_override,
            workspace_override,
            agy_bin_override,
            device_name_override,
            mock_acp,
            rotate_token,
        } = opts;
        let path = config_path.unwrap_or_else(Self::default_config_path);

        let mut persisted = if path.exists() {
            let raw = fs::read_to_string(&path)
                .with_context(|| format!("Failed to read config at {}", path.display()))?;
            serde_json::from_str::<PersistedConfig>(&raw)
                .with_context(|| format!("Failed to parse config at {}", path.display()))?
        } else {
            PersistedConfig {
                token: Self::generate_token(),
                bind: DEFAULT_BIND.to_string(),
                port: DEFAULT_PORT,
                workspace_root: Self::default_workspace_root(),
                agy_bin: "agy".to_string(),
                device_name: "Android-AVF".to_string(),
                event_buffer_size: DEFAULT_EVENT_BUFFER,
            }
        };

        let mut dirty = !path.exists();

        if rotate_token {
            persisted.token = Self::generate_token();
            dirty = true;
        }
        if let Some(t) = token_override {
            persisted.token = t;
        }
        if let Some(b) = bind_override {
            persisted.bind = b;
        }
        if let Some(p) = port_override {
            persisted.port = p;
        }
        if let Some(w) = workspace_override {
            persisted.workspace_root = w;
        }
        if let Some(bin) = agy_bin_override {
            persisted.agy_bin = bin;
        }
        if let Some(name) = device_name_override {
            persisted.device_name = name;
        }

        if dirty {
            save_persisted_config(&path, &persisted)?;
        }

        Ok(Self {
            token: persisted.token,
            bind: persisted.bind,
            port: persisted.port,
            workspace_root: persisted.workspace_root,
            agy_bin: persisted.agy_bin,
            agy_args: vec!["acp".to_string()],
            device_name: persisted.device_name,
            event_buffer_size: persisted.event_buffer_size.max(64),
            mock_acp,
            config_path: path,
        })
    }

    /// Build an `agypocket://pair?...` deep link URI for QR code scanning or 1-tap clipboard pairing.
    /// Defaults to `127.0.0.1` for Android AVF Port Forwarding unless an explicit host is provided.
    pub fn pairing_uri(&self, advertised_host: Option<&str>) -> String {
        let host = advertised_host.unwrap_or("127.0.0.1");
        if let Ok(mut url) = Url::parse("agypocket://pair") {
            url.query_pairs_mut()
                .append_pair("host", host)
                .append_pair("port", &self.port.to_string())
                .append_pair("token", &self.token)
                .append_pair("name", &self.device_name);
            url.to_string()
        } else {
            format!(
                "agypocket://pair?host={}&port={}&token={}&name={}",
                host, self.port, self.token, self.device_name
            )
        }
    }

    pub fn render_pairing_qr_ascii(&self, advertised_host: Option<&str>) -> Result<String> {
        let uri = self.pairing_uri(advertised_host);
        let code = QrCode::new(uri.as_bytes()).context("Failed to encode pairing QR code")?;
        let rendered = code
            .render::<unicode::Dense1x2>()
            .dark_color(unicode::Dense1x2::Light)
            .light_color(unicode::Dense1x2::Dark)
            .quiet_zone(true)
            .build();
        Ok(rendered)
    }
}

pub fn save_persisted_config(path: &Path, cfg: &PersistedConfig) -> Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)
            .with_context(|| format!("Failed to create config dir {}", parent.display()))?;
    }
    let json = serde_json::to_string_pretty(cfg)?;
    let mut opts = OpenOptions::new();
    opts.write(true).create(true).truncate(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        opts.mode(0o600);
    }
    let mut file = opts
        .open(path)
        .with_context(|| format!("Failed to open config at {}", path.display()))?;
    file.write_all(json.as_bytes())
        .with_context(|| format!("Failed to write config to {}", path.display()))?;

    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let perms = fs::Permissions::from_mode(0o600);
        let _ = fs::set_permissions(path, perms);
    }

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    #[test]
    fn generates_64_hex_char_token_and_valid_pairing_uri() {
        let dir = tempdir().unwrap();
        let cfg_path = dir.path().join("config.json");
        let cfg = BridgeConfig::load_or_create(BridgeLoadOptions {
            config_path: Some(cfg_path.clone()),
            port_override: Some(18420),
            workspace_override: Some(dir.path().to_path_buf()),
            device_name_override: Some("Pixel-AVF".to_string()),
            mock_acp: true,
            ..Default::default()
        })
        .unwrap();

        assert_eq!(cfg.token.len(), 64);
        assert!(cfg_path.exists());

        let uri = cfg.pairing_uri(None);
        assert!(uri.starts_with("agypocket://pair?"));
        let parsed = Url::parse(&uri).unwrap();
        let pairs: std::collections::HashMap<_, _> = parsed.query_pairs().into_owned().collect();
        assert_eq!(pairs.get("host").map(String::as_str), Some("127.0.0.1"));
        assert_eq!(pairs.get("port").map(String::as_str), Some("18420"));
        assert_eq!(
            pairs.get("token").map(String::as_str),
            Some(cfg.token.as_str())
        );
        assert_eq!(pairs.get("name").map(String::as_str), Some("Pixel-AVF"));

        let qr = cfg.render_pairing_qr_ascii(None).unwrap();
        assert!(qr.lines().count() > 10);
    }
}
