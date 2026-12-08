use crate::config::BridgeConfig;
use crate::event_log::{EventKind, EventLog};
use anyhow::{anyhow, Context, Result};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::process::Stdio;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::Command;
use tokio::sync::{mpsc, oneshot, watch, Mutex};
use tracing::{error, info, warn};

pub struct AcpSupervisor {
    inbound_tx: mpsc::Sender<Value>,
    running: Arc<AtomicBool>,
    mode: String,
    last_error: Arc<Mutex<Option<String>>>,
    skip_permissions_tx: watch::Sender<bool>,
}

impl AcpSupervisor {
    pub fn start(cfg: &BridgeConfig, event_log: Arc<EventLog>) -> Self {
        let (inbound_tx, inbound_rx) = mpsc::channel::<Value>(256);
        let initial_skip = cfg
            .agy_args
            .iter()
            .any(|a| a == "--dangerously-skip-permissions");
        let (skip_permissions_tx, skip_permissions_rx) = watch::channel(initial_skip);
        let running = Arc::new(AtomicBool::new(false));
        let last_error = Arc::new(Mutex::new(None));
        let mode = if cfg.mock_acp { "mock" } else { "acp" }.to_string();

        if cfg.mock_acp {
            running.store(true, Ordering::SeqCst);
            let log_clone = event_log.clone();
            let workspace_root = cfg.workspace_root.to_string_lossy().to_string();
            tokio::spawn(async move {
                run_mock_acp(inbound_rx, log_clone, workspace_root, skip_permissions_rx).await;
            });
        } else {
            let ctx = RealAcpContext {
                bin: cfg.agy_bin.clone(),
                base_args: cfg.agy_args.clone(),
                cwd: cfg.workspace_root.clone(),
                event_log: event_log.clone(),
                running: running.clone(),
                last_error: last_error.clone(),
            };
            tokio::spawn(async move {
                run_real_acp_supervisor(ctx, inbound_rx, skip_permissions_rx).await;
            });
        }

        Self {
            inbound_tx,
            running,
            mode,
            last_error,
            skip_permissions_tx,
        }
    }

    pub fn set_skip_permissions(&self, skip: bool) {
        if *self.skip_permissions_tx.borrow() != skip {
            let _ = self.skip_permissions_tx.send(skip);
        }
    }

    pub async fn send_client_message(&self, msg: Value) -> Result<()> {
        self.inbound_tx
            .send(msg)
            .await
            .map_err(|_| anyhow!("ACP supervisor channel closed"))
    }

    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::SeqCst)
    }

    pub fn mode(&self) -> &str {
        &self.mode
    }

    pub async fn last_error(&self) -> Option<String> {
        self.last_error.lock().await.clone()
    }
}

struct RealAcpContext {
    bin: String,
    base_args: Vec<String>,
    cwd: std::path::PathBuf,
    event_log: Arc<EventLog>,
    running: Arc<AtomicBool>,
    last_error: Arc<Mutex<Option<String>>>,
}

async fn run_real_acp_supervisor(
    ctx: RealAcpContext,
    mut inbound_rx: mpsc::Receiver<Value>,
    mut skip_permissions_rx: watch::Receiver<bool>,
) {
    let RealAcpContext {
        bin,
        base_args,
        cwd,
        event_log,
        running,
        last_error,
    } = ctx;
    let mut backoff_secs = 1u64;

    loop {
        let skip_perms = *skip_permissions_rx.borrow_and_update();
        let mut args: Vec<String> = base_args
            .iter()
            .filter(|a| a.as_str() != "--dangerously-skip-permissions")
            .cloned()
            .collect();
        if skip_perms {
            args.push("--dangerously-skip-permissions".to_string());
        }
        info!(bin = %bin, args = ?args, cwd = %cwd.display(), "Starting agy acp subprocess");

        let spawn_res = Command::new(&bin)
            .args(&args)
            .current_dir(&cwd)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true)
            .spawn();

        let mut child = match spawn_res {
            Ok(c) => {
                backoff_secs = 1;
                running.store(true, Ordering::SeqCst);
                *last_error.lock().await = None;
                event_log.push(
                    EventKind::BridgeStatus,
                    json!({
                        "acp_running": true,
                        "mode": "acp",
                        "message": "agy acp process started"
                    }),
                );
                c
            }
            Err(err) => {
                let msg = format!("Failed to spawn '{}': {}", bin, err);
                error!("{}", msg);
                running.store(false, Ordering::SeqCst);
                *last_error.lock().await = Some(msg.clone());
                event_log.push(
                    EventKind::BridgeStatus,
                    json!({
                        "acp_running": false,
                        "mode": "acp",
                        "error": msg
                    }),
                );

                // Drain any pending client requests while waiting so callers don't hang silently
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(backoff_secs)) => {}
                    maybe_msg = inbound_rx.recv() => {
                        match maybe_msg {
                            Some(req) => {
                                if let Some(id) = req.get("id").cloned() {
                                    event_log.push(EventKind::Acp, json!({
                                        "jsonrpc": "2.0",
                                        "id": id,
                                        "error": {
                                            "code": -32001,
                                            "message": format!("agy acp is not running: {}", msg)
                                        }
                                    }));
                                }
                            }
                            None => return,
                        }
                    }
                }
                backoff_secs = (backoff_secs * 2).min(15);
                continue;
            }
        };

        let (Some(mut stdin), Some(stdout), Some(stderr)) =
            (child.stdin.take(), child.stdout.take(), child.stderr.take())
        else {
            error!("Spawned agy acp process was missing stdio pipes; restarting");
            running.store(false, Ordering::SeqCst);
            let _ = child.kill().await;
            tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
            backoff_secs = (backoff_secs * 2).min(15);
            continue;
        };

        let log_stdout = event_log.clone();
        let stdout_task = tokio::spawn(async move {
            let mut lines = BufReader::new(stdout).lines();
            while let Ok(Some(line)) = lines.next_line().await {
                let trimmed = line.trim();
                if trimmed.is_empty() {
                    continue;
                }
                match serde_json::from_str::<Value>(trimmed) {
                    Ok(val) => {
                        log_stdout.push(EventKind::Acp, val);
                    }
                    Err(e) => {
                        warn!("Non-JSON line from agy acp stdout ({}): {}", e, trimmed);
                    }
                }
            }
        });

        let err_holder = last_error.clone();
        let stderr_task = tokio::spawn(async move {
            let mut lines = BufReader::new(stderr).lines();
            while let Ok(Some(line)) = lines.next_line().await {
                if !line.trim().is_empty() {
                    warn!(target: "agy_acp_stderr", "{}", line);
                    *err_holder.lock().await = Some(line);
                }
            }
        });

        loop {
            tokio::select! {
                maybe_msg = inbound_rx.recv() => {
                    match maybe_msg {
                        Some(msg) => {
                            if let Ok(mut serialized) = serde_json::to_string(&msg) {
                                serialized.push('\n');
                                if let Err(e) = stdin.write_all(serialized.as_bytes()).await {
                                    error!("Failed writing to agy acp stdin: {}", e);
                                    break;
                                }
                                let _ = stdin.flush().await;
                            }
                        }
                        None => {
                            let _ = child.kill().await;
                            return;
                        }
                    }
                }
                status = child.wait() => {
                    warn!("agy acp subprocess exited with {:?}", status);
                    break;
                }
                changed = skip_permissions_rx.changed() => {
                    if changed.is_ok() {
                        info!("Local permission mode changed; restarting agy acp");
                        let _ = child.kill().await;
                        backoff_secs = 1;
                        break;
                    }
                }
            }
        }

        running.store(false, Ordering::SeqCst);
        let _ = stdout_task.await;
        let _ = stderr_task.await;

        event_log.push(
            EventKind::BridgeStatus,
            json!({
                "acp_running": false,
                "mode": "acp",
                "message": "agy acp exited; restarting shortly"
            }),
        );

        tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
        backoff_secs = (backoff_secs * 2).min(15);
    }
}

/// Realistic built-in ACP JSON-RPC 2.0 simulator used for local development, CI tests,
/// and testing the Android app without requiring a live `agy` binary on Windows.
async fn run_mock_acp(
    mut inbound_rx: mpsc::Receiver<Value>,
    event_log: Arc<EventLog>,
    default_workspace: String,
    skip_permissions_rx: watch::Receiver<bool>,
) {
    let session_counter = Arc::new(AtomicU64::new(1));
    let perm_id_counter = Arc::new(AtomicU64::new(10_000));
    let pending_perms: Arc<Mutex<HashMap<String, oneshot::Sender<Value>>>> =
        Arc::new(Mutex::new(HashMap::new()));
    let active_cancel: Arc<Mutex<HashMap<String, Arc<AtomicBool>>>> =
        Arc::new(Mutex::new(HashMap::new()));
    let sessions: Arc<Mutex<HashMap<String, String>>> = Arc::new(Mutex::new(HashMap::new()));
    let selected_model = Arc::new(Mutex::new("gemini-4-neon".to_string()));
    let selected_effort = Arc::new(Mutex::new("medium".to_string()));

    event_log.push(
        EventKind::BridgeStatus,
        json!({
            "acp_running": true,
            "mode": "mock",
            "message": "Mock ACP engine ready"
        }),
    );

    while let Some(msg) = inbound_rx.recv().await {
        // Case 1: Client response to an agent-initiated request (e.g., `session/request_permission`)
        if msg.get("method").is_none() && msg.get("id").is_some() {
            let id_key = canonical_id(&msg["id"]);
            if let Some(tx) = pending_perms.lock().await.remove(&id_key) {
                let _ = tx.send(msg);
            }
            continue;
        }

        let method = msg
            .get("method")
            .and_then(Value::as_str)
            .unwrap_or_default()
            .to_string();
        let id = msg.get("id").cloned();
        let params = msg.get("params").cloned().unwrap_or_else(|| json!({}));

        match method.as_str() {
            "initialize" => {
                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "result": {
                                "protocolVersion": 1,
                                "agentInfo": {
                                    "name": "Antigravity CLI (Mock ACP)",
                                    "version": "1.2.15-mock"
                                },
                                "agentCapabilities": {
                                    "loadSession": true,
                                    "promptCapabilities": {
                                        "embeddedContext": true
                                    }
                                }
                            }
                        }),
                    );
                }
            }
            "session/new" => {
                let n = session_counter.fetch_add(1, Ordering::SeqCst);
                let session_id = format!("sess-{}", n);
                let cwd = params
                    .get("cwd")
                    .and_then(Value::as_str)
                    .unwrap_or(&default_workspace)
                    .to_string();
                sessions
                    .lock()
                    .await
                    .insert(session_id.clone(), cwd.clone());

                let cur_model = selected_model.lock().await.clone();
                let cur_effort = selected_effort.lock().await.clone();

                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "result": {
                                "sessionId": session_id,
                                "cwd": cwd,
                                "configOptions": mock_config_options(&cur_model, &cur_effort)
                            }
                        }),
                    );
                }
            }
            "session/load" => {
                let session_id = params
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .unwrap_or("sess-1")
                    .to_string();
                let cur_model = selected_model.lock().await.clone();
                let cur_effort = selected_effort.lock().await.clone();
                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "result": {
                                "sessionId": session_id,
                                "configOptions": mock_config_options(&cur_model, &cur_effort)
                            }
                        }),
                    );
                }
            }
            "session/set_config_option" => {
                let config_id = params
                    .get("configId")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                let value = params
                    .get("value")
                    .and_then(Value::as_str)
                    .unwrap_or_default()
                    .to_string();

                if config_id == "model" && !value.is_empty() {
                    *selected_model.lock().await = value;
                } else if (config_id == "thought_level"
                    || config_id == "thinking"
                    || config_id == "effort")
                    && !value.is_empty()
                {
                    *selected_effort.lock().await = value;
                }

                let cur_model = selected_model.lock().await.clone();
                let cur_effort = selected_effort.lock().await.clone();
                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "result": {
                                "configOptions": mock_config_options(&cur_model, &cur_effort)
                            }
                        }),
                    );
                }
            }
            "session/set_model" => {
                if let Some(model_id) = params.get("modelId").and_then(Value::as_str) {
                    *selected_model.lock().await = model_id.to_string();
                }
                let cur_model = selected_model.lock().await.clone();
                let cur_effort = selected_effort.lock().await.clone();
                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "result": {
                                "configOptions": mock_config_options(&cur_model, &cur_effort)
                            }
                        }),
                    );
                }
            }
            "session/cancel" => {
                let session_id = params
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                if let Some(flag) = active_cancel.lock().await.get(session_id) {
                    flag.store(true, Ordering::SeqCst);
                }
            }
            "session/prompt" => {
                let Some(req_id) = id else { continue };
                let session_id = params
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .unwrap_or("sess-1")
                    .to_string();
                let prompt_text = extract_prompt_text(&params);

                let cancel_flag = Arc::new(AtomicBool::new(false));
                active_cancel
                    .lock()
                    .await
                    .insert(session_id.clone(), cancel_flag.clone());

                let log = event_log.clone();
                let perms = pending_perms.clone();
                let perm_ids = perm_id_counter.clone();
                let auto_approve = *skip_permissions_rx.borrow();

                tokio::spawn(async move {
                    // 1. Stream agent thought chunk
                    push_update(
                        &log,
                        &session_id,
                        json!({
                            "sessionUpdate": "agent_thought_chunk",
                            "content": {
                                "type": "text",
                                "text": format!("Analyzing request in AVF workspace: \"{}\"", prompt_text)
                            }
                        }),
                    );
                    tokio::time::sleep(Duration::from_millis(60)).await;
                    if cancel_flag.load(Ordering::SeqCst) {
                        finish_prompt(&log, req_id, "cancelled");
                        return;
                    }

                    // 2. Determine whether this prompt triggers a permission approval flow
                    let lower = prompt_text.to_lowercase();
                    let needs_permission = lower.contains("run")
                        || lower.contains("bash")
                        || lower.contains("exec")
                        || lower.contains("test")
                        || lower.contains("install")
                        || lower.contains("edit")
                        || lower.contains("çalıştır")
                        || lower.contains("komut");

                    let tool_call_id = format!("tc-{}", perm_ids.fetch_add(1, Ordering::SeqCst));

                    if needs_permission {
                        let cmd = format!("cargo test --workspace # triggered by: {}", prompt_text);
                        push_update(
                            &log,
                            &session_id,
                            json!({
                                "sessionUpdate": "tool_call",
                                "toolCallId": tool_call_id,
                                "title": "Run shell command",
                                "kind": "execute",
                                "status": if auto_approve { "in_progress" } else { "pending" },
                                "rawInput": { "command": cmd }
                            }),
                        );

                        let (approved, option_id) = if auto_approve {
                            (true, "allow_always".to_string())
                        } else {
                            let perm_req_id = perm_ids.fetch_add(1, Ordering::SeqCst);
                            let (tx, rx) = oneshot::channel::<Value>();
                            perms.lock().await.insert(perm_req_id.to_string(), tx);

                            // Send standard ACP `session/request_permission`
                            log.push(
                                EventKind::Acp,
                                json!({
                                    "jsonrpc": "2.0",
                                    "id": perm_req_id,
                                    "method": "session/request_permission",
                                    "params": {
                                        "sessionId": session_id,
                                        "toolCall": {
                                            "toolCallId": tool_call_id,
                                            "title": "Execute command in Debian AVF VM",
                                            "kind": "execute",
                                            "status": "pending",
                                            "rawInput": { "command": cmd }
                                        },
                                        "options": [
                                            {
                                                "optionId": "allow_once",
                                                "name": "Approve Once",
                                                "kind": "allow_once"
                                            },
                                            {
                                                "optionId": "allow_always",
                                                "name": "Always Allow",
                                                "kind": "allow_always"
                                            },
                                            {
                                                "optionId": "reject_once",
                                                "name": "Deny",
                                                "kind": "reject_once"
                                            }
                                        ]
                                    }
                                }),
                            );

                            let decision = tokio::select! {
                                resp = rx => resp.ok(),
                                _ = tokio::time::sleep(Duration::from_secs(120)) => None,
                            };

                            let chosen = decision
                                .as_ref()
                                .and_then(|v| v.pointer("/result/outcome/optionId"))
                                .and_then(Value::as_str)
                                .unwrap_or("reject_once")
                                .to_string();
                            let ok = chosen == "allow_once" || chosen == "allow_always";
                            (ok, chosen)
                        };

                        push_update(
                            &log,
                            &session_id,
                            json!({
                                "sessionUpdate": "tool_call_update",
                                "toolCallId": tool_call_id,
                                "status": if approved { "completed" } else { "failed" },
                                "rawOutput": if approved {
                                    json!({ "exitCode": 0, "stdout": "All 12 tests passed in 0.42s" })
                                } else {
                                    json!({ "exitCode": 1, "stderr": "Command denied by user" })
                                }
                            }),
                        );

                        let summary = if approved {
                            format!(
                                "Komut onaylandı (`{}`) ve başarıyla çalıştı.\n\n```text\nAll 12 tests passed in 0.42s\n```\n\nBaşka bir değişiklik yapmamı ister misiniz?",
                                option_id
                            )
                        } else {
                            "Komut kullanıcı tarafından reddedildi. Herhangi bir değişiklik uygulanmadı.".to_string()
                        };

                        stream_text_chunks(&log, &session_id, &summary).await;
                    } else {
                        push_update(
                            &log,
                            &session_id,
                            json!({
                                "sessionUpdate": "tool_call",
                                "toolCallId": tool_call_id,
                                "title": "Inspect workspace files",
                                "kind": "read",
                                "status": "in_progress"
                            }),
                        );
                        tokio::time::sleep(Duration::from_millis(50)).await;
                        push_update(
                            &log,
                            &session_id,
                            json!({
                                "sessionUpdate": "tool_call_update",
                                "toolCallId": tool_call_id,
                                "status": "completed"
                            }),
                        );

                        let reply = format!(
                            "**Antigravity Mock ACP** isteğinizi aldı:\n\n> {}\n\nAVF Debian VM üzerindeki yerel köprü aktif. Komut onay akışını test etmek için içinde `run` veya `test` geçen bir mesaj gönderebilirsiniz.",
                            prompt_text
                        );
                        stream_text_chunks(&log, &session_id, &reply).await;
                    }

                    finish_prompt(&log, req_id, "end_turn");
                });
            }
            _ => {
                if let Some(req_id) = id {
                    event_log.push(
                        EventKind::Acp,
                        json!({
                            "jsonrpc": "2.0",
                            "id": req_id,
                            "error": {
                                "code": -32601,
                                "message": format!("Method not found: {}", method)
                            }
                        }),
                    );
                }
            }
        }
    }
}

fn mock_config_options(current_model: &str, current_effort: &str) -> Value {
    let supports_extra = current_model == "gemini-4-neon" || current_model == "gemini-4-hydrogen";
    let mut effort_options = vec![
        json!({ "value": "low", "name": "Low", "description": "Hızlı yanıt, hafif muhakeme" }),
        json!({ "value": "medium", "name": "Medium", "description": "Günlük geliştirme için dengeli" }),
        json!({ "value": "high", "name": "High", "description": "Karmaşık mimari ve derin hata ayıklama" }),
    ];
    if supports_extra {
        effort_options.push(
            json!({ "value": "xhigh", "name": "Extra", "description": "Maksimum muhakeme bütçesi" }),
        );
    }

    let effective_effort = if !supports_extra && current_effort == "xhigh" {
        "high"
    } else {
        current_effort
    };

    json!([
        {
            "id": "model",
            "name": "Model",
            "category": "model",
            "type": "select",
            "currentValue": current_model,
            "options": [
                { "value": "gemini-4-neon", "name": "Gemini 4 Neon", "description": "En güçlü genel muhakeme modeli" },
                { "value": "gemini-4-carbon", "name": "Gemini 4 Carbon", "description": "Derin kodlama ve mimari planlama" },
                { "value": "gemini-4-hydrogen", "name": "Gemini 4 Hydrogen", "description": "Hızlı ve verimli günlük model" },
                { "value": "orchestrator", "name": "Orchestrator", "description": "Planlayıcı + yürütücü hibrit mod" }
            ]
        },
        {
            "id": "thought_level",
            "name": "Thinking level",
            "category": "thought_level",
            "type": "select",
            "currentValue": effective_effort,
            "options": effort_options
        }
    ])
}

fn push_update(log: &EventLog, session_id: &str, update: Value) {
    log.push(
        EventKind::Acp,
        json!({
            "jsonrpc": "2.0",
            "method": "session/update",
            "params": {
                "sessionId": session_id,
                "update": update
            }
        }),
    );
}

async fn stream_text_chunks(log: &EventLog, session_id: &str, full_text: &str) {
    let words: Vec<&str> = full_text.split_inclusive(' ').collect();
    for chunk in words.chunks(4) {
        let piece: String = chunk.concat();
        push_update(
            log,
            session_id,
            json!({
                "sessionUpdate": "agent_message_chunk",
                "content": {
                    "type": "text",
                    "text": piece
                }
            }),
        );
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
}

fn finish_prompt(log: &EventLog, req_id: Value, stop_reason: &str) {
    log.push(
        EventKind::Acp,
        json!({
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {
                "stopReason": stop_reason
            }
        }),
    );
}

fn extract_prompt_text(params: &Value) -> String {
    if let Some(arr) = params.get("prompt").and_then(Value::as_array) {
        let parts: Vec<&str> = arr
            .iter()
            .filter_map(|item| item.get("text").and_then(Value::as_str))
            .collect();
        if !parts.is_empty() {
            return parts.join("\n");
        }
    }
    params
        .get("text")
        .and_then(Value::as_str)
        .unwrap_or("(empty prompt)")
        .to_string()
}

fn canonical_id(val: &Value) -> String {
    match val {
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        other => other.to_string(),
    }
}

pub fn validate_acp_message_format(text: &str) -> Result<Value> {
    let v: Value = serde_json::from_str(text).context("Invalid JSON frame")?;
    if !v.is_object() {
        return Err(anyhow!("ACP frame must be a JSON object"));
    }
    Ok(v)
}
