# quang36laucherrust (v2.0.0)

**quang36laucherrust** là trình khởi chạy (launcher) **Minecraft: Java Edition** mã nguồn mở (**GPL-3.0**) dành cho Android (`arm64-v8a`), xây dựng với **lõi Rust** + **Native JVM/LWJGL Bridge (PojavLauncher GPL-3.0 & MobileGlues LGPL-2.1)** và **giao diện tối màn ngang (Landscape Dark UI) Jetpack Compose**, hỗ trợ **Full Pack Mod + Shader** và tự động tối ưu theo chip **Qualcomm Snapdragon** & **MediaTek Dimensity**.

## Tính năng mới ở v2.0.0

* **Khắc phục triệt để lỗi văng ngay khi bấm CHƠI:**
  * Tự động tải sẵn **Minecraft Vanilla JAR + Libraries + Assets** trong gói **1-Chạm Full Pack + Shader**, cài **Fabric Loader** và **Modpack `.mrpack`** (tránh lỗi thiếu `client.jar` làm JVM thoát `exit(1)`).
  * Kiểm tra trước phiên bản Java (`JRE 8 / 17 / 21`) & file Minecraft gốc ngay trong màn hình khởi chạy, cho phép tải bù 1 chạm thay vì sập JVM.
  * Tách `GameLaunchActivity` sang tiến trình `:game` riêng để bảo vệ giao diện Launcher chính, chuẩn hóa UTF-8 ở `stdio_is.c` (tránh CheckJNI abort), bỏ `PROT_WRITE | PROT_EXEC` ở `nsbypass.c` cho Android 14–16 / W^X, hỗ trợ `--add-opens=java.base/java.lang=ALL-UNNAMED` và chờ `surfaceChanged` có kích thước hợp lệ trước khi khởi tạo GL/Vulkan.
* **Tích hợp sẵn Native Bridge & Renderers trong APK:** Đóng gói trực tiếp mã nguồn C/JNI (`libpojavexec.so`, `libexithook.so`, `liblinkerhook.so`, `libpojavexec_awt.so`, `libawt_xawt.so`), `lwjgl-glfw-classes.jar`, `caciocavallo`, `Turnip + Zink`, `MobileGlues` (`libmobileglues.so`) và `GL4ES`. Người dùng không cần tự tìm hay nhập gói `.zip` bên ngoài nữa — chỉ cần tải OpenJDK ARM64 1 chạm trong app là vào game!
* **Thực thi JVM trực tiếp trên `SurfaceView`:** Nối `ControlsOverlay` đa điểm chạm (giữ phím `W/A/S/D`, `ATK`, `USE`, `JUMP`, kéo xoay camera / chạm menu qua `CallbackBridge` `@CriticalNative`) trực tiếp xuống LWJGL3 + GLFW, kèm bảng log JVM trực tiếp và màn hình báo lỗi `ExitActivity`.
* **Sửa lỗi tải OpenJDK ARM64 (v1.0.3+):** Tải trực tiếp bản Android ARM64 chuẩn có `libjvm.so` (`jre8` / `jre17` / `jre21` từ `AngelAuraMC/angelauramc-openjdk-build`), hỗ trợ stream trực tiếp xuống đĩa + hiển thị tiến độ MB theo thời gian thực.

* **Avatar ứng dụng riêng (Adaptive Icon):** Biểu tượng khối lập phương Emerald kết hợp khung Rust/Cyan trên nền Obsidian tối.
* **Giao diện màn ngang hoàn chỉnh (`sensorLandscape`):** `NavigationRail` bên trái kèm bố cục 2 cột trên mọi màn hình.
* **1-Chạm Full Pack Mod & Shader:** Cài tự động Fabric Loader (`meta.fabricmc.net`) + bộ mod tối ưu (`Sodium`, `Lithium`, `FerriteCore`, `ImmediatelyFast`, `EntityCulling`, `Iris Shaders`, `ModMenu`, `Fabric API`) + Shader (*Complementary*, *BSL*, *Photon*) trực tiếp từ Modrinth.
* **Quản lý Instance đầy đủ:** Quản lý riêng từng tab **Mods** (`.jar` bật/tắt), **Shaders** (`shaderpacks/`) và **Resource Packs** (`resourcepacks/`).
* **Bộ nút bấm điều khiển nâng cấp:** D-Pad `WASD`, `Sprint (CTRL)`, `Sneak (SHIFT toggle)`, `Drop (Q)`, `Swap Hand (F)`, `ATK`, `USE`, `JUMP`, `INV (E)`, `CHAT (T)`, `F3`, `F5`, `TAB`, `MOUSE toggle`, `LOG overlay`, `Hotbar 1–9`, `Ẩn/Hiện HUD`.
* **Tải & Nhập OpenJDK ngay trong App (không cần Root):** Tải **OpenJDK 8 / 17 / 21 ARM64** có sẵn `libjvm.so` từ `AngelAuraMC/angelauramc-openjdk-build` (giải nén `.tar.xz` bằng lõi Rust `tar` + `lzma-rs`) hoặc nhập gói `.tar.xz`/`.zip` qua SAF.

## Kiến trúc dự án

```text
quang36laucherrust/
├── LICENSE                            # GNU General Public License v3.0
├── scripts/
│   └── fetch-pojav-runtime.sh         # Tải renderer, LWJGL3, Caciocavallo & MobileGlues đã ghim commit
├── rust/
│   ├── Cargo.toml                     # Cargo workspace
│   └── crates/
│       ├── launcher-core/             # Chip Detect, Mojang, Fabric, Modrinth, CurseForge, Auth, Runtime Pack, Instance
│       ├── launcher-ffi/              # Thư viện JNI (libquang36_launcher_core.so)
│       └── launcher-cli/              # CLI test trực tiếp trên Termux/PC (quang36-cli)
├── android/                           # Ứng dụng Android màn ngang + Native C/JNI Bridge (Android.mk / ndk-build)
└── .github/workflows/android-ci.yml   # CI tự động clippy, cargo test, ndk-build & build APK arm64-v8a
```

## Ghi nhận mã nguồn mở (Credits)

* **PojavLauncherTeam/PojavLauncher** (`GPL-3.0`): Cầu nối JVM/LWJGL3 (`libpojavexec.so`, `libexithook.so`, `liblinkerhook.so`, `libpojavexec_awt.so`), `caciocavallo`, `Turnip`, `OSMesa`, `GL4ES`.
* **MobileGlues / ZalithLauncher2** (`LGPL-2.1`): Renderer `libmobileglues.so` (GLES3/OpenGL 4.0) cho GPU Mali/Immortalis & Adreno 8xx.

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
