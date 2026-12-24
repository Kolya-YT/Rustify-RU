// desktopApp/login/src/main.rs
//
// rustify-login: the desktop's Spotify sign-in, done the way the phone does it. The login page opens
// in the system's own webview (WebView2, WKWebView, WebKitGTK) and the `sp_dc` cookie it leaves is
// the whole answer — the same cookie `SpotifyLoginWebView` reads on Android.
//
// A process of its own, not a library inside the JVM: a webview needs the main thread's event loop,
// and in the app that thread belongs to AWT and Compose. Here nothing else wants it.
//
//   rustify-login [--lang en] [--title "Rustify — Spotify"] [--watch-stdin] [--youtube-music]
//
// What it answers, on standard output, is exactly one line or nothing:
//
//   {"sp_dc":"…"}    exit 0   signed in
//   {"cookie":"…"}   exit 0   signed in, with --youtube-music: Google's page instead of Spotify's, and
//                             every cookie music.youtube.com is sent
//   (nothing)        exit 1   the window was closed (or, with --watch-stdin, stdin reached its end)
//   {"error":"…"}    exit 2   it could not start: bad arguments, no webview, no display
//
// --watch-stdin is how the app cancels it, and how it does not outlive the app: the app keeps the
// pipe open and closes it to say "stop"; an app that dies closes it too.

#![cfg_attr(windows, windows_subsystem = "windows")]

use std::io::Write;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use tao::dpi::LogicalSize;
use tao::event::{Event, StartCause, WindowEvent};
use tao::event_loop::{ControlFlow, EventLoopBuilder};
use tao::window::WindowBuilder;
use wry::{NewWindowResponse, PageLoadEvent, WebContext, WebView, WebViewBuilder};

/// The phone's user agent (`SpotifyLoginWebView`): a desktop Chrome, so the login page is the one
/// Spotify serves a browser rather than its "this browser is not supported" for an embedded one.
const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

/// How often the cookies are read besides each finished page load: the last step of the login is a
/// script on open.spotify.com, which sets `sp_dc` without a page load anyone is told about.
const POLL: Duration = Duration::from_secs(1);

static ANSWERED: AtomicBool = AtomicBool::new(false);
static SIGNED_IN: AtomicBool = AtomicBool::new(false);

#[derive(Debug)]
enum UserEvent {
    /// A page finished loading: worth a look at the cookies now rather than at the next poll.
    Check,
    /// Standard input ended (--watch-stdin): the app cancelled, or is gone.
    Cancel,
}

struct Args {
    lang: String,
    title: String,
    watch_stdin: bool,
    youtube_music: bool,
}

fn main() {
    install_panic_hook();

    let args = parse_args().unwrap_or_else(|e| fail(&e));
    let data_dir = persistent_data_dir(args.youtube_music)
        .unwrap_or_else(|e| fail(&format!("cannot create the sign-in profile: {e}")));

    let event_loop = EventLoopBuilder::<UserEvent>::with_user_event().build();
    let proxy = event_loop.create_proxy();

    let window = WindowBuilder::new()
        .with_title(args.title.clone())
        .with_inner_size(LogicalSize::new(480.0, 760.0))
        .with_min_inner_size(LogicalSize::new(360.0, 480.0))
        .build(&event_loop)
        .unwrap_or_else(|e| fail(&format!("cannot open the window: {e}")));

    // Keep a separate, persistent browser profile for Spotify and YouTube Music. This lets a
    // previously authenticated account reconnect with one click instead of repeating credentials.
    // The profile lives in the user's app-data directory, never beside the installed executable.
    let mut context = WebContext::new(Some(data_dir.clone()));
    let on_load = proxy.clone();
    let builder = WebViewBuilder::new_with_web_context(&mut context)
        .with_url(if args.youtube_music { GOOGLE_LOGIN.to_string() } else { login_url(&args.lang) })
        // A password manager's paste.
        .with_clipboard(true)
        // The challenge step and the "continue with" providers can open a second window; refused,
        // that tap does nothing and the page reads as frozen (the phone allows them too).
        .with_new_window_req_handler(|_url, _features| NewWindowResponse::Allow)
        .with_on_page_load_handler(move |event, _url| {
            if let PageLoadEvent::Finished = event {
                let _ = on_load.send_event(UserEvent::Check);
            }
        });

    // Google refuses a browser whose name is not what the rest of it says; the webview's own is.
    let builder = if args.youtube_music { builder } else { builder.with_user_agent(USER_AGENT) };

    #[cfg(any(target_os = "windows", target_os = "macos", target_os = "ios", target_os = "android"))]
    let built = builder.build(&window);
    #[cfg(not(any(target_os = "windows", target_os = "macos", target_os = "ios", target_os = "android")))]
    let built = {
        use tao::platform::unix::WindowExtUnix;
        use wry::WebViewBuilderExtUnix;
        match window.default_vbox() {
            Some(vbox) => builder.build_gtk(vbox),
            None => fail("the window has no GTK container for the webview"),
        }
    };
    let webview = built.unwrap_or_else(|e| fail(&format!("cannot start the system's webview: {e}")));

    // Launched from the app, the window may otherwise open behind it.
    window.set_focus();

    if args.watch_stdin {
        let cancel = proxy.clone();
        std::thread::spawn(move || {
            let _ = std::io::copy(&mut std::io::stdin().lock(), &mut std::io::sink());
            let _ = cancel.send_event(UserEvent::Cancel);
        });
    }

    let mut webview: Option<WebView> = Some(webview);
    let mut window = Some(window);
    let mut next_check = Instant::now() + POLL;

    event_loop.run(move |event, _target, control_flow| {
        // Kept for as long as the webview: dropping it early loses what it holds on some systems.
        let _ = &context;

        let check = match event {
            Event::NewEvents(StartCause::ResumeTimeReached { .. }) => true,
            Event::UserEvent(UserEvent::Check) => true,
            Event::UserEvent(UserEvent::Cancel)
            | Event::WindowEvent { event: WindowEvent::CloseRequested, .. } => {
                *control_flow = ControlFlow::ExitWithCode(1);
                false
            }
            Event::LoopDestroyed => {
                // The webview first: WebView2's processes hold the data folder until it is gone.
                drop(webview.take());
                drop(window.take());
                return;
            }
            _ => false,
        };

        // Not once an exit was asked for: the code is sticky, and a closed window must not answer.
        let exiting = matches!(*control_flow, ControlFlow::ExitWithCode(_));
        if check && !exiting && !SIGNED_IN.load(Ordering::SeqCst) {
            let found = webview.as_ref().and_then(|w| {
                if args.youtube_music { find_youtube(w).map(|c| ("cookie", c)) } else { find_sp_dc(w).map(|c| ("sp_dc", c)) }
            });
            if let Some((name, cookie)) = found {
                SIGNED_IN.store(true, Ordering::SeqCst);
                answer(&format!("{{\"{name}\":{}}}", json_string(&cookie)));
                if let Some(w) = window.as_ref() {
                    w.set_visible(false);
                }
                *control_flow = ControlFlow::ExitWithCode(0);
                return;
            }
            next_check = Instant::now() + POLL;
        }

        // Otherwise sleep until the next look at the cookies.
        if !exiting {
            *control_flow = ControlFlow::WaitUntil(next_check);
        }
    });
}

fn parse_args() -> Result<Args, String> {
    let mut args = Args {
        lang: "en".to_string(),
        title: "Rustify — Spotify".to_string(),
        watch_stdin: false,
        youtube_music: false,
    };
    let mut it = std::env::args().skip(1);
    while let Some(arg) = it.next() {
        match arg.as_str() {
            "--lang" => args.lang = it.next().ok_or("--lang needs a language code")?,
            "--title" => args.title = it.next().ok_or("--title needs a title")?,
            "--watch-stdin" => args.watch_stdin = true,
            "--youtube-music" => {
                args.youtube_music = true;
                args.title = "Rustify — YouTube Music".to_string();
            }
            other => return Err(format!("unknown argument: {other}")),
        }
    }
    // It goes into the URL's path, so only what a language tag is made of.
    let tag_ok = !args.lang.is_empty()
        && args.lang.len() <= 12
        && args.lang.chars().all(|c| c.is_ascii_alphanumeric() || c == '-');
    if !tag_ok {
        return Err(format!("not a language code: {}", args.lang));
    }
    Ok(args)
}

/// The phone's login URL (`SPOTIFY_LOGIN_URL`), in [lang]'s language.
fn login_url(lang: &str) -> String {
    format!("https://accounts.spotify.com/{lang}/login?continue=https%3A%2F%2Fopen.spotify.com%2F")
}

/// `sp_dc`, if the login has set it. All the cookies and a filter of our own rather than
/// `cookies_for_url`: on macOS that one keeps only cookies whose domain is the URL's host exactly,
/// and `sp_dc` is set for the parent domain, `.spotify.com`.
fn find_sp_dc(webview: &WebView) -> Option<String> {
    let cookies = webview.cookies().ok()?;
    cookies
        .iter()
        .find(|c| {
            c.name() == "sp_dc"
                && !c.value().is_empty()
                && c.domain().is_none_or(|d| {
                    let d = d.trim_start_matches('.');
                    d == "spotify.com" || d.ends_with(".spotify.com")
                })
        })
        .map(|c| c.value().to_string())
}

const GOOGLE_LOGIN: &str = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F";

/// Every cookie of youtube.com, once the page is back on the site signed in: Google sets part of them
/// before the sign-in ends.
fn find_youtube(webview: &WebView) -> Option<String> {
    if !webview.url().ok()?.starts_with("https://music.youtube.com") {
        return None;
    }
    let cookies = webview.cookies().ok()?;
    let ours: Vec<_> = cookies
        .iter()
        .filter(|c| {
            let domain = c.domain().unwrap_or_default().trim_start_matches('.');
            domain == "youtube.com"
                || domain.ends_with(".youtube.com")
                || (c.name() == "__Secure-3PAPISID"
                    && (domain == "google.com" || domain.ends_with(".google.com")))
        })
        .collect();
    ours.iter().any(|c| matches!(c.name(), "SAPISID" | "__Secure-3PAPISID") && !c.value().is_empty()).then(|| {
        ours.iter().map(|c| format!("{}={}", c.name(), c.value())).collect::<Vec<_>>().join("; ")
    })
}

/// The one line on standard output; a second call (a panic on the way out) writes nothing.
fn answer(line: &str) {
    if ANSWERED.swap(true, Ordering::SeqCst) {
        return;
    }
    let mut out = std::io::stdout().lock();
    let _ = writeln!(out, "{line}");
    let _ = out.flush();
}

/// A failure to start: `{"error":…}` and exit 2.
fn fail(message: &str) -> ! {
    answer(&format!("{{\"error\":{}}}", json_string(message)));
    std::process::exit(2)
}

/// GTK that cannot find a display, a webview that cannot start, anything else that panics: the app
/// gets `{"error":…}` instead of a line it cannot read.
fn install_panic_hook() {
    std::panic::set_hook(Box::new(|info| {
        let payload = info.payload();
        let message = payload
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| payload.downcast_ref::<String>().cloned())
            .unwrap_or_else(|| "the sign-in window failed".to_string());
        answer(&format!("{{\"error\":{}}}", json_string(&message)));
        // Signed in and then failed on the way out: the answer already given stands.
        std::process::exit(if SIGNED_IN.load(Ordering::SeqCst) { 0 } else { 2 })
    }));
}

fn json_string(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    out.push('"');
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

fn persistent_data_dir(youtube_music: bool) -> std::io::Result<PathBuf> {
    let service = if youtube_music { "youtube-music" } else { "spotify" };
    #[cfg(target_os = "windows")]
    let base = std::env::var_os("LOCALAPPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("APPDATA").map(PathBuf::from))
        .ok_or_else(|| std::io::Error::new(std::io::ErrorKind::NotFound, "LOCALAPPDATA is not set"))?;

    #[cfg(target_os = "macos")]
    let base = PathBuf::from(std::env::var_os("HOME")
        .ok_or_else(|| std::io::Error::new(std::io::ErrorKind::NotFound, "HOME is not set"))?)
        .join("Library").join("Application Support");

    #[cfg(all(unix, not(target_os = "macos")))]
    let base = std::env::var_os("XDG_DATA_HOME")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|home| PathBuf::from(home).join(".local").join("share")))
        .ok_or_else(|| std::io::Error::new(std::io::ErrorKind::NotFound, "neither XDG_DATA_HOME nor HOME is set"))?;

    let dir = base.join("Rustify").join("sign-in").join(service);
    std::fs::create_dir_all(&dir)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&dir, std::fs::Permissions::from_mode(0o700))?;
    }
    Ok(dir)
}
