//! Errors that cross the FFI boundary.

/// Every fallible core call returns this. In Kotlin it becomes the sealed exception class
/// `CoreException`, with one subclass per variant.
///
/// Variants carry plain strings rather than source errors because the source types (I/O errors,
/// SDK errors, …) cannot cross the FFI. Add context when converting, so the message is useful.
///
/// `export(Display)` makes the Kotlin exception's `toString()` use the `#[error]` text below.
#[derive(Debug, thiserror::Error, estuary_ffi::Error)]
pub enum CoreError {
    /// The caller passed an argument the core cannot work with.
    #[error("invalid argument: {reason}")]
    InvalidArgument { reason: String },

    /// Reading or writing the core's on-disk state failed.
    #[error("storage error: {reason}")]
    Storage { reason: String },

    /// A background task panicked or was cancelled before it produced a result.
    #[error("background task failed: {reason}")]
    Task { reason: String },

    /// The server could not be reached or returned an unexpected error.
    #[error("network error: {reason}")]
    Network { reason: String },

    /// Credentials were rejected, the sign-in flow failed, or the session was revoked.
    #[error("authentication failed: {reason}")]
    Authentication { reason: String },

    /// The server lacks something Estuary requires (e.g. native sliding sync).
    #[error("unsupported: {reason}")]
    Unsupported { reason: String },

    /// The requested chat or object does not exist (any more).
    #[error("not found: {reason}")]
    NotFound { reason: String },

    /// The operation needs a signed-in account on that network.
    #[error("not signed in: {reason}")]
    NotSignedIn { reason: String },
}

impl CoreError {
    pub fn invalid_argument(reason: impl Into<String>) -> Self {
        Self::InvalidArgument {
            reason: reason.into(),
        }
    }

    pub fn storage(reason: impl Into<String>) -> Self {
        Self::Storage {
            reason: reason.into(),
        }
    }

    pub fn network(reason: impl Into<String>) -> Self {
        Self::Network {
            reason: reason.into(),
        }
    }

    pub fn authentication(reason: impl Into<String>) -> Self {
        Self::Authentication {
            reason: reason.into(),
        }
    }

    pub fn unsupported(reason: impl Into<String>) -> Self {
        Self::Unsupported {
            reason: reason.into(),
        }
    }

    pub fn not_found(reason: impl Into<String>) -> Self {
        Self::NotFound {
            reason: reason.into(),
        }
    }

    pub fn not_signed_in(reason: impl Into<String>) -> Self {
        Self::NotSignedIn {
            reason: reason.into(),
        }
    }
}

/// [error] with each of its causes, joined by ": ". Many errors show only their outermost layer
/// ("error sending request for url (…)") and keep why in their sources (a refused certificate,
/// a failed name lookup); duplicates of a layer already shown are left out.
pub fn error_chain(error: &(dyn std::error::Error + 'static)) -> String {
    let mut text = error.to_string();
    let mut source = error.source();
    while let Some(cause) = source {
        let shown = cause.to_string();
        if !shown.is_empty() && !text.contains(&shown) {
            text.push_str(": ");
            text.push_str(&shown);
        }
        source = cause.source();
    }
    text
}

#[cfg(test)]
mod tests {
    use super::*;

    #[derive(Debug, thiserror::Error)]
    #[error("outer")]
    struct Outer(#[source] Inner);

    #[derive(Debug, thiserror::Error)]
    #[error("inner cause")]
    struct Inner;

    #[test]
    fn chains_show_every_cause() {
        assert_eq!(error_chain(&Outer(Inner)), "outer: inner cause");
    }
}
