# CleanCam Pro

Ứng dụng Android Camera tùy biến (Kotlin, Jetpack Compose, Camera2 API, OpenGL ES 3.0 / GLSL, 3D LUT `.cube` và TFLite Offline Bokeh), tối ưu riêng cho **Honor Magic 7 Pro** (Snapdragon 8 Elite, MagicOS 11, chưa root).

## Tính năng chính
- **Camera2 Hardware Probe:** Tự động dò toàn bộ camera vật lý (`0.5x`, `1x`, `3x`, `Front`), hỗ trợ khóa khẩu độ `f/1.4`, `NOISE_REDUCTION_MODE_FAST`, `EDGE_MODE_FAST`, OIS/EIS, xuất thông số phần cứng JSON.
- **WYSIWYG OpenGL ES 3.0 Color Pipeline:** Tone curve nâng shadow mượt giữ nguyên điểm đen, tinh chỉnh HSL kênh Đỏ/Cam (`0.92`) cho da người & sản phẩm trắng chuẩn màu, nạp `.cube` 3D LUT trực tiếp từ bộ nhớ.
- **4 Chế độ chuyên biệt:**
  - **Sản phẩm:** Chụp nhanh ZSL, tự nhả khóa nét chạm sau 2 giây, **WB/AE Lock** đồng bộ lô ảnh, xóa phông vật thể 100% offline bằng `u2netp.tflite` (nhúng sẵn trong `assets/`, giữ sắc nét cả bàn tay cầm máy).
  - **Chân dung:** Profile màu da sạch trong, thanh trượt kép **Sáng / Shadow**, xóa phông offline.
  - **Ảnh:** Chỉnh EV/Kelvin thủ công, giữ để khóa AE/AF, tùy chọn lưu thêm **RAW (DNG)**.
  - **Video:** Quay `1080p / 4K @ 30fps / 60fps` áp màu GLSL/LUT trực tiếp qua `EGLSurface` → `MediaCodec` + AAC 48kHz 192kbps, hỗ trợ **Pause/Resume**.

## Build APK
```bash
./gradlew assembleDebug
```
APK đầu ra: `app/build/outputs/apk/debug/app-debug.apk`
