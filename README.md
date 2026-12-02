# quang36laucherrust

**quang36laucherrust** là trình khởi chạy (launcher) **Minecraft: Java Edition** mã nguồn mở (GPL-3.0) dành cho Android (`arm64-v8a`), xây dựng với **lõi Rust** và **giao diện tối (Dark UI) Jetpack Compose**, tập trung hỗ trợ **Modpack** (Modrinth `.mrpack`, Forge/Fabric/NeoForge/Quilt) và tự động tinh chỉnh cấu hình theo dòng chip **Qualcomm Snapdragon** và **MediaTek Dimensity**.

## Kiến trúc dự án

```text
quang36laucherrust/
├── LICENSE                        # GNU General Public License v3.0
├── rust/
│   ├── Cargo.toml                 # Cargo workspace
│   └── crates/
│       ├── launcher-core/         # Lõi thuần Rust: Chip Detect, Mojang, Modrinth, CurseForge, Auth, Instance
│       ├── launcher-ffi/          # Thư viện JNI (libquang36_launcher_core.so) kết nối Rust <-> Kotlin
│       └── launcher-cli/          # CLI test trực tiếp trên Termux/PC (quang36-cli)
├── android/                       # Ứng dụng Android (Kotlin + Jetpack Compose Dark Material 3)
│   └── app/src/main/kotlin/dev/quang36/laucherrust/
│       ├── bridge/                # RustBridge JNI + DTOs
│       ├── ui/                    # Dark UI: Trang chủ, Modpacks, Instances, Cài đặt
│       └── runtime/               # SurfaceView game, Touch Controls Overlay, RuntimeManager
└── .github/workflows/android-ci.yml # CI tự động test Rust & build file APK arm64-v8a
```

## Tối ưu riêng cho Snapdragon & Dimensity

Vì các modpack Java (Forge/Fabric/NeoForge) bắt buộc phải chạy qua máy ảo Java (**OpenJDK ARM64**), hiệu năng game phụ thuộc lớn vào **Renderer GPU + Driver + JVM Flags** phù hợp với từng kiến trúc chip:

| Dòng chip | GPU | Chiến lược trong `launcher-core/src/chip_detect.rs` |
|---|---|---|
| **Snapdragon (Adreno 6xx/7xx)** | Adreno | Tự chọn **Turnip + Zink** (`use_custom_turnip_driver = true`), bật cờ Mesa/Zink GL 4.6 để hỗ trợ Sodium & Shader. |
| **Snapdragon (Adreno 8xx)** | Adreno 830+ | Cảnh báo tương thích kiến trúc mới, mặc định **MobileGlues** ổn định (có thể chuyển thử Turnip). |
| **Dimensity (Mali)** | Mali-G57/G68/G615 | **Khóa không nạp Turnip** (tránh crash), chọn **MobileGlues** hoặc **GL4ES** nhẹ tối ưu cho Mali. |
| **Dimensity Flagship (Immortalis)** | Immortalis-G720/G715 | **Không nạp Turnip**, chọn **MobileGlues** hoặc **System Vulkan + Zink** kèm cờ tối ưu Mali. |

Lõi Rust đồng thời tính toán mức RAM Heap (`-Xms`/`-Xmx`) an toàn theo dung lượng RAM vật lý để tránh Android Low Memory Killer (LMKD) đóng game khi chơi modpack nặng.

## Biên dịch & Kiểm thử lõi Rust (trên Termux hoặc PC)

```bash
cd rust
cargo test --workspace
cargo run -p launcher-cli -- detect --sim snapdragon-8-gen-3
cargo run -p launcher-cli -- detect --sim dimensity-9300
cargo run -p launcher-cli -- search "Fabulously Optimized" --type modpack --loader fabric
```

## Build APK Android (`arm64-v8a`)

1. Đẩy mã nguồn lên GitHub — workflow `.github/workflows/android-ci.yml` sẽ tự động:
   - Chạy `cargo test --workspace`
   - Biên dịch `libquang36_launcher_core.so` bằng `cargo-ndk` cho `arm64-v8a`
   - Build file `quang36laucherrust-arm64-debug.apk` và đính kèm trong mục **Actions → Artifacts**.
2. Hoặc build thủ công trên máy tính có Android SDK + NDK + `cargo-ndk`:
   ```bash
   cd rust
   cargo ndk -t arm64-v8a --platform 26 -o ../android/app/src/main/jniLibs build -p launcher-ffi --release
   cd ../android
   gradle assembleDebug
   ```

## Lưu ý về Runtime JVM & Native Renderers

Repo mã nguồn này chứa toàn bộ lõi Rust, giao diện Dark UI Android và bộ điều phối `LaunchSpec`. Để thực thi trực tiếp file `.jar` của *Minecraft: Java Edition* trên điện thoại thật, bạn cần nạp thêm gói **OpenJDK ARM64 (`libjvm.so`)** và các thư viện cầu nối **LWJGL / Renderer (`libpojavexec.so`, Turnip, Zink, MobileGlues, GL4ES)** tương thích giấy phép GPL-3.0 vào thư mục runtime của ứng dụng (`files/quang36_data/runtime/`).
