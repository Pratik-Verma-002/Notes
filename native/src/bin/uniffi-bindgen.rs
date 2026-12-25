//! Generates the Kotlin bindings: `cargo run --features bindgen --bin uniffi-bindgen -- generate --library <libnotes_engine.so> --language kotlin --out-dir <dir>`
fn main() {
    uniffi::uniffi_bindgen_main()
}
