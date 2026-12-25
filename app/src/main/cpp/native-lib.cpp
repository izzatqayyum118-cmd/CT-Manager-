#include <jni.h>
#include <algorithm>
#include <string>
#include <cctype>

static std::string lower(std::string value) {
    std::transform(value.begin(), value.end(), value.begin(),
        [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return value;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_ctmanager_MainActivity_nativeFileLabel(
        JNIEnv* env, jclass, jstring input) {
    const char* chars = env->GetStringUTFChars(input, nullptr);
    std::string name = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(input, chars);

    const auto dot = name.find_last_of('.');
    const std::string ext = dot == std::string::npos
        ? "" : lower(name.substr(dot + 1));

    std::string label = "FILE";
    if (ext == "txt" || ext == "md" || ext == "json" ||
        ext == "xml" || ext == "yaml" || ext == "yml" ||
        ext == "ini" || ext == "log") {
        label = "TEXT  /  " + ext;
    } else if (ext == "png" || ext == "jpg" || ext == "jpeg" ||
               ext == "webp" || ext == "gif") {
        label = "IMAGE  /  " + ext;
    } else if (ext == "mp3" || ext == "wav" || ext == "ogg" ||
               ext == "m4a" || ext == "flac") {
        label = "AUDIO  /  " + ext;
    } else if (ext == "mp4" || ext == "mkv" || ext == "webm" ||
               ext == "3gp") {
        label = "VIDEO  /  " + ext;
    } else if (ext == "zip" || ext == "7z" || ext == "rar" ||
               ext == "tar" || ext == "gz") {
        label = "ARCHIVE  /  " + ext;
    } else if (ext == "apk" || ext == "aab") {
        label = "ANDROID PACKAGE";
    } else if (ext == "so" || ext == "dex" || ext == "jar") {
        label = "BINARY  /  " + ext;
    }
    return env->NewStringUTF(label.c_str());
}
