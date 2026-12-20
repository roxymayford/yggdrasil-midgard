//! Build script: menyematkan ikon `.ico` dan metadata versi ke executable Windows.

fn main() {
    println!("cargo:rerun-if-changed=assets/yggdrasil.ico");

    #[cfg(windows)]
    {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("assets/yggdrasil.ico");
        res.set("ProductName", "Yggdrasil");
        res.set("InternalName", "Yggdrasil");
        res.set("FileDescription", "Yggdrasil");
        res.set("OriginalFilename", "yggdrasil-desktop.exe");
        if let Err(err) = res.compile() {
            panic!("Gagal menyematkan resource ikon Windows: {err}");
        }
    }
}
