use anyhow::{anyhow, Context, Result};
use serde::{Deserialize, Serialize};
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::time::Duration;
use tokio::process::Command;

const MAX_READ_BYTES: u64 = 512 * 1024; // 512 KiB mobile file preview limit
const GIT_CMD_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorkspaceInfo {
    pub name: String,
    pub path: String,
    pub is_git: bool,
    pub branch: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FileEntry {
    pub name: String,
    pub relative_path: String,
    pub is_dir: bool,
    pub size: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FileContentResponse {
    pub relative_path: String,
    pub size: u64,
    pub truncated: bool,
    pub is_binary: bool,
    pub content: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitFileStatus {
    pub path: String,
    pub index_status: String,
    pub worktree_status: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitStatusResponse {
    pub workspace: String,
    pub is_git: bool,
    pub branch: Option<String>,
    pub files: Vec<GitFileStatus>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitDiffResponse {
    pub workspace: String,
    pub file: Option<String>,
    pub diff: String,
}

/// Resolve a candidate path strictly inside `root`, rejecting traversal (`..`) or symlink escapes.
pub fn resolve_confined(root: &Path, relative: &str) -> Result<PathBuf> {
    let canonical_root = fs::canonicalize(root)
        .with_context(|| format!("Workspace root not accessible: {}", root.display()))?;

    let trimmed = relative
        .trim()
        .trim_start_matches('/')
        .trim_start_matches('\\');
    if trimmed.is_empty() || trimmed == "." {
        return Ok(canonical_root);
    }

    let candidate = canonical_root.join(trimmed);
    let canonical_target = fs::canonicalize(&candidate)
        .with_context(|| format!("Path does not exist: {}", trimmed))?;

    if !canonical_target.starts_with(&canonical_root) {
        return Err(anyhow!("Access denied: path escapes workspace root"));
    }

    Ok(canonical_target)
}

/// Resolve a workspace directory (either the root itself or a direct/nested subdirectory within root).
pub fn resolve_workspace(root: &Path, workspace: Option<&str>) -> Result<PathBuf> {
    match workspace {
        None | Some("") | Some(".") => fs::canonicalize(root)
            .with_context(|| format!("Workspace root not accessible: {}", root.display())),
        Some(w) => {
            let candidate = Path::new(w);
            let canonical_root = fs::canonicalize(root)?;
            let target = if candidate.is_absolute() {
                fs::canonicalize(candidate)?
            } else {
                fs::canonicalize(canonical_root.join(candidate))?
            };
            if !target.starts_with(&canonical_root) {
                return Err(anyhow!("Workspace escapes configured root"));
            }
            if !target.is_dir() {
                return Err(anyhow!("Workspace path is not a directory"));
            }
            Ok(target)
        }
    }
}

pub async fn list_workspaces(root: &Path) -> Result<Vec<WorkspaceInfo>> {
    let canonical_root = fs::canonicalize(root)?;
    let mut results = Vec::new();

    // Always include the root itself first
    let root_is_git = canonical_root.join(".git").exists();
    let root_branch = if root_is_git {
        current_git_branch(&canonical_root).await
    } else {
        None
    };
    results.push(WorkspaceInfo {
        name: canonical_root
            .file_name()
            .and_then(|s| s.to_str())
            .unwrap_or("workspace")
            .to_string(),
        path: canonical_root.to_string_lossy().to_string(),
        is_git: root_is_git,
        branch: root_branch,
    });

    // Discover immediate subdirectories (projects) skipping hidden/build directories
    if let Ok(entries) = fs::read_dir(&canonical_root) {
        let mut dirs_found: Vec<PathBuf> = entries
            .filter_map(|e| e.ok())
            .map(|e| e.path())
            .filter(|p| {
                if !p.is_dir() {
                    return false;
                }
                let name = p.file_name().and_then(|s| s.to_str()).unwrap_or("");
                !name.starts_with('.') && name != "node_modules" && name != "target"
            })
            .collect();
        dirs_found.sort();

        for dir in dirs_found.into_iter().take(40) {
            let is_git = dir.join(".git").exists();
            let branch = if is_git {
                current_git_branch(&dir).await
            } else {
                None
            };
            results.push(WorkspaceInfo {
                name: dir
                    .file_name()
                    .and_then(|s| s.to_str())
                    .unwrap_or("dir")
                    .to_string(),
                path: dir.to_string_lossy().to_string(),
                is_git,
                branch,
            });
        }
    }

    Ok(results)
}

pub fn list_files(workspace_dir: &Path, relative_subpath: &str) -> Result<Vec<FileEntry>> {
    let target = resolve_confined(workspace_dir, relative_subpath)?;
    if !target.is_dir() {
        return Err(anyhow!("Target is not a directory"));
    }
    let canonical_root = fs::canonicalize(workspace_dir)?;

    let mut entries = Vec::new();
    for entry in fs::read_dir(&target)? {
        let entry = entry?;
        let name = entry.file_name().to_string_lossy().to_string();
        if name == ".git" || name == "node_modules" || name == "target" || name == ".gradle" {
            continue;
        }
        let path = entry.path();
        let meta = entry.metadata()?;
        let rel = path
            .strip_prefix(&canonical_root)
            .unwrap_or(&path)
            .to_string_lossy()
            .replace('\\', "/");

        entries.push(FileEntry {
            name,
            relative_path: rel,
            is_dir: meta.is_dir(),
            size: if meta.is_dir() { 0 } else { meta.len() },
        });
    }

    entries.sort_by(|a, b| {
        b.is_dir
            .cmp(&a.is_dir)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });

    Ok(entries)
}

pub fn read_file_preview(workspace_dir: &Path, relative_path: &str) -> Result<FileContentResponse> {
    let target = resolve_confined(workspace_dir, relative_path)?;
    if !target.is_file() {
        return Err(anyhow!("Target is not a file"));
    }

    let meta = fs::metadata(&target)?;
    let size = meta.len();
    let truncated = size > MAX_READ_BYTES;

    let file = fs::File::open(&target)?;
    let mut raw = Vec::with_capacity(size.min(MAX_READ_BYTES) as usize);
    file.take(MAX_READ_BYTES).read_to_end(&mut raw)?;

    let check_len = raw.len().min(4096);
    let is_binary = raw[..check_len].contains(&0);

    let content = if is_binary {
        format!("[Binary file: {} bytes]", size)
    } else {
        String::from_utf8_lossy(&raw).to_string()
    };

    Ok(FileContentResponse {
        relative_path: relative_path.replace('\\', "/"),
        size,
        truncated,
        is_binary,
        content,
    })
}

async fn current_git_branch(dir: &Path) -> Option<String> {
    let output = tokio::time::timeout(
        GIT_CMD_TIMEOUT,
        Command::new("git")
            .args(["rev-parse", "--abbrev-ref", "HEAD"])
            .current_dir(dir)
            .output(),
    )
    .await
    .ok()?
    .ok()?;
    if output.status.success() {
        let s = String::from_utf8_lossy(&output.stdout).trim().to_string();
        if !s.is_empty() {
            return Some(s);
        }
    }
    None
}

pub async fn git_status(workspace_dir: &Path) -> Result<GitStatusResponse> {
    let ws_str = workspace_dir.to_string_lossy().to_string();
    let probe = tokio::time::timeout(
        GIT_CMD_TIMEOUT,
        Command::new("git")
            .args(["rev-parse", "--is-inside-work-tree"])
            .current_dir(workspace_dir)
            .output(),
    )
    .await;

    let is_git = match probe {
        Ok(Ok(out)) => {
            out.status.success() && String::from_utf8_lossy(&out.stdout).trim() == "true"
        }
        _ => false,
    };

    if !is_git {
        return Ok(GitStatusResponse {
            workspace: ws_str,
            is_git: false,
            branch: None,
            files: Vec::new(),
        });
    }

    let branch = current_git_branch(workspace_dir).await;
    let output = tokio::time::timeout(
        GIT_CMD_TIMEOUT,
        Command::new("git")
            .args(["status", "--porcelain=v1", "-uall"])
            .current_dir(workspace_dir)
            .output(),
    )
    .await
    .map_err(|_| anyhow!("git status timed out"))?
    .context("Failed to execute git status")?;

    let stdout = String::from_utf8_lossy(&output.stdout);
    let mut files = Vec::new();
    for line in stdout.lines() {
        if line.len() < 4 {
            continue;
        }
        let chars: Vec<char> = line.chars().collect();
        let idx = chars[0].to_string();
        let wt = chars[1].to_string();
        let path = line[3..].trim().to_string();
        files.push(GitFileStatus {
            path,
            index_status: idx,
            worktree_status: wt,
        });
    }

    Ok(GitStatusResponse {
        workspace: ws_str,
        is_git: true,
        branch,
        files,
    })
}

pub async fn git_diff(workspace_dir: &Path, file: Option<&str>) -> Result<GitDiffResponse> {
    let ws_str = workspace_dir.to_string_lossy().to_string();

    // Validate optional file path stays inside workspace
    if let Some(f) = file {
        if f.contains("..") || Path::new(f).is_absolute() {
            return Err(anyhow!("Invalid file path for git diff"));
        }
    }

    let mut args = vec!["diff", "HEAD", "--no-color"];
    if let Some(f) = file {
        args.push("--");
        args.push(f);
    }

    let output = tokio::time::timeout(
        GIT_CMD_TIMEOUT,
        Command::new("git")
            .args(&args)
            .current_dir(workspace_dir)
            .output(),
    )
    .await
    .map_err(|_| anyhow!("git diff timed out"))?
    .context("Failed to run git diff")?;

    let mut diff_text = if output.status.success() {
        String::from_utf8_lossy(&output.stdout).to_string()
    } else {
        // Fallback when repository has no commits yet (HEAD doesn't exist)
        let mut fallback_args = vec!["diff", "--no-color"];
        if let Some(f) = file {
            fallback_args.push("--");
            fallback_args.push(f);
        }
        let fb = tokio::time::timeout(
            GIT_CMD_TIMEOUT,
            Command::new("git")
                .args(&fallback_args)
                .current_dir(workspace_dir)
                .output(),
        )
        .await
        .map_err(|_| anyhow!("git diff fallback timed out"))??;
        String::from_utf8_lossy(&fb.stdout).to_string()
    };

    // If a specific untracked file is requested and git diff is empty, synthesize an added-file diff
    if diff_text.trim().is_empty() {
        if let Some(f) = file {
            if let Ok(preview) = read_file_preview(workspace_dir, f) {
                if !preview.is_binary {
                    let line_count = preview.content.lines().count();
                    let mut synth = format!(
                        "diff --git a/{f} b/{f}\nnew file mode 100644\n--- /dev/null\n+++ b/{f}\n@@ -0,0 +1,{line_count} @@\n"
                    );
                    for line in preview.content.lines() {
                        synth.push('+');
                        synth.push_str(line);
                        synth.push('\n');
                    }
                    diff_text = synth;
                }
            }
        }
    }

    Ok(GitDiffResponse {
        workspace: ws_str,
        file: file.map(String::from),
        diff: diff_text,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    #[test]
    fn blocks_path_traversal() {
        let dir = tempdir().unwrap();
        fs::write(dir.path().join("hello.txt"), "hi").unwrap();
        assert!(resolve_confined(dir.path(), "hello.txt").is_ok());
        assert!(resolve_confined(dir.path(), "../secret.txt").is_err());
    }
}
