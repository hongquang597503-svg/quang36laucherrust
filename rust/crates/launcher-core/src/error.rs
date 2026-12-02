use thiserror::Error;

pub type Result<T> = std::result::Result<T, LauncherError>;

#[derive(Debug, Error)]
pub enum LauncherError {
    #[error("HTTP request failed: {0}")]
    Http(#[from] reqwest::Error),

    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("JSON serialization/parsing error: {0}")]
    Json(#[from] serde_json::Error),

    #[error("ZIP archive error: {0}")]
    Zip(#[from] zip::result::ZipError),

    #[error("Checksum mismatch for {path}: expected {expected}, got {actual}")]
    ChecksumMismatch {
        path: String,
        expected: String,
        actual: String,
    },

    #[error("Invalid manifest or unsafe path: {0}")]
    InvalidManifest(String),

    #[error("Instance not found: {0}")]
    InstanceNotFound(String),

    #[error("Minecraft version not found: {0}")]
    VersionNotFound(String),

    #[error("Authentication failed: {0}")]
    Auth(String),

    #[error("API key required: {0}")]
    ApiKeyMissing(String),
}
