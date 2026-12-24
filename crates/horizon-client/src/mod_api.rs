//! Re-exports the mod API vocabulary for the Android cdylib.
//!
//! Upstream moved the API out of `horizon-client` into `horizon-mod-vocab`, which
//! the engine crates depend on under the `mod_api` crate alias. The Android cdylib
//! compiles the same shared gameplay source and declares `horizon_client::mod_api`
//! so paths written against the fork's old root module keep resolving.
pub use ::mod_api::*;
