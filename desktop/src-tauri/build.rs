fn main() {
    println!("cargo:rerun-if-env-changed=PUBLIC_STORE_URL");
    tauri_build::build();
}
