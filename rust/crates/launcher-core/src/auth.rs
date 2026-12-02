use crate::error::{LauncherError, Result};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

const MS_DEVICE_CODE_URL: &str =
    "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
const MS_TOKEN_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
const XBL_AUTH_URL: &str = "https://user.auth.xboxlive.com/user/authenticate";
const XSTS_AUTH_URL: &str = "https://xsts.auth.xboxlive.com/xsts/authorize";
const MC_LOGIN_XBOX_URL: &str = "https://api.minecraftservices.com/authentication/login_with_xbox";
const MC_PROFILE_URL: &str = "https://api.minecraftservices.com/minecraft/profile";

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AccountKind {
    Microsoft,
    Offline,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AccountProfile {
    pub kind: AccountKind,
    pub username: String,
    pub uuid: String,
    pub access_token: String,
    pub refresh_token: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DeviceCodeResponse {
    pub device_code: String,
    pub user_code: String,
    pub verification_uri: String,
    pub expires_in: u64,
    pub interval: u64,
    pub message: Option<String>,
}

#[derive(Debug, Deserialize)]
struct MsTokenResponse {
    access_token: Option<String>,
    refresh_token: Option<String>,
    error: Option<String>,
    error_description: Option<String>,
}

#[derive(Debug, Deserialize)]
struct XblResponse {
    #[serde(rename = "Token")]
    token: String,
    #[serde(rename = "DisplayClaims")]
    display_claims: DisplayClaims,
}

#[derive(Debug, Deserialize)]
struct DisplayClaims {
    xui: Vec<XuiClaim>,
}

#[derive(Debug, Deserialize)]
struct XuiClaim {
    uhs: String,
}

#[derive(Debug, Deserialize)]
struct McLoginResponse {
    access_token: String,
}

#[derive(Debug, Deserialize)]
struct McProfileResponse {
    id: String,
    name: String,
}

/// Creates a local offline profile with deterministic UUID (for singleplayer/LAN testing without MSA).
pub fn create_offline_profile(username: &str) -> Result<AccountProfile> {
    let trimmed = username.trim();
    if trimmed.is_empty() || trimmed.len() > 16 {
        return Err(LauncherError::Auth(
            "Tên người chơi offline phải từ 1 đến 16 ký tự.".into(),
        ));
    }
    let digest = Sha256::digest(format!("OfflinePlayer:{trimmed}").as_bytes());
    let hex_str = hex::encode(&digest[..16]);
    let uuid = format!(
        "{}-{}-{}-{}-{}",
        &hex_str[0..8],
        &hex_str[8..12],
        &hex_str[12..16],
        &hex_str[16..20],
        &hex_str[20..32]
    );
    Ok(AccountProfile {
        kind: AccountKind::Offline,
        username: trimmed.to_string(),
        uuid,
        access_token: "0".to_string(),
        refresh_token: None,
    })
}

/// Starts Microsoft OAuth 2.0 Device Code flow. Requires a registered Azure App `client_id`.
pub async fn request_device_code(
    client: &Client,
    azure_client_id: &str,
) -> Result<DeviceCodeResponse> {
    if azure_client_id.trim().is_empty() {
        return Err(LauncherError::Auth(
            "Thiếu Azure Client ID để đăng nhập Microsoft.".into(),
        ));
    }
    let resp = client
        .post(MS_DEVICE_CODE_URL)
        .form(&[
            ("client_id", azure_client_id),
            ("scope", "XboxLive.signin offline_access"),
        ])
        .send()
        .await?
        .error_for_status()?
        .json::<DeviceCodeResponse>()
        .await?;
    Ok(resp)
}

/// Polls Microsoft token endpoint once and exchanges for Xbox Live -> XSTS -> Minecraft profile.
pub async fn complete_device_code_auth(
    client: &Client,
    azure_client_id: &str,
    device_code: &str,
) -> Result<AccountProfile> {
    let token_resp = client
        .post(MS_TOKEN_URL)
        .form(&[
            ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
            ("client_id", azure_client_id),
            ("device_code", device_code),
        ])
        .send()
        .await?
        .json::<MsTokenResponse>()
        .await?;

    if let Some(err) = token_resp.error {
        return Err(LauncherError::Auth(format!(
            "{err}: {}",
            token_resp.error_description.unwrap_or_default()
        )));
    }

    let ms_access_token = token_resp
        .access_token
        .ok_or_else(|| LauncherError::Auth("Không nhận được Microsoft access_token".into()))?;
    let refresh_token = token_resp.refresh_token;

    // 1. Xbox Live User Auth
    let xbl_body = serde_json::json!({
        "Properties": {
            "AuthMethod": "RPS",
            "SiteName": "user.auth.xboxlive.com",
            "RpsTicket": format!("d={ms_access_token}")
        },
        "RelyingParty": "http://auth.xboxlive.com",
        "TokenType": "JWT"
    });
    let xbl = client
        .post(XBL_AUTH_URL)
        .json(&xbl_body)
        .send()
        .await?
        .error_for_status()?
        .json::<XblResponse>()
        .await?;
    let user_hash = xbl
        .display_claims
        .xui
        .first()
        .map(|x| x.uhs.clone())
        .ok_or_else(|| LauncherError::Auth("Thiếu Xbox userhash (uhs)".into()))?;

    // 2. XSTS Token
    let xsts_body = serde_json::json!({
        "Properties": {
            "SandboxId": "RETAIL",
            "UserTokens": [xbl.token]
        },
        "RelyingParty": "rp://api.minecraftservices.com/",
        "TokenType": "JWT"
    });
    let xsts = client
        .post(XSTS_AUTH_URL)
        .json(&xsts_body)
        .send()
        .await?
        .error_for_status()?
        .json::<XblResponse>()
        .await?;

    // 3. Minecraft Services Token
    let mc_login = client
        .post(MC_LOGIN_XBOX_URL)
        .json(&serde_json::json!({
            "identityToken": format!("XBL3.0 x={user_hash};{}", xsts.token)
        }))
        .send()
        .await?
        .error_for_status()?
        .json::<McLoginResponse>()
        .await?;

    // 4. Fetch Minecraft Profile
    let profile = client
        .get(MC_PROFILE_URL)
        .bearer_auth(&mc_login.access_token)
        .send()
        .await?
        .error_for_status()?
        .json::<McProfileResponse>()
        .await?;

    Ok(AccountProfile {
        kind: AccountKind::Microsoft,
        username: profile.name,
        uuid: profile.id,
        access_token: mc_login.access_token,
        refresh_token,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_profile_deterministic_uuid() {
        let a = create_offline_profile("Quang36").unwrap();
        let b = create_offline_profile("Quang36").unwrap();
        assert_eq!(a.uuid, b.uuid);
        assert_eq!(a.username, "Quang36");
        assert!(create_offline_profile("").is_err());
    }
}
