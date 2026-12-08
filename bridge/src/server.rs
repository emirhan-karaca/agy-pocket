use crate::acp::{validate_acp_message_format, AcpSupervisor};
use crate::auth::{validate_no_origin, validate_request_headers};
use crate::config::BridgeConfig;
use crate::event_log::{now_millis, BridgeEvent, EventKind, EventLog};
use crate::pairing::{ClaimError, PairingCodeStore};
use crate::workspace;
use axum::body::{Body, Bytes};
use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::IntoResponse;
use axum::routing::{get, post};
use axum::{Json, Router};
use futures_util::{stream, SinkExt, StreamExt};
use serde::{Deserialize, Serialize};
use serde_json::json;
use std::path::PathBuf;
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::AsyncReadExt;
use tokio::process::Command;
use tracing::{debug, info, warn};

pub struct AppState {
    pub config: BridgeConfig,
    pub event_log: Arc<EventLog>,
    pub acp: Arc<AcpSupervisor>,
    pub pairing: Arc<PairingCodeStore>,
    pub started_at: Instant,
    pub cli_settings_path: Option<std::path::PathBuf>,
}

impl AppState {
    pub fn new(config: BridgeConfig) -> Arc<Self> {
        Self::with_cli_settings_path(config, None)
    }

    pub fn with_cli_settings_path(
        config: BridgeConfig,
        cli_settings_path: Option<std::path::PathBuf>,
    ) -> Arc<Self> {
        let event_log = Arc::new(EventLog::new(config.event_buffer_size));
        let acp = Arc::new(AcpSupervisor::start(&config, event_log.clone()));
        let pairing = Arc::new(PairingCodeStore::from_config_path(&config.config_path));
        Arc::new(Self {
            config,
            event_log,
            acp,
            pairing,
            started_at: Instant::now(),
            cli_settings_path,
        })
    }
}

pub fn build_router(state: Arc<AppState>) -> Router {
    Router::new()
        .route("/health", get(health_handler))
        .route("/ws", get(ws_handler))
        .route("/api/pair/claim", post(pair_claim_handler))
        .route("/api/status", get(status_handler))
        .route("/api/workspaces", get(workspaces_handler))
        .route("/api/files", get(files_handler))
        .route("/api/file", get(file_content_handler))
        .route("/api/file/download", get(file_download_handler))
        .route("/api/git/status", get(git_status_handler))
        .route("/api/git/diff", get(git_diff_handler))
        .route("/api/pairing", get(pairing_handler))
        .route("/api/cli/config", post(cli_config_handler))
        .route("/api/adb/status", get(adb_status_handler))
        .route("/api/adb/pair", post(adb_pair_handler))
        .route("/api/adb/connect", post(adb_connect_handler))
        .route("/api/adb/disconnect", post(adb_disconnect_handler))
        .route("/api/adb/screenshot", get(adb_screenshot_handler))
        .with_state(state)
}

#[derive(Serialize)]
struct HealthResponse {
    status: &'static str,
    version: &'static str,
    device_name: String,
    mode: String,
    acp_running: bool,
    pairing_code_active: bool,
    uptime_secs: u64,
}

async fn health_handler(State(state): State<Arc<AppState>>) -> Json<HealthResponse> {
    Json(HealthResponse {
        status: "ok",
        version: env!("CARGO_PKG_VERSION"),
        device_name: state.config.device_name.clone(),
        mode: state.acp.mode().to_string(),
        acp_running: state.acp.is_running(),
        pairing_code_active: state.pairing.active_code_if_valid().is_some(),
        uptime_secs: state.started_at.elapsed().as_secs(),
    })
}

#[derive(Deserialize)]
struct PairClaimRequest {
    code: String,
}

async fn pair_claim_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(body): Json<PairClaimRequest>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_no_origin(&headers) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    match state.pairing.claim(&body.code) {
        Ok(()) => {
            info!("Mobile client successfully paired via 6-digit PIN");
            Json(json!({
                "host": "127.0.0.1",
                "port": state.config.port,
                "token": state.config.token,
                "device_name": state.config.device_name
            }))
            .into_response()
        }
        Err(ClaimError::NoActiveCode) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Aktif eşleştirme kodu yok. Terminalde 'agy-bridge pair' çalıştırın." })),
        )
            .into_response(),
        Err(ClaimError::Expired) => (
            StatusCode::GONE,
            Json(json!({ "error": "Eşleştirme kodunun süresi doldu. Terminalde 'agy-bridge pair' ile yenileyin." })),
        )
            .into_response(),
        Err(ClaimError::LockedOut) => (
            StatusCode::TOO_MANY_REQUESTS,
            Json(json!({ "error": "Çok fazla hatalı deneme. Terminalde 'agy-bridge pair' ile yeni kod üretin." })),
        )
            .into_response(),
        Err(ClaimError::InvalidCode) => (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Eşleştirme kodu hatalı." })),
        )
            .into_response(),
    }
}

async fn status_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let (buffered_from, latest_seq, buffered_count) = state.event_log.stats();
    let last_error = state.acp.last_error().await;

    Json(json!({
        "status": "ok",
        "version": env!("CARGO_PKG_VERSION"),
        "device_name": state.config.device_name,
        "mode": state.acp.mode(),
        "acp_running": state.acp.is_running(),
        "last_error": last_error,
        "workspace_root": state.config.workspace_root.to_string_lossy(),
        "uptime_secs": state.started_at.elapsed().as_secs(),
        "event_log": {
            "buffered_from": buffered_from,
            "latest_seq": latest_seq,
            "buffered_count": buffered_count
        }
    }))
    .into_response()
}

#[derive(Deserialize)]
struct CliConfigUpdateRequest {
    model: Option<String>,
    effort: Option<String>,
    permission_preset: Option<String>,
    tool_permission: Option<String>,
    agent_mode: Option<String>,
    allow_non_workspace_access: Option<bool>,
    enable_terminal_sandbox: Option<bool>,
    artifact_review_policy: Option<String>,
}

/// Persists model / effort / local permission defaults into
/// `~/.gemini/antigravity-cli/settings.json` alongside ACP `session/set_config_option`
/// so changes remain consistent across restarts.
async fn cli_config_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(body): Json<CliConfigUpdateRequest>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let settings_path = state
        .cli_settings_path
        .clone()
        .or_else(|| std::env::var_os("AGY_CLI_SETTINGS_PATH").map(std::path::PathBuf::from))
        .unwrap_or_else(|| {
            let home = dirs::home_dir()
                .or_else(|| std::env::var_os("HOME").map(std::path::PathBuf::from))
                .unwrap_or_else(|| std::path::PathBuf::from("."));
            home.join(".gemini")
                .join("antigravity-cli")
                .join("settings.json")
        });

    let mut doc = if settings_path.exists() {
        std::fs::read_to_string(&settings_path)
            .ok()
            .and_then(|s| serde_json::from_str::<serde_json::Value>(&s).ok())
            .filter(|v| v.is_object())
            .unwrap_or_else(|| json!({}))
    } else {
        json!({})
    };

    if let Some(obj) = doc.as_object_mut() {
        if let Some(m) = body.model.filter(|s| !s.trim().is_empty()) {
            obj.insert("model".to_string(), json!(m));
        }
        if let Some(e) = body.effort.filter(|s| !s.trim().is_empty()) {
            obj.insert("effort".to_string(), json!(e));
        }
        if let Some(tp) = body.tool_permission.filter(|s| !s.trim().is_empty()) {
            obj.insert("toolPermission".to_string(), json!(tp));
        }
        if let Some(mode) = body.agent_mode {
            obj.insert("agentMode".to_string(), json!(mode));
        }
        if let Some(allow_non_ws) = body.allow_non_workspace_access {
            obj.insert("allowNonWorkspaceAccess".to_string(), json!(allow_non_ws));
        }
        if let Some(sandbox) = body.enable_terminal_sandbox {
            obj.insert("enableTerminalSandbox".to_string(), json!(sandbox));
        }
        if let Some(policy) = body.artifact_review_policy.filter(|s| !s.trim().is_empty()) {
            obj.insert("artifactReviewPolicy".to_string(), json!(policy));
        }
        if let Some(ref preset) = body.permission_preset {
            let is_turbo = preset.eq_ignore_ascii_case("turbo");
            if is_turbo {
                obj.insert(
                    "permissions".to_string(),
                    json!({
                        "allow": [
                            "command(*)",
                            "read_file(*)",
                            "write_file(*)",
                            "read_url(*)",
                            "execute_url(*)",
                            "mcp(*)"
                        ]
                    }),
                );
            } else {
                obj.remove("permissions");
            }
            state.acp.set_skip_permissions(is_turbo);
        }
    }

    if let Some(parent) = settings_path.parent() {
        if let Err(e) = std::fs::create_dir_all(parent) {
            return (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(json!({ "error": e.to_string() })),
            )
                .into_response();
        }
    }

    match serde_json::to_string_pretty(&doc)
        .and_then(|s| std::fs::write(&settings_path, s).map_err(serde_json::Error::io))
    {
        Ok(()) => Json(json!({
            "status": "ok",
            "path": settings_path.to_string_lossy()
        }))
        .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
struct PairingQuery {
    host: Option<String>,
}

async fn pairing_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<PairingQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }
    let uri = state.config.pairing_uri(q.host.as_deref());
    Json(json!({
        "pairing_uri": uri,
        "device_name": state.config.device_name,
        "port": state.config.port
    }))
    .into_response()
}

async fn workspaces_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    match workspace::list_workspaces(&state.config.workspace_root).await {
        Ok(list) => Json(json!({ "workspaces": list })).into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
struct FilesQuery {
    workspace: Option<String>,
    path: Option<String>,
}

async fn files_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<FilesQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let root = state.config.workspace_root.clone();
    let workspace_arg = q.workspace.clone();
    let sub = q.path.unwrap_or_default();
    let res = tokio::task::spawn_blocking(move || {
        let ws_dir = workspace::resolve_workspace(&root, workspace_arg.as_deref())?;
        let entries = workspace::list_files(&ws_dir, &sub)?;
        Ok::<_, anyhow::Error>((ws_dir, sub, entries))
    })
    .await;

    match res {
        Ok(Ok((ws_dir, sub, entries))) => Json(json!({
            "workspace": ws_dir.to_string_lossy(),
            "path": sub,
            "entries": entries
        }))
        .into_response(),
        Ok(Err(e)) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
struct FileContentQuery {
    workspace: Option<String>,
    path: String,
}

async fn file_content_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<FileContentQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let root = state.config.workspace_root.clone();
    let workspace_arg = q.workspace.clone();
    let path_arg = q.path.clone();
    let res = tokio::task::spawn_blocking(move || {
        let ws_dir = workspace::resolve_workspace(&root, workspace_arg.as_deref())?;
        workspace::read_file_preview(&ws_dir, &path_arg)
    })
    .await;

    match res {
        Ok(Ok(content)) => Json(content).into_response(),
        Ok(Err(e)) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

const MAX_DOWNLOAD_BYTES: u64 = 512 * 1024 * 1024; // 512 MiB cap for built APKs
const DOWNLOAD_CHUNK_BYTES: usize = 64 * 1024;

fn guess_content_type(path: &std::path::Path) -> &'static str {
    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase());
    match ext.as_deref() {
        Some("apk") => "application/vnd.android.package-archive",
        Some("png") => "image/png",
        Some("jpg") | Some("jpeg") => "image/jpeg",
        Some("webp") => "image/webp",
        Some("gif") => "image/gif",
        Some("html") | Some("htm") => "text/html; charset=utf-8",
        Some("css") => "text/css; charset=utf-8",
        Some("js") => "application/javascript; charset=utf-8",
        Some("json") => "application/json; charset=utf-8",
        Some("txt") | Some("md") | Some("log") => "text/plain; charset=utf-8",
        _ => "application/octet-stream",
    }
}

async fn file_download_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<FileContentQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let root = state.config.workspace_root.clone();
    let workspace_arg = q.workspace.clone();
    let path_arg = q.path.clone();
    let resolved = tokio::task::spawn_blocking(move || {
        let ws_dir = workspace::resolve_workspace(&root, workspace_arg.as_deref())?;
        workspace::resolve_confined(&ws_dir, &path_arg)
    })
    .await;

    let target = match resolved {
        Ok(Ok(p)) if p.is_file() => p,
        Ok(Ok(_)) => {
            return (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": "Target is not a file" })),
            )
                .into_response()
        }
        Ok(Err(e)) => {
            return (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": e.to_string() })),
            )
                .into_response()
        }
        Err(e) => {
            return (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(json!({ "error": e.to_string() })),
            )
                .into_response()
        }
    };

    let meta = match tokio::fs::metadata(&target).await {
        Ok(m) => m,
        Err(e) => {
            return (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(json!({ "error": e.to_string() })),
            )
                .into_response()
        }
    };
    if meta.len() > MAX_DOWNLOAD_BYTES {
        return (
            StatusCode::PAYLOAD_TOO_LARGE,
            Json(json!({ "error": "File exceeds 512 MiB download limit" })),
        )
            .into_response();
    }

    match tokio::fs::File::open(&target).await {
        Ok(file) => {
            let content_type = guess_content_type(&target);
            let mut resp_headers = HeaderMap::new();
            if let Ok(val) = content_type.parse() {
                resp_headers.insert(header::CONTENT_TYPE, val);
            }
            if let Ok(len_val) = meta.len().to_string().parse() {
                resp_headers.insert(header::CONTENT_LENGTH, len_val);
            }
            let byte_stream = stream::try_unfold(file, |mut f| async move {
                let mut buf = vec![0u8; DOWNLOAD_CHUNK_BYTES];
                let n = f.read(&mut buf).await?;
                if n == 0 {
                    Ok::<Option<(Bytes, tokio::fs::File)>, std::io::Error>(None)
                } else {
                    buf.truncate(n);
                    Ok(Some((Bytes::from(buf), f)))
                }
            });
            (StatusCode::OK, resp_headers, Body::from_stream(byte_stream)).into_response()
        }
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

#[derive(Serialize)]
struct AdbDeviceInfo {
    serial: String,
    state: String,
    detail: String,
}

#[derive(Deserialize)]
struct AdbPairRequest {
    host: Option<String>,
    port: u16,
    code: String,
}

#[derive(Deserialize)]
struct AdbConnectRequest {
    host: Option<String>,
    port: u16,
}

fn sanitize_adb_host(raw: Option<&str>) -> Result<String, &'static str> {
    let h = raw.unwrap_or("127.0.0.1").trim();
    if h.is_empty() || h == "localhost" || h.parse::<std::net::IpAddr>().is_ok() {
        Ok(if h.is_empty() {
            "127.0.0.1".to_string()
        } else {
            h.to_string()
        })
    } else {
        Err("Gecersiz ADB host adresi (yalnizca 127.0.0.1 veya gecerli IP kabul edilir)")
    }
}

async fn command_exists(bin: &str) -> bool {
    let check_arg = match bin {
        "java" => "-version",
        "aapt2" => "version",
        _ => "--version",
    };
    tokio::time::timeout(
        Duration::from_secs(3),
        Command::new(bin).arg(check_arg).output(),
    )
    .await
    .map(|res| res.is_ok())
    .unwrap_or(false)
}

fn detect_android_sdk_home() -> Option<String> {
    for key in ["ANDROID_HOME", "ANDROID_SDK_ROOT"] {
        if let Ok(val) = std::env::var(key) {
            if !val.trim().is_empty() && PathBuf::from(&val).is_dir() {
                return Some(val);
            }
        }
    }
    let home = dirs::home_dir().or_else(|| std::env::var_os("HOME").map(PathBuf::from))?;
    for candidate in [home.join("android-sdk"), home.join("Android").join("Sdk")] {
        if candidate.is_dir() {
            return Some(candidate.to_string_lossy().to_string());
        }
    }
    None
}

async fn list_adb_devices() -> (bool, Vec<AdbDeviceInfo>) {
    let out = tokio::time::timeout(
        Duration::from_secs(5),
        Command::new("adb").args(["devices", "-l"]).output(),
    )
    .await;

    let Ok(Ok(output)) = out else {
        return (false, Vec::new());
    };

    let stdout = String::from_utf8_lossy(&output.stdout);
    let mut devices = Vec::new();
    for line in stdout.lines().skip(1) {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('*') {
            continue;
        }
        let mut parts = trimmed.split_whitespace();
        let Some(serial) = parts.next() else { continue };
        let Some(state) = parts.next() else { continue };
        let detail = parts.collect::<Vec<_>>().join(" ");
        devices.push(AdbDeviceInfo {
            serial: serial.to_string(),
            state: state.to_string(),
            detail,
        });
    }
    (true, devices)
}

async fn adb_status_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let (adb_available, devices) = list_adb_devices().await;
    let connected = devices.iter().any(|d| d.state == "device");
    let java_available = command_exists("java").await;
    let gradle_available = command_exists("gradle").await;
    let aapt2_available = command_exists("aapt2").await;
    let android_sdk_home = detect_android_sdk_home();
    let android_build_ready = java_available && android_sdk_home.is_some();

    Json(json!({
        "adb_available": adb_available,
        "connected": connected,
        "devices": devices,
        "java_available": java_available,
        "gradle_available": gradle_available,
        "aapt2_available": aapt2_available,
        "android_sdk_home": android_sdk_home,
        "android_build_ready": android_build_ready
    }))
    .into_response()
}

async fn adb_pair_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(body): Json<AdbPairRequest>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let host = match sanitize_adb_host(body.host.as_deref()) {
        Ok(h) => h,
        Err(e) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))).into_response(),
    };
    if body.port == 0 {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Gecerli bir eslestirme portu girin" })),
        )
            .into_response();
    }
    let clean_code: String = body.code.chars().filter(|c| c.is_ascii_digit()).collect();
    if clean_code.len() != 6 {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Eslestirme kodu 6 haneli rakam olmalidir" })),
        )
            .into_response();
    }

    let addr = format!("{}:{}", host, body.port);
    let res = tokio::time::timeout(
        Duration::from_secs(15),
        Command::new("adb")
            .args(["pair", &addr, &clean_code])
            .output(),
    )
    .await;

    match res {
        Ok(Ok(out)) => {
            let combined = format!(
                "{}{}",
                String::from_utf8_lossy(&out.stdout),
                String::from_utf8_lossy(&out.stderr)
            )
            .trim()
            .to_string();
            let ok = out.status.success() && combined.to_lowercase().contains("successfully paired");
            let status = if ok { StatusCode::OK } else { StatusCode::BAD_REQUEST };
            (status, Json(json!({ "ok": ok, "output": combined }))).into_response()
        }
        Ok(Err(e)) => (
            StatusCode::SERVICE_UNAVAILABLE,
            Json(json!({ "ok": false, "error": format!("adb calistirilamadi (android-tools kurulu mu?): {}", e) })),
        )
            .into_response(),
        Err(_) => (
            StatusCode::GATEWAY_TIMEOUT,
            Json(json!({ "ok": false, "error": "adb pair zaman asimina ugradi" })),
        )
            .into_response(),
    }
}

async fn adb_connect_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Json(body): Json<AdbConnectRequest>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let host = match sanitize_adb_host(body.host.as_deref()) {
        Ok(h) => h,
        Err(e) => return (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))).into_response(),
    };
    if body.port == 0 {
        return (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Gecerli bir ADB baglanti portu girin" })),
        )
            .into_response();
    }

    let addr = format!("{}:{}", host, body.port);
    let res = tokio::time::timeout(
        Duration::from_secs(10),
        Command::new("adb").args(["connect", &addr]).output(),
    )
    .await;

    match res {
        Ok(Ok(out)) => {
            let combined = format!(
                "{}{}",
                String::from_utf8_lossy(&out.stdout),
                String::from_utf8_lossy(&out.stderr)
            )
            .trim()
            .to_string();
            let lower = combined.to_lowercase();
            let ok = out.status.success()
                && (lower.contains("connected to") || lower.contains("already connected"));
            let (_, devices) = list_adb_devices().await;
            let status = if ok { StatusCode::OK } else { StatusCode::BAD_REQUEST };
            (
                status,
                Json(json!({ "ok": ok, "output": combined, "devices": devices })),
            )
                .into_response()
        }
        Ok(Err(e)) => (
            StatusCode::SERVICE_UNAVAILABLE,
            Json(json!({ "ok": false, "error": format!("adb calistirilamadi (android-tools kurulu mu?): {}", e) })),
        )
            .into_response(),
        Err(_) => (
            StatusCode::GATEWAY_TIMEOUT,
            Json(json!({ "ok": false, "error": "adb connect zaman asimina ugradi" })),
        )
            .into_response(),
    }
}

async fn adb_disconnect_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let _ = tokio::time::timeout(
        Duration::from_secs(5),
        Command::new("adb").arg("disconnect").output(),
    )
    .await;
    let (_, devices) = list_adb_devices().await;
    Json(json!({ "ok": true, "output": "disconnected", "devices": devices })).into_response()
}

#[derive(Deserialize)]
struct AdbScreenshotQuery {
    live: Option<bool>,
}

async fn adb_screenshot_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<AdbScreenshotQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    if q.live.unwrap_or(false) {
        let res = tokio::time::timeout(
            Duration::from_secs(10),
            Command::new("adb")
                .args(["exec-out", "screencap", "-p"])
                .output(),
        )
        .await;
        match res {
            Ok(Ok(out)) if out.status.success() && out.stdout.starts_with(b"\x89PNG") => {
                let mut resp_headers = HeaderMap::new();
                if let Ok(val) = "image/png".parse() {
                    resp_headers.insert(header::CONTENT_TYPE, val);
                }
                return (StatusCode::OK, resp_headers, out.stdout).into_response();
            }
            Ok(Ok(out)) => {
                let err = String::from_utf8_lossy(&out.stderr).trim().to_string();
                return (
                    StatusCode::BAD_REQUEST,
                    Json(json!({
                        "error": if err.is_empty() { "Canli ADB ekran goruntusu alinamadi (cihaz bagli mi?)".to_string() } else { err }
                    })),
                )
                    .into_response();
            }
            Ok(Err(e)) => {
                return (
                    StatusCode::SERVICE_UNAVAILABLE,
                    Json(json!({ "error": format!("adb calistirilamadi: {}", e) })),
                )
                    .into_response();
            }
            Err(_) => {
                return (
                    StatusCode::GATEWAY_TIMEOUT,
                    Json(json!({ "error": "ADB ekran goruntusu zaman asimina ugradi" })),
                )
                    .into_response();
            }
        }
    }

    let path = PathBuf::from("/tmp/agy-android-test/screen.png");
    match tokio::fs::read(&path).await {
        Ok(bytes) if bytes.starts_with(b"\x89PNG") => {
            let mut resp_headers = HeaderMap::new();
            if let Ok(val) = "image/png".parse() {
                resp_headers.insert(header::CONTENT_TYPE, val);
            }
            (StatusCode::OK, resp_headers, bytes).into_response()
        }
        Ok(_) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Gecerli bir test ekran goruntusu bulunamadi." })),
        )
            .into_response(),
        Err(_) => (
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Henuz agy-android-test ekran goruntusu yok (/tmp/agy-android-test/screen.png)." })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
struct GitQuery {
    workspace: Option<String>,
    file: Option<String>,
}

async fn git_status_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<GitQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let ws_dir =
        match workspace::resolve_workspace(&state.config.workspace_root, q.workspace.as_deref()) {
            Ok(d) => d,
            Err(e) => {
                return (
                    StatusCode::BAD_REQUEST,
                    Json(json!({ "error": e.to_string() })),
                )
                    .into_response()
            }
        };

    match workspace::git_status(&ws_dir).await {
        Ok(st) => Json(st).into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

async fn git_diff_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<GitQuery>,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let ws_dir =
        match workspace::resolve_workspace(&state.config.workspace_root, q.workspace.as_deref()) {
            Ok(d) => d,
            Err(e) => {
                return (
                    StatusCode::BAD_REQUEST,
                    Json(json!({ "error": e.to_string() })),
                )
                    .into_response()
            }
        };

    match workspace::git_diff(&ws_dir, q.file.as_deref()).await {
        Ok(diff) => Json(diff).into_response(),
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": e.to_string() })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
struct WsQuery {
    last_seq: Option<u64>,
}

async fn ws_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    Query(q): Query<WsQuery>,
    ws: WebSocketUpgrade,
) -> impl IntoResponse {
    if let Err((code, msg)) = validate_request_headers(&headers, &state.config.token) {
        warn!("Rejected WebSocket upgrade: {} ({})", code, msg);
        return (code, Json(json!({ "error": msg }))).into_response();
    }

    let last_seq = q.last_seq.unwrap_or(0);
    ws.on_upgrade(move |socket| handle_ws_connection(socket, state, last_seq))
}

async fn handle_ws_connection(socket: WebSocket, state: Arc<AppState>, last_seq: u64) {
    info!(last_seq, "Authenticated mobile WebSocket client connected");
    let (mut ws_tx, mut ws_rx) = socket.split();

    let (snapshot, mut live_rx) = state.event_log.subscribe_and_replay(last_seq);

    // 1. Send immediate bridge status snapshot
    let status_envelope = BridgeEvent {
        seq: 0,
        ts: now_millis(),
        kind: EventKind::BridgeStatus,
        payload: json!({
            "acp_running": state.acp.is_running(),
            "mode": state.acp.mode(),
            "device_name": state.config.device_name,
            "workspace_root": state.config.workspace_root.to_string_lossy(),
            "buffered_from": snapshot.buffered_from,
            "latest_seq": snapshot.latest_seq
        }),
    };
    if send_json_frame(&mut ws_tx, &status_envelope).await.is_err() {
        return;
    }

    // 2. Replay missed events since `last_seq`
    let mut last_sent_seq = last_seq;
    let replayed_count = snapshot.events.len();
    for ev in snapshot.events {
        last_sent_seq = last_sent_seq.max(ev.seq);
        if send_json_frame(&mut ws_tx, &ev).await.is_err() {
            return;
        }
    }

    // 3. Emit replay_complete sentinel
    let replay_done = BridgeEvent {
        seq: 0,
        ts: now_millis(),
        kind: EventKind::ReplayComplete,
        payload: json!({
            "replayed_count": replayed_count,
            "latest_seq": snapshot.latest_seq,
            "gap_detected": snapshot.gap_detected
        }),
    };
    if send_json_frame(&mut ws_tx, &replay_done).await.is_err() {
        return;
    }

    // 4. Bidirectional loop: live EventLog -> WS and WS -> ACP
    loop {
        tokio::select! {
            live = live_rx.recv() => {
                match live {
                    Ok(ev) => {
                        if ev.seq > last_sent_seq {
                            last_sent_seq = ev.seq;
                            if send_json_frame(&mut ws_tx, &ev).await.is_err() {
                                break;
                            }
                        }
                    }
                    Err(tokio::sync::broadcast::error::RecvError::Lagged(skipped)) => {
                        warn!("WebSocket client lagged by {} events", skipped);
                        let lag_notice = BridgeEvent {
                            seq: 0,
                            ts: now_millis(),
                            kind: EventKind::BridgeStatus,
                            payload: json!({ "lagged_events": skipped })
                        };
                        if send_json_frame(&mut ws_tx, &lag_notice).await.is_err() {
                            break;
                        }
                    }
                    Err(tokio::sync::broadcast::error::RecvError::Closed) => break,
                }
            }
            incoming = ws_rx.next() => {
                match incoming {
                    Some(Ok(Message::Text(text))) => {
                        match validate_acp_message_format(&text) {
                            Ok(val) => {
                                // Handle lightweight bridge ping locally
                                if val.get("type").and_then(|t| t.as_str()) == Some("ping") {
                                    let pong = json!({ "type": "pong", "ts": now_millis() });
                                    if ws_tx.send(Message::Text(pong.to_string().into())).await.is_err() {
                                        break;
                                    }
                                    continue;
                                }
                                debug!("Forwarding client ACP frame to supervisor");
                                if let Err(e) = state.acp.send_client_message(val).await {
                                    warn!("Failed forwarding frame to ACP: {}", e);
                                }
                            }
                            Err(e) => {
                                warn!("Ignored invalid JSON from WS client: {}", e);
                            }
                        }
                    }
                    Some(Ok(Message::Ping(bytes))) => {
                        if ws_tx.send(Message::Pong(bytes)).await.is_err() {
                            break;
                        }
                    }
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Err(e)) => {
                        debug!("WebSocket read error: {}", e);
                        break;
                    }
                    _ => {}
                }
            }
        }
    }

    info!("Mobile WebSocket client disconnected");
}

async fn send_json_frame<S, T>(sink: &mut S, value: &T) -> Result<(), ()>
where
    S: SinkExt<Message> + Unpin,
    T: Serialize,
{
    let text = serde_json::to_string(value).map_err(|_| ())?;
    sink.send(Message::Text(text.into())).await.map_err(|_| ())
}
