use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

fn classify(name: &str) -> &'static str {
    let ext = name.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
    match ext.as_str() {
        "apk" => "apk",
        "zip" | "rar" | "7z" | "tar" | "gz" | "bz2" | "xz" => "archive",
        "jpg" | "jpeg" | "png" | "gif" | "webp" | "bmp" | "svg" | "heic" => "image",
        "mp3" | "wav" | "m4a" | "ogg" | "flac" | "aac" | "opus" => "audio",
        "mp4" | "mkv" | "mov" | "webm" | "avi" | "3gp" => "video",
        "pdf" => "pdf",
        "txt" | "md" | "json" | "xml" | "html" | "htm" | "css" | "js" | "kt" | "java" | "cpp" | "h" | "py" | "log" | "rs" | "toml" | "yaml" | "yml" => "text",
        "doc" | "docx" | "odt" | "rtf" => "document",
        "xls" | "xlsx" | "csv" | "ods" => "spreadsheet",
        "ppt" | "pptx" | "odp" => "presentation",
        _ => "file",
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ctmanager_MainActivity_rustFileCategory(
    mut env: JNIEnv,
    _class: JClass,
    name: JString,
) -> jstring {
    let value: String = match env.get_string(&name) {
        Ok(value) => value.into(),
        Err(_) => String::new(),
    };
    let result = classify(&value);
    env.new_string(result).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}
