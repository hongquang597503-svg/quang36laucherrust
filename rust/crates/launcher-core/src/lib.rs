pub mod auth;
pub mod chip_detect;
pub mod curseforge;
pub mod download;
pub mod error;
pub mod fabric;
pub mod instance;
pub mod modrinth;
pub mod mojang;
pub mod runtime_pack;

use reqwest::Client;
use std::time::Duration;

/// Builds the shared HTTP client with rustls and sensible timeouts for mobile networks.
pub fn build_http_client() -> error::Result<Client> {
    let client = Client::builder()
        .connect_timeout(Duration::from_secs(15))
        .timeout(Duration::from_secs(120))
        .pool_max_idle_per_host(12)
        .user_agent("quang36laucherrust/0.1.0")
        .build()?;
    Ok(client)
}
