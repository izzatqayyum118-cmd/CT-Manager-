# CT Manager

A privacy-first Android file manager project.

## Current MVP
- Choose a folder using Android's Storage Access Framework (SAF).
- Browse files and folders inside the selected tree.
- Create folders and text files.
- Open and edit plain-text files.
- Delete selected items with confirmation (long-press an item).

## Privacy
CT Manager does not request broad storage access or use root. Folder access is granted by the user through Android's system picker and persisted by the app. No analytics, ads, account, or network permission is included.

## Build
Open this repository in Android Studio or another Android Gradle environment. Use JDK 17 and Gradle 8.9 or newer compatible with Android Gradle Plugin 8.7.3.

The repository currently contains source code, not a prebuilt APK.
