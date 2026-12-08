use agy_bridge::config::{BridgeConfig, BridgeLoadOptions};
use agy_bridge::server::{build_router, AppState};
use futures_util::{SinkExt, StreamExt};
use serde_json::{json, Value};
use std::process::Command;
use tempfile::tempdir;
use tokio::net::TcpListener;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::http::HeaderValue;
use tokio_tungstenite::tungstenite::Message;

async fn spawn_test_server(workspace: std::path::PathBuf) -> (String, String) {
    let cfg_path = workspace.join(".bridge-config.json");
    let cfg = BridgeConfig::load_or_create(BridgeLoadOptions {
        config_path: Some(cfg_path),
        bind_override: Some("127.0.0.1".to_string()),
        port_override: Some(0),
        token_override: Some("a".repeat(64)),
        workspace_override: Some(workspace),
        device_name_override: Some("Test-AVF".to_string()),
        mock_acp: true,
        ..Default::default()
    })
    .unwrap();

    let token = cfg.token.clone();
    let state = AppState::new(cfg);
    let app = build_router(state);

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    tokio::spawn(async move {
        axum::serve(listener, app).await.unwrap();
    });

    (format!("127.0.0.1:{}", addr.port()), token)
}

#[tokio::test]
async fn security_rejects_missing_token_and_browser_origin() {
    let dir = tempdir().unwrap();
    let (host, token) = spawn_test_server(dir.path().to_path_buf()).await;
    let client = reqwest::Client::new();

    // 1. /health is reachable
    let health = client
        .get(format!("http://{}/health", host))
        .send()
        .await
        .unwrap();
    assert_eq!(health.status(), 200);

    // 2. /api/status rejects missing token
    let unauth = client
        .get(format!("http://{}/api/status", host))
        .send()
        .await
        .unwrap();
    assert_eq!(unauth.status(), 401);

    // 3. /api/status rejects browser Origin even with valid Bearer token
    let cswsh = client
        .get(format!("http://{}/api/status", host))
        .header("Authorization", format!("Bearer {}", token))
        .header("Origin", "https://malicious.site")
        .send()
        .await
        .unwrap();
    assert_eq!(cswsh.status(), 403);

    // 4. Valid Bearer without Origin succeeds
    let ok = client
        .get(format!("http://{}/api/status", host))
        .header("Authorization", format!("Bearer {}", token))
        .send()
        .await
        .unwrap();
    assert_eq!(ok.status(), 200);
}

#[tokio::test]
async fn websocket_acp_permission_flow_and_reconnect_replay() {
    let dir = tempdir().unwrap();
    let (host, token) = spawn_test_server(dir.path().to_path_buf()).await;

    let mut req = format!("ws://{}/ws?last_seq=0", host)
        .into_client_request()
        .unwrap();
    req.headers_mut().insert(
        "Authorization",
        HeaderValue::from_str(&format!("Bearer {}", token)).unwrap(),
    );

    let (mut ws, _) = tokio_tungstenite::connect_async(req).await.unwrap();

    // Wait for replay_complete
    let mut latest_seq = 0u64;
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if let Some(s) = v.get("seq").and_then(Value::as_u64) {
            latest_seq = latest_seq.max(s);
        }
        if v.get("kind").and_then(Value::as_str) == Some("replay_complete") {
            break;
        }
    }

    // 1. Send ACP initialize
    ws.send(Message::Text(
        json!({
            "jsonrpc": "2.0",
            "id": 1,
            "method": "initialize",
            "params": { "protocolVersion": 1, "clientInfo": { "name": "AgyPocket", "version": "0.1.0" } }
        })
        .to_string()
        .into(),
    ))
    .await
    .unwrap();

    // Wait for initialize result
    let mut init_ok = false;
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if let Some(s) = v.get("seq").and_then(Value::as_u64) {
            latest_seq = latest_seq.max(s);
        }
        if v.pointer("/payload/id") == Some(&json!(1)) {
            assert_eq!(
                v.pointer("/payload/result/protocolVersion"),
                Some(&json!(1))
            );
            init_ok = true;
            break;
        }
    }
    assert!(init_ok);

    // 2. Create session
    ws.send(Message::Text(
        json!({
            "jsonrpc": "2.0",
            "id": 2,
            "method": "session/new",
            "params": { "cwd": dir.path().to_string_lossy() }
        })
        .to_string()
        .into(),
    ))
    .await
    .unwrap();

    let mut session_id = String::new();
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if let Some(s) = v.get("seq").and_then(Value::as_u64) {
            latest_seq = latest_seq.max(s);
        }
        if v.pointer("/payload/id") == Some(&json!(2)) {
            session_id = v
                .pointer("/payload/result/sessionId")
                .and_then(Value::as_str)
                .unwrap()
                .to_string();
            break;
        }
    }
    assert!(!session_id.is_empty());

    // 2b. Switch model and thinking level via ACP `session/set_config_option`
    ws.send(Message::Text(
        json!({
            "jsonrpc": "2.0",
            "id": 21,
            "method": "session/set_config_option",
            "params": {
                "sessionId": session_id,
                "configId": "thought_level",
                "value": "xhigh"
            }
        })
        .to_string()
        .into(),
    ))
    .await
    .unwrap();

    let mut config_updated = false;
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if let Some(s) = v.get("seq").and_then(Value::as_u64) {
            latest_seq = latest_seq.max(s);
        }
        if v.pointer("/payload/id") == Some(&json!(21)) {
            let opts = v
                .pointer("/payload/result/configOptions")
                .and_then(Value::as_array)
                .unwrap();
            let thought = opts.iter().find(|o| o["id"] == "thought_level").unwrap();
            assert_eq!(thought["currentValue"], "xhigh");
            config_updated = true;
            break;
        }
    }
    assert!(config_updated);

    // Remember seq BEFORE prompt to test reconnect replay later
    let checkpoint_seq = latest_seq;

    // 3. Send prompt that triggers a permission request ("run test")
    ws.send(Message::Text(
        json!({
            "jsonrpc": "2.0",
            "id": 3,
            "method": "session/prompt",
            "params": {
                "sessionId": session_id,
                "prompt": [{ "type": "text", "text": "Please run test suite" }]
            }
        })
        .to_string()
        .into(),
    ))
    .await
    .unwrap();

    let mut saw_permission = false;
    let mut saw_completed_turn = false;
    let mut collected_text = String::new();

    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if let Some(s) = v.get("seq").and_then(Value::as_u64) {
            latest_seq = latest_seq.max(s);
        }
        let payload = &v["payload"];

        if payload.get("method").and_then(Value::as_str) == Some("session/request_permission") {
            saw_permission = true;
            let perm_id = payload["id"].clone();
            // Approve permission (as Android inline card or Notification BroadcastReceiver does)
            ws.send(Message::Text(
                json!({
                    "jsonrpc": "2.0",
                    "id": perm_id,
                    "result": {
                        "outcome": {
                            "outcome": "selected",
                            "optionId": "allow_once"
                        }
                    }
                })
                .to_string()
                .into(),
            ))
            .await
            .unwrap();
        }

        if payload
            .pointer("/params/update/sessionUpdate")
            .and_then(Value::as_str)
            == Some("agent_message_chunk")
        {
            if let Some(chunk) = payload
                .pointer("/params/update/content/text")
                .and_then(Value::as_str)
            {
                collected_text.push_str(chunk);
            }
        }

        if payload.get("id") == Some(&json!(3)) {
            assert_eq!(
                payload.pointer("/result/stopReason"),
                Some(&json!("end_turn"))
            );
            saw_completed_turn = true;
            break;
        }
    }

    assert!(
        saw_permission,
        "Expected permission request during test prompt"
    );
    assert!(saw_completed_turn, "Expected completed prompt turn");
    assert!(collected_text.contains("All 12 tests passed"));

    // Disconnect cleanly
    let _ = ws.close(None).await;

    // 4. Reconnect with `last_seq = checkpoint_seq` and verify all missed prompt events replay!
    let mut req2 = format!("ws://{}/ws?last_seq={}", host, checkpoint_seq)
        .into_client_request()
        .unwrap();
    req2.headers_mut().insert(
        "Authorization",
        HeaderValue::from_str(&format!("Bearer {}", token)).unwrap(),
    );

    let (mut ws2, _) = tokio_tungstenite::connect_async(req2).await.unwrap();
    let mut replayed_seqs = Vec::new();
    let mut replay_complete_count = 0u64;

    while let Some(Ok(Message::Text(txt))) = ws2.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        match v.get("kind").and_then(Value::as_str) {
            Some("acp") => {
                if let Some(s) = v.get("seq").and_then(Value::as_u64) {
                    assert!(s > checkpoint_seq);
                    replayed_seqs.push(s);
                }
            }
            Some("replay_complete") => {
                replay_complete_count = v
                    .pointer("/payload/replayed_count")
                    .and_then(Value::as_u64)
                    .unwrap_or(0);
                break;
            }
            _ => {}
        }
    }

    assert!(
        replayed_seqs.len() >= 4,
        "Expected replayed ACP events after screen-lock reconnect, got {:?}",
        replayed_seqs
    );
    assert_eq!(replay_complete_count as usize, replayed_seqs.len());
}

#[tokio::test]
async fn rest_workspace_files_and_git_diff_work_end_to_end() {
    let dir = tempdir().unwrap();
    let repo_dir = dir.path().join("demo-repo");
    std::fs::create_dir_all(&repo_dir).unwrap();

    // Initialize a real git repo with one committed file and one modified file
    let run_git = |args: &[&str]| {
        let status = Command::new("git")
            .args(args)
            .current_dir(&repo_dir)
            .env("GIT_AUTHOR_NAME", "Test")
            .env("GIT_AUTHOR_EMAIL", "test@example.com")
            .env("GIT_COMMITTER_NAME", "Test")
            .env("GIT_COMMITTER_EMAIL", "test@example.com")
            .status()
            .unwrap();
        assert!(status.success(), "git {:?} failed", args);
    };

    run_git(&["init", "-b", "main"]);
    std::fs::write(
        repo_dir.join("main.rs"),
        "fn main() {\n    println!(\"v1\");\n}\n",
    )
    .unwrap();
    run_git(&["add", "."]);
    run_git(&["commit", "-m", "initial"]);

    // Modify main.rs so git status & diff have live changes
    std::fs::write(
        repo_dir.join("main.rs"),
        "fn main() {\n    println!(\"v2-mobile\");\n}\n",
    )
    .unwrap();

    let (host, token) = spawn_test_server(dir.path().to_path_buf()).await;
    let client = reqwest::Client::new();
    let auth = format!("Bearer {}", token);

    let ws_resp: Value = client
        .get(format!("http://{}/api/workspaces", host))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    let workspaces = ws_resp["workspaces"].as_array().unwrap();
    assert!(workspaces
        .iter()
        .any(|w| w["name"] == "demo-repo" && w["is_git"] == true));

    let status_resp: Value = client
        .get(format!(
            "http://{}/api/git/status?workspace=demo-repo",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(status_resp["is_git"], true);
    assert_eq!(status_resp["files"][0]["path"], "main.rs");

    let diff_resp: Value = client
        .get(format!(
            "http://{}/api/git/diff?workspace=demo-repo&file=main.rs",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    let diff = diff_resp["diff"].as_str().unwrap();
    assert!(diff.contains("-    println!(\"v1\");"));
    assert!(diff.contains("+    println!(\"v2-mobile\");"));

    // Verify path traversal is rejected on /api/file
    let traversal = client
        .get(format!(
            "http://{}/api/file?workspace=demo-repo&path=../../etc/passwd",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap();
    assert_eq!(traversal.status(), 400);
}

#[tokio::test]
async fn pin_pairing_claims_token_once_and_blocks_browser_origin() {
    let dir = tempdir().unwrap();
    let (host, expected_token) = spawn_test_server(dir.path().to_path_buf()).await;
    let client = reqwest::Client::new();

    // Generate pending PIN via shared PairingCodeStore (as `agy-bridge pair` does)
    let store = agy_bridge::pairing::PairingCodeStore::from_config_path(
        &dir.path().join(".bridge-config.json"),
    );
    let pin = store.generate_and_persist().unwrap();

    // Health advertises active pairing code
    let health: Value = client
        .get(format!("http://{}/health", host))
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health["pairing_code_active"], true);

    // Browser Origin is strictly rejected even with valid PIN
    let origin_blocked = client
        .post(format!("http://{}/api/pair/claim", host))
        .header("Origin", "https://evil.example")
        .json(&json!({ "code": pin.code }))
        .send()
        .await
        .unwrap();
    assert_eq!(origin_blocked.status(), 403);

    // Valid formatted PIN (XXX-XXX) returns full Bearer token once
    let formatted = agy_bridge::pairing::format_display_code(&pin.code);
    let claimed = client
        .post(format!("http://{}/api/pair/claim", host))
        .json(&json!({ "code": formatted }))
        .send()
        .await
        .unwrap();
    assert_eq!(claimed.status(), 200);
    let claimed_json: Value = claimed.json().await.unwrap();
    assert_eq!(claimed_json["token"], expected_token);

    // Second claim with same code is rejected (single-use)
    let replay = client
        .post(format!("http://{}/api/pair/claim", host))
        .json(&json!({ "code": pin.code }))
        .send()
        .await
        .unwrap();
    assert_eq!(replay.status(), 400);
}

#[tokio::test]
async fn turbo_local_permission_preset_persists_settings_and_auto_approves() {
    let dir = tempdir().unwrap();
    let settings_file = dir.path().join("settings.json");
    let cfg_path = dir.path().join(".bridge-config.json");
    let cfg = BridgeConfig::load_or_create(BridgeLoadOptions {
        config_path: Some(cfg_path),
        bind_override: Some("127.0.0.1".to_string()),
        port_override: Some(0),
        token_override: Some("b".repeat(64)),
        workspace_override: Some(dir.path().to_path_buf()),
        device_name_override: Some("Test-AVF".to_string()),
        mock_acp: true,
        ..Default::default()
    })
    .unwrap();
    let token = cfg.token.clone();
    let state = AppState::with_cli_settings_path(cfg, Some(settings_file.clone()));
    let app = build_router(state);
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let host = format!("127.0.0.1:{}", listener.local_addr().unwrap().port());
    tokio::spawn(async move {
        axum::serve(listener, app).await.unwrap();
    });

    let client = reqwest::Client::new();
    let cfg_resp = client
        .post(format!("http://{}/api/cli/config", host))
        .header("Authorization", format!("Bearer {}", token))
        .json(&json!({
            "permission_preset": "turbo",
            "tool_permission": "always-proceed",
            "agent_mode": "accept-edits",
            "allow_non_workspace_access": true,
            "enable_terminal_sandbox": false,
            "artifact_review_policy": "always-proceed"
        }))
        .send()
        .await
        .unwrap();
    assert_eq!(cfg_resp.status(), 200);

    // Verify settings.json was written cleanly in tempdir (not host home!)
    let saved: Value =
        serde_json::from_str(&std::fs::read_to_string(&settings_file).unwrap()).unwrap();
    assert_eq!(saved["toolPermission"], "always-proceed");
    assert_eq!(saved["allowNonWorkspaceAccess"], true);
    assert!(saved["permissions"]["allow"].as_array().unwrap().len() >= 4);

    // Connect via WS and send a command prompt; Turbo should auto-approve without pausing
    let mut req = format!("ws://{}/ws?last_seq=0", host)
        .into_client_request()
        .unwrap();
    req.headers_mut().insert(
        "Authorization",
        HeaderValue::from_str(&format!("Bearer {}", token)).unwrap(),
    );
    let (mut ws, _) = tokio_tungstenite::connect_async(req).await.unwrap();
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        if v.get("kind").and_then(Value::as_str) == Some("replay_complete") {
            break;
        }
    }

    ws.send(Message::Text(
        json!({
            "jsonrpc": "2.0",
            "id": 99,
            "method": "session/prompt",
            "params": {
                "sessionId": "sess-turbo",
                "prompt": [{ "type": "text", "text": "Please run test suite in turbo mode" }]
            }
        })
        .to_string()
        .into(),
    ))
    .await
    .unwrap();

    let mut saw_permission_prompt = false;
    let mut completed = false;
    while let Some(Ok(Message::Text(txt))) = ws.next().await {
        let v: Value = serde_json::from_str(&txt).unwrap();
        let payload = &v["payload"];
        if payload.get("method").and_then(Value::as_str) == Some("session/request_permission") {
            saw_permission_prompt = true;
        }
        if payload.get("id") == Some(&json!(99)) {
            assert_eq!(
                payload.pointer("/result/stopReason"),
                Some(&json!("end_turn"))
            );
            completed = true;
            break;
        }
    }
    assert!(
        !saw_permission_prompt,
        "Turbo preset should not pause for permission prompt"
    );
    assert!(completed);
}

#[tokio::test]
async fn raw_file_download_and_adb_endpoints_enforce_security_and_validation() {
    let dir = tempdir().unwrap();
    let repo_dir = dir.path().join("apk-proj");
    std::fs::create_dir_all(&repo_dir).unwrap();
    let fake_apk_bytes = b"PK\x03\x04fake-android-apk-payload";
    std::fs::write(repo_dir.join("app-debug.apk"), fake_apk_bytes).unwrap();

    let (host, token) = spawn_test_server(dir.path().to_path_buf()).await;
    let client = reqwest::Client::new();
    let auth = format!("Bearer {}", token);

    // 1. Authorized APK download returns exact binary bytes and APK MIME type
    let dl = client
        .get(format!(
            "http://{}/api/file/download?workspace=apk-proj&path=app-debug.apk",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap();
    assert_eq!(dl.status(), 200);
    assert_eq!(
        dl.headers()
            .get("content-type")
            .and_then(|v| v.to_str().ok()),
        Some("application/vnd.android.package-archive")
    );
    assert_eq!(dl.bytes().await.unwrap().as_ref(), fake_apk_bytes);

    // 2. Traversal blocked on /api/file/download
    let trav = client
        .get(format!(
            "http://{}/api/file/download?workspace=apk-proj&path=../../etc/passwd",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap();
    assert_eq!(trav.status(), 400);

    // 3. /api/adb/status returns valid schema
    let adb_st: Value = client
        .get(format!("http://{}/api/adb/status", host))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert!(adb_st.get("adb_available").is_some());
    assert!(adb_st.get("devices").unwrap().is_array());
    assert!(adb_st.get("android_build_ready").is_some());

    // 4. /api/adb/pair rejects invalid host & non-6-digit code
    let bad_host = client
        .post(format!("http://{}/api/adb/pair", host))
        .header("Authorization", &auth)
        .json(&json!({ "host": "evil;rm -rf /", "port": 37123, "code": "123456" }))
        .send()
        .await
        .unwrap();
    assert_eq!(bad_host.status(), 400);

    let bad_code = client
        .post(format!("http://{}/api/adb/pair", host))
        .header("Authorization", &auth)
        .json(&json!({ "host": "127.0.0.1", "port": 37123, "code": "12" }))
        .send()
        .await
        .unwrap();
    assert_eq!(bad_code.status(), 400);

    // 5. Large file preview caps read at 512 KiB and sets truncated=true
    let large_text = "x".repeat(700 * 1024);
    std::fs::write(repo_dir.join("big.log"), &large_text).unwrap();
    let preview: Value = client
        .get(format!(
            "http://{}/api/file?workspace=apk-proj&path=big.log",
            host
        ))
        .header("Authorization", &auth)
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(preview["truncated"], true);
    assert_eq!(preview["content"].as_str().unwrap().len(), 512 * 1024);

    // 6. /api/adb/screenshot enforces authentication
    let unauth_shot = client
        .get(format!("http://{}/api/adb/screenshot", host))
        .send()
        .await
        .unwrap();
    assert_eq!(unauth_shot.status(), 401);
}
