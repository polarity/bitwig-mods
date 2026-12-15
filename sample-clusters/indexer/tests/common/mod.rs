// Match the canonical paths stored by the index, including macOS /var -> /private/var.
// Keep normal drive paths on Windows, where canonicalize adds a verbatim prefix.
pub fn tempdir() -> tempfile::TempDir {
    #[cfg(target_os = "macos")]
    return tempfile::tempdir_in(std::env::temp_dir().canonicalize().unwrap()).unwrap();
    #[cfg(not(target_os = "macos"))]
    tempfile::tempdir().unwrap()
}
