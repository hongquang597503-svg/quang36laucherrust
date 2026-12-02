# quang36laucherrust (v1.0.3)

**quang36laucherrust** là trình khởi chạy (launcher) **Minecraft: Java Edition** mã nguồn mở (**GPL-3.0**) dành cho Android (`arm64-v8a`), xây dựng với **lõi Rust** và **giao diện tối màn ngang (Landscape Dark UI) Jetpack Compose**, hỗ trợ **Full Pack Mod + Shader** và tự động tối ưu theo chip **Qualcomm Snapdragon** & **MediaTek Dimensity**.

## Tính năng mới ở v1.0.3 & v1.0.2

* **Sửa lỗi tải OpenJDK ARM64 (v1.0.3):** Chuyển sang bản Android ARM64 chuẩn có `libjvm.so` (`jre8` / `jre17` / `jre21` từ `AngelAuraMC/angelauramc-openjdk-build`), hỗ trợ stream trực tiếp xuống đĩa + hiển thị tiến độ MB theo thời gian thực ngay trong màn hình thiết lập.

* **Avatar ứng dụng riêng (Adaptive Icon):** Biểu tượng khối lập phương Emerald kết hợp khung Rust/Cyan trên nền Obsidian tối.
* **Giao diện màn ngang hoàn chỉnh (`sensorLandscape`):** `NavigationRail` bên trái kèm bố cục 2 cột trên mọi màn hình.
* **1-Chạm Full Pack Mod & Shader:** Cài tự động Fabric Loader (`meta.fabricmc.net`) + bộ mod tối ưu (`Sodium`, `Lithium`, `FerriteCore`, `ImmediatelyFast`, `EntityCulling`, `Iris Shaders`, `ModMenu`, `Fabric API`) + Shader (*Complementary*, *BSL*, *Photon*) trực tiếp từ Modrinth.
* **Quản lý Instance đầy đủ:** Quản lý riêng từng tab **Mods** (`.jar` bật/tắt), **Shaders** (`shaderpacks/`) và **Resource Packs** (`resourcepacks/`).
* **Bộ nút bấm điều khiển nâng cấp:** D-Pad `WASD`, `Sprint (CTRL)`, `Sneak (SHIFT toggle)`, `Drop (Q)`, `Swap Hand (F)`, `ATK`, `USE`, `JUMP`, `INV (E)`, `CHAT (T)`, `F3`, `F5`, `TAB`, `MOUSE toggle`, `Hotbar 1–9`, `Ẩn/Hiện HUD` — và đã sửa lỗi đè nút lên hộp thoại khi thiếu runtime.
* **Tải & Nhập Runtime ngay trong App (không cần Root):** Tải **OpenJDK 17 / 8 ARM64** trực tiếp từ `PojavLauncherTeam/android-openjdk-build-multiarch` (giải nén `.tar.xz` bằng lõi Rust `tar` + `lzma-rs`) hoặc nhập gói `.tar.xz`/`.zip` qua trình chọn file Android (SAF).

## Kiến trúc dự án

```text
quang36laucherrust/
├── LICENSE                        # GNU General Public License v3.0
├── rust/
│   ├── Cargo.toml                 # Cargo workspace
│   └── crates/
│       ├── launcher-core/         # Chip Detect, Mojang, Fabric, Modrinth, CurseForge, Auth, Runtime Pack, Instance
│       ├── launcher-ffi/          # Thư viện JNI (libquang36_launcher_core.so)
│       └── launcher-cli/          # CLI test trực tiếp trên Termux/PC (quang36-cli)
├── android/                       # Ứng dụng Android màn ngang (Kotlin + Jetpack Compose Dark Material 3)
└── .github/workflows/android-ci.yml # CI tự động clippy, cargo test & build APK arm64-v8a
```

## Tối ưu riêng cho Snapdragon & Dimensity

| Dòng chip | GPU | Chiến lược trong `launcher-core/src/chip_detect.rs` |
|---|---|---|
| **Snapdragon (Adreno 6xx/7xx)** | Adreno | Tự chọn **Turnip + Zink** (`use_custom_turnip_driver = true`), bật cờ Mesa/Zink GL 4.6 để hỗ trợ Sodium & Iris Shaders. |
| **Snapdragon (Adreno 8xx)** | Adreno 830+ | Cảnh báo tương thích kiến trúc mới, mặc định **MobileGlues** ổn định. |
| **Dimensity (Mali)** | Mali-G57/G68/G615 | **Khóa không nạp Turnip**, dùng **MobileGlues** hoặc **GL4ES** tối ưu cho Mali. |
| **Dimensity Flagship (Immortalis)** | Immortalis-G720/G715 | **Không nạp Turnip**, dùng **MobileGlues** hoặc **System Vulkan + Zink**. |

## Build thủ công hoặc qua GitHub Actions

```bash
cd rust
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
cargo ndk -t arm64-v8a --platform 26 -o ../android/app/src/main/jniLibs build -p launcher-ffi --release
cd ../android
gradle assembleDebug
```
