use axum::http::{header, HeaderMap, StatusCode};
use subtle::ConstantTimeEq;

/// Constant-time token verification to prevent timing side-channel leaks.
pub fn verify_token(provided: &str, expected: &str) -> bool {
    let a = provided.as_bytes();
    let b = expected.as_bytes();
    if a.len() != b.len() {
        return false;
    }
    bool::from(a.ct_eq(b))
}

/// Rejects any request carrying an HTTP `Origin` header to prevent
/// Cross-Site WebSocket Hijacking (CSWSH) / CSRF from browser tabs hitting localhost.
pub fn validate_no_origin(headers: &HeaderMap) -> Result<(), (StatusCode, &'static str)> {
    if let Some(origin) = headers.get(header::ORIGIN) {
        if !origin.as_bytes().is_empty() {
            return Err((
                StatusCode::FORBIDDEN,
                "Browser Origin headers are forbidden on local bridge",
            ));
        }
    }
    Ok(())
}

/// Validates:
/// 1. Strict `Origin` rejection (anti-CSWSH / CSRF).
/// 2. `Authorization: Bearer <token>` header matching the bridge pairing token.
pub fn validate_request_headers(
    headers: &HeaderMap,
    expected_token: &str,
) -> Result<(), (StatusCode, &'static str)> {
    validate_no_origin(headers)?;

    let auth_header = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .ok_or((StatusCode::UNAUTHORIZED, "Missing Authorization header"))?;

    let token = auth_header
        .strip_prefix("Bearer ")
        .ok_or((StatusCode::UNAUTHORIZED, "Expected Bearer token"))?;

    if !verify_token(token.trim(), expected_token) {
        return Err((StatusCode::UNAUTHORIZED, "Invalid pairing token"));
    }

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::HeaderValue;

    #[test]
    fn rejects_origin_header_even_with_valid_token() {
        let mut headers = HeaderMap::new();
        headers.insert(
            header::AUTHORIZATION,
            HeaderValue::from_static("Bearer secret123"),
        );
        headers.insert(
            header::ORIGIN,
            HeaderValue::from_static("https://evil.example"),
        );

        let res = validate_request_headers(&headers, "secret123");
        assert_eq!(
            res,
            Err((
                StatusCode::FORBIDDEN,
                "Browser Origin headers are forbidden on local bridge"
            ))
        );
    }

    #[test]
    fn accepts_valid_bearer_without_origin() {
        let mut headers = HeaderMap::new();
        headers.insert(
            header::AUTHORIZATION,
            HeaderValue::from_static("Bearer secret123"),
        );
        assert!(validate_request_headers(&headers, "secret123").is_ok());
    }

    #[test]
    fn rejects_wrong_token() {
        let mut headers = HeaderMap::new();
        headers.insert(
            header::AUTHORIZATION,
            HeaderValue::from_static("Bearer wrong"),
        );
        assert_eq!(
            validate_request_headers(&headers, "secret123"),
            Err((StatusCode::UNAUTHORIZED, "Invalid pairing token"))
        );
    }
}
