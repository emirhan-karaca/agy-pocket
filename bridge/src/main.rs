use agy_bridge::config::{BridgeConfig, BridgeLoadOptions};
use agy_bridge::pairing::{format_display_code, PairingCodeStore};
use agy_bridge::server::{build_router, AppState};
use anyhow::{Context, Result};
use clap::{Parser, Subcommand};
use std::net::SocketAddr;
use std::path::PathBuf;
use tokio::net::TcpListener;
use tracing::info;
use tracing_subscriber::EnvFilter;

#[derive(Parser, Debug)]
#[command(
    name = "agy-bridge",
    version,
    about = "Authenticated WebSocket + REST bridge for Antigravity CLI (agy acp) inside Android 15/16 AVF Linux VM"
)]
struct Cli {
    #[command(subcommand)]
    command: Option<Commands>,

    /// Path to persisted config JSON (default: ~/.config/agy-bridge/config.json)
    #[arg(long, global = true, env = "AGY_BRIDGE_CONFIG")]
    config: Option<PathBuf>,

    /// Bind address inside VM (use 0.0.0.0 so AVF Port Forwarding can reach it)
    #[arg(long, global = true, env = "AGY_BRIDGE_BIND")]
    bind: Option<String>,

    /// Listening port (forward this port in Android Linux Terminal -> Port Control)
    #[arg(long, global = true, env = "AGY_BRIDGE_PORT")]
    port: Option<u16>,

    /// Explicit 256-bit hex pairing token override
    #[arg(long, global = true, env = "AGY_BRIDGE_TOKEN")]
    token: Option<String>,

    /// Root workspace directory exposed to the agent and mobile file/git explorer
    #[arg(long, global = true, env = "AGY_BRIDGE_WORKSPACE")]
    workspace: Option<PathBuf>,

    /// Path or command name of the Antigravity CLI binary
    #[arg(long, global = true, env = "AGY_BIN")]
    agy_bin: Option<String>,

    /// Friendly name shown in the Android app
    #[arg(long, global = true, env = "AGY_BRIDGE_NAME")]
    device_name: Option<String>,

    /// Run built-in mock ACP agent instead of spawning `agy acp` (for local/CI testing)
    #[arg(long, global = true, env = "AGY_BRIDGE_MOCK", default_value_t = false)]
    mock: bool,

    /// Print QR code and pairing URI on startup
    #[arg(long, global = true, default_value_t = false)]
    show_qr: bool,

    /// Rotate and persist a brand-new pairing token
    #[arg(long, global = true, default_value_t = false)]
    rotate_token: bool,
}

#[derive(Subcommand, Debug)]
enum Commands {
    /// Start the agy-bridge HTTP/WebSocket daemon (default)
    Serve,
    /// Print pairing URI, token, and terminal QR code for AgyPocket Android app
    Pair {
        /// Hostname or IP to embed in the pairing URI (default: 127.0.0.1 for AVF)
        #[arg(long)]
        host: Option<String>,
    },
}

#[tokio::main]
async fn main() -> Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info")),
        )
        .init();

    let cli = Cli::parse();

    let cfg = BridgeConfig::load_or_create(BridgeLoadOptions {
        config_path: cli.config,
        bind_override: cli.bind,
        port_override: cli.port,
        token_override: cli.token,
        workspace_override: cli.workspace,
        agy_bin_override: cli.agy_bin,
        device_name_override: cli.device_name,
        mock_acp: cli.mock,
        rotate_token: cli.rotate_token,
    })?;

    match cli.command.unwrap_or(Commands::Serve) {
        Commands::Pair { host } => {
            print_pairing_banner(&cfg, host.as_deref())?;
            Ok(())
        }
        Commands::Serve => {
            if cli.show_qr {
                print_pairing_banner(&cfg, None)?;
            }

            let addr: SocketAddr = format!("{}:{}", cfg.bind, cfg.port)
                .parse()
                .with_context(|| format!("Invalid bind address {}:{}", cfg.bind, cfg.port))?;

            let state = AppState::new(cfg.clone());
            let app = build_router(state);

            let listener = TcpListener::bind(addr)
                .await
                .with_context(|| format!("Failed to bind {}", addr))?;

            info!(
                "agy-bridge v{} listening on http://{} (mode={}, workspace={})",
                env!("CARGO_PKG_VERSION"),
                addr,
                if cfg.mock_acp { "mock" } else { "acp" },
                cfg.workspace_root.display()
            );
            info!("Run `agy-bridge pair` to view your pairing URI and QR code.");

            axum::serve(listener, app)
                .with_graceful_shutdown(shutdown_signal())
                .await
                .context("HTTP server error")?;

            Ok(())
        }
    }
}

fn print_pairing_banner(cfg: &BridgeConfig, advertised_host: Option<&str>) -> Result<()> {
    let uri = cfg.pairing_uri(advertised_host);
    let qr = cfg.render_pairing_qr_ascii(advertised_host)?;
    let pair_store = PairingCodeStore::from_config_path(&cfg.config_path);
    let pin = pair_store.generate_and_persist()?;
    let formatted_pin = format_display_code(&pin.code);

    println!("\n========================================================");
    println!("  AgyPocket Pairing (Android 15/16 AVF Linux Terminal)");
    println!("========================================================\n");
    println!(
        "  >>>  6-HANELI HIZLI ESLESTIRME KODU:  {}  <<<",
        formatted_pin
    );
    println!("  (10 dakika gecerli, tek kullanimlik — AgyPocket'a bu 6 rakami yazin)\n");
    println!("{}", qr);
    println!("veya Pairing URI (kopyalayip yapistirin):");
    println!("  {}\n", uri);
    println!("Manuel detaylar:");
    println!("  Host  : {}", advertised_host.unwrap_or("127.0.0.1"));
    println!("  Port  : {}", cfg.port);
    println!("  Token : {}", cfg.token);
    println!("  Config: {}\n", cfg.config_path.display());
    println!("Android AVF ipucu:");
    println!(
        "  Linux Terminal -> Ayarlar -> Port Control -> {} portunu ACIN",
        cfg.port
    );
    println!("========================================================\n");
    Ok(())
}

async fn shutdown_signal() {
    let _ = tokio::signal::ctrl_c().await;
    info!("Shutdown signal received, stopping agy-bridge...");
}
