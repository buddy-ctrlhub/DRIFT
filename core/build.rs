fn main() {
    // whisper.cpp is cross-compiled separately (scripts/build-whisper.sh) into
    // libdrift_whisper.so and packaged in jniLibs; only Android links against it.
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        let manifest_dir = std::env::var("CARGO_MANIFEST_DIR").unwrap_or_else(|_| ".".into());
        let lib_dir = std::path::Path::new(&manifest_dir)
            .join("..")
            .join("android")
            .join("app")
            .join("src")
            .join("main")
            .join("jniLibs")
            .join("arm64-v8a");
        println!("cargo:rustc-link-search=native={}", lib_dir.display());
        println!("cargo:rustc-link-lib=dylib=drift_whisper");
        println!("cargo:rerun-if-changed={}", lib_dir.join("libdrift_whisper.so").display());
    }
}
