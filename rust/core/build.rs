//! `desktop_calls`: the desktop's call media is built in (Windows, Linux and macOS: the
//! estuary-desktop-calls dependency). The code checks this one name instead of the systems each
//! time.
fn main() {
    println!("cargo::rustc-check-cfg=cfg(desktop_calls)");
    let os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if matches!(os.as_str(), "windows" | "linux" | "macos") {
        println!("cargo::rustc-cfg=desktop_calls");
    }
}
