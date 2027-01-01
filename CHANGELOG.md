# Changelog — TinyASR Android App (`com.tinyasr.app`)

Lịch sử các thay đổi trên fork **DangDuyCuoc/tinyasr** (thêm ứng dụng Android độc lập và workflow tự động build APK).

## AI Handoff Notes (Thông tin tiếp quản nhanh)
- **Thư mục Android:** `android-app/` (Gradle config: `android-app/app/build.gradle`)
- **Package Name:** `com.tinyasr.app` | `minSdk: 24` | `targetSdk: 34`
- **Workflow Build APK:** `.github/workflows/android.yml`
- **Thư viện lõi:** Rust (`Cargo.toml`, `src/`) biên dịch sang JNI/Android + mô hình lượng tử hóa INT4 Zipformer đa ngôn ngữ (~30–38 MiB/mô hình, hỗ trợ tiếng Việt offline).
- **Ứng dụng liên quan:** Đã tích hợp vào `DangDuyCuoc/antigravity-android` từ bản `v3.9.0`.

---

## [v1.0.0] - 2027-01-01
### Added
- Thêm hoàn chỉnh ứng dụng Android **TinyASR** tại thư mục `android-app/` (`com.tinyasr.app`, `versionName "1.0.0"`, `versionCode 1`).
- Thêm GitHub Actions workflow `.github/workflows/android.yml` để tự động biên dịch native Rust + build Android APK.
- Đồng bộ với upstream `dkaraush/tinyasr` (bao gồm sửa lỗi trailing Zapformer frames và giấy phép Apache 2.0).
