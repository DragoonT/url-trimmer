//! Trim Playlist desktop shell.
//!
//! The window opens on a small splash page that polls `server_url`. The real
//! UI is the existing player web app, served by the bundled Python sidecar
//! (PyInstaller build of pc/app/trim_playlist_server_main.py). The shell
//! starts that server, waits for its TRIM_SERVER_READY line on stdout, then
//! points the webview at the printed URL. Closing the window stops the server
//! and its yt-dlp / ffmpeg children.

use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpStream;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::Mutex;
use std::thread;
use std::time::{Duration, Instant};

use tauri::webview::NewWindowResponse;
use tauri::{Manager, RunEvent, State, Url, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

#[cfg(windows)]
use std::os::windows::process::CommandExt;

const CREATE_NO_WINDOW: u32 = 0x0800_0000;
const SERVER_PORT_ARG: &str = "8765";

struct ServerState {
  child: Mutex<Option<Child>>,
  url: Mutex<Option<String>>,
  sign_in: Mutex<HashMap<String, String>>,
}

struct SignIn {
  name: &'static str,
  url: &'static str,
  domains: &'static [&'static str],
  markers: &'static [&'static str],
}

fn sign_in_page(platform: &str) -> Option<SignIn> {
  let (name, url, domains, markers): (_, _, &'static [&'static str], &'static [&'static str]) = match platform {
    "youtube" => (
      "YouTube",
      "https://accounts.google.com/ServiceLogin?service=youtube&hl=en&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2F",
      &["youtube.com"],
      &["SID", "__Secure-1PSID", "__Secure-3PSID"],
    ),
    "facebook" => ("Facebook", "https://www.facebook.com/login/", &["facebook.com"], &["c_user", "xs"]),
    "instagram" => ("Instagram", "https://www.instagram.com/accounts/login/", &["instagram.com"], &["ds_user_id", "sessionid"]),
    "x" => ("X / Twitter", "https://x.com/i/flow/login", &["x.com", "twitter.com"], &["auth_token"]),
    "tiktok" => ("TikTok", "https://www.tiktok.com/login", &["tiktok.com"], &["sessionid"]),
    "twitch" => ("Twitch", "https://www.twitch.tv/login", &["twitch.tv"], &["auth-token"]),
    _ => return None,
  };
  Some(SignIn { name, url, domains, markers })
}

fn open_sign_in(app: &tauri::AppHandle, platform: String, token: String) {
  let Some(page) = sign_in_page(&platform) else { return };
  let state = app.state::<ServerState>();
  state.sign_in.lock().unwrap_or_else(|e| e.into_inner()).insert(platform.clone(), token);
  let label = format!("signin-{platform}");
  if let Some(window) = app.get_webview_window(&label) {
    let _ = window.show();
    let _ = window.set_focus();
    return;
  }
  for (other, window) in app.webview_windows() {
    if other.starts_with("signin-") {
      let _ = window.destroy();
    }
  }
  let Ok(url) = page.url.parse::<Url>() else { return };
  let builder = WebviewWindowBuilder::new(app, &label, WebviewUrl::External(url))
    .title(format!("Sign in · {}", page.name))
    .inner_size(480.0, 760.0)
    .on_new_window(|_, _| NewWindowResponse::Allow);
  #[cfg(target_os = "macos")]
  let builder = builder.user_agent(
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
  );
  let Ok(window) = builder.build() else { return };
  let app = app.clone();
  thread::spawn(move || watch_sign_in(&app, &platform, &page, &window));
}

fn watch_sign_in(app: &tauri::AppHandle, platform: &str, page: &SignIn, window: &WebviewWindow) {
  let deadline = Instant::now() + Duration::from_secs(600);
  while Instant::now() < deadline {
    thread::sleep(Duration::from_secs(1));
    if app.get_webview_window(window.label()).is_none() {
      return;
    }
    let Ok(found) = window.cookies() else { continue };
    let mut rows = Vec::new();
    let mut names = Vec::new();
    for cookie in found {
      let Some(domain) = cookie.domain() else { continue };
      if cookie.name().is_empty() || rows.len() >= 500 {
        continue;
      }
      let host = domain.trim_start_matches('.').to_ascii_lowercase();
      let Some(root) = page.domains.iter().find(|d| host == **d || host.ends_with(&format!(".{d}"))) else {
        continue;
      };
      let path = cookie.path().filter(|p| p.starts_with('/')).unwrap_or("/");
      let expires = cookie.expires_datetime().map(|t| t.unix_timestamp().max(0)).unwrap_or(0);
      names.push(cookie.name().to_string());
      rows.push(serde_json::json!({
        "domain": host,
        "name": cookie.name(),
        "value": cookie.value(),
        "path": path,
        "expirationDate": expires,
        // The cookie crate drops the leading dot, so treat the site's root domain as shared.
        "hostOnly": host != *root,
        "secure": cookie.secure().unwrap_or(false),
        "httpOnly": cookie.http_only().unwrap_or(false),
      }));
    }
    let has = |m: &&str| names.iter().any(|n| n == m);
    let signed_in = if platform == "youtube" { page.markers.iter().any(has) } else { page.markers.iter().all(has) };
    if !signed_in {
      continue;
    }
    let state = app.state::<ServerState>();
    let token = state.sign_in.lock().unwrap_or_else(|e| e.into_inner()).get(platform).cloned();
    let server = state.url.lock().unwrap_or_else(|e| e.into_inner()).clone();
    let (Some(token), Some(server)) = (token, server) else { continue };
    let body = serde_json::json!({ "cookies": rows, "verified": true }).to_string();
    if post_json(&server, &format!("/api/accounts/pair/{token}"), &body) {
      let _ = window.destroy();
      return;
    }
  }
}

fn post_json(server: &str, path: &str, body: &str) -> bool {
  let Ok(url) = server.parse::<Url>() else { return false };
  let (Some(host), Some(port)) = (url.host_str(), url.port_or_known_default()) else { return false };
  let Ok(mut stream) = TcpStream::connect((host, port)) else { return false };
  let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
  let request = format!(
    "POST {path} HTTP/1.0\r\nHost: {host}:{port}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
    body.len()
  );
  if stream.write_all(request.as_bytes()).is_err() {
    return false;
  }
  let mut response = String::new();
  let _ = stream.read_to_string(&mut response);
  response.split_whitespace().nth(1) == Some("200")
}

// Resources keep their src-tauri-relative path: "resources/server/..."
// next to the exe (install root, portable layout, and macOS Contents/Resources).
fn sidecar_dir(resource_dir: &std::path::Path) -> PathBuf {
  resource_dir.join("resources").join("server").join("TrimPlaylistServer")
}

fn sidecar_exe(resource_dir: &std::path::Path) -> PathBuf {
  #[cfg(windows)]
  let name = "TrimPlaylistServer.exe";
  #[cfg(not(windows))]
  let name = "TrimPlaylistServer";
  sidecar_dir(resource_dir).join(name)
}

fn spawn_server(app: &tauri::AppHandle) {
  let Ok(resource_dir) = app.path().resource_dir() else {
    eprintln!("Trim Playlist: cannot resolve resource dir");
    return;
  };
  let exe = sidecar_exe(&resource_dir);
  if !exe.is_file() {
    eprintln!("Trim Playlist: server sidecar missing at {}", exe.display());
    return;
  }

  let mut cmd = Command::new(&exe);
  cmd
    .arg("--host")
    .arg("127.0.0.1")
    .arg("--port")
    .arg(SERVER_PORT_ARG)
    // The player UI reads this via /api/shell and hides web-only links.
    .env("TRIM_SHELL", "desktop")
    .stdout(Stdio::piped())
    .stderr(Stdio::piped())
    .stdin(Stdio::null());
  #[cfg(windows)]
  cmd.creation_flags(CREATE_NO_WINDOW);

  let mut child = match cmd.spawn() {
    Ok(child) => child,
    Err(e) => {
      eprintln!("Trim Playlist: could not start server: {e}");
      return;
    }
  };

  if let Some(stdout) = child.stdout.take() {
    let app = app.clone();
    thread::spawn(move || {
      // Drain stdout forever: the server logs every request here, and an
      // undrained pipe fills up and freezes the whole Python process.
      for raw in BufReader::new(stdout).split(b'\n').map_while(Result::ok) {
        // Keep reading after non-UTF-8 output, or later sign-in requests are lost.
        let line = String::from_utf8_lossy(&raw).trim_end_matches('\r').to_string();
        if let Some(url) = line.strip_prefix("TRIM_SERVER_READY url=") {
          let state = app.state::<ServerState>();
          let mut slot = state.url.lock().unwrap_or_else(|e| e.into_inner());
          if slot.is_none() {
            *slot = Some(url.to_string());
          }
        } else if let Some(rest) = line.strip_prefix("TRIM_SIGN_IN ") {
          if let Some((platform, token)) = rest.split_once(' ') {
            let (app, platform, token) = (app.clone(), platform.to_string(), token.trim().to_string());
            thread::spawn(move || open_sign_in(&app, platform, token));
          }
        } else if !line.is_empty() {
          eprintln!("[trim-server] {line}");
        }
      }
    });
  }
  // Drain stderr so the pipe never fills and blocks the server.
  if let Some(stderr) = child.stderr.take() {
    thread::spawn(move || {
      for line in BufReader::new(stderr).split(b'\n').map_while(Result::ok) {
        eprintln!("[trim-server] {}", String::from_utf8_lossy(&line));
      }
    });
  }

  let state = app.state::<ServerState>();
  *state.child.lock().unwrap_or_else(|e| e.into_inner()) = Some(child);
}

fn kill_server(state: &ServerState) {
  let Some(mut child) = state.child.lock().unwrap_or_else(|e| e.into_inner()).take() else {
    return;
  };
  #[cfg(windows)]
  {
    // The server spawns yt-dlp / ffmpeg children; end the whole tree.
    let mut killer = Command::new("taskkill");
    killer
      .args(["/PID", &child.id().to_string(), "/T", "/F"])
      .stdout(Stdio::null())
      .stderr(Stdio::null());
    killer.creation_flags(CREATE_NO_WINDOW);
    let _ = killer.status();
  }
  #[cfg(not(windows))]
  {
    let _ = child.kill();
  }
  let _ = child.wait();
}

#[tauri::command]
fn server_url(state: State<'_, ServerState>) -> Option<String> {
  state.url.lock().unwrap_or_else(|e| e.into_inner()).clone()
}

pub fn run() {
  let app = tauri::Builder::default()
    .manage(ServerState {
      child: Mutex::new(None),
      url: Mutex::new(None),
      sign_in: Mutex::new(HashMap::new()),
    })
    .setup(|app| {
      spawn_server(app.handle());
      Ok(())
    })
    .on_window_event(|window, event| {
      if window.label() == "main" && matches!(event, tauri::WindowEvent::Destroyed) {
        window.app_handle().exit(0);
      }
    })
    .invoke_handler(tauri::generate_handler![server_url])
    .build(tauri::generate_context!())
    .expect("error while building Trim Playlist");

  app.run(|_app, event| {
    if matches!(event, RunEvent::Exit | RunEvent::ExitRequested { .. }) {
      kill_server(&_app.state::<ServerState>());
    }
  });
}
