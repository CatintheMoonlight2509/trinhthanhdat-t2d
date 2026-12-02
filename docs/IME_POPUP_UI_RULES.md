# CMkey Android IME Popup UI Rules

Áp dụng cho mọi popup hiển thị trực tiếp từ `InputMethodService`, đặc biệt Popup Free Trial và Popup Premium hết hạn.

## Quy tắc bắt buộc

1. **Hình chữ nhật nằm ngang**
   - Rộng 94% màn hình, tối đa 400dp.
   - `wrap_content`, padding ngang 20dp, padding dọc 14–16dp.
   - Card nền tím CMkey `#7C3AED`, chữ trắng, bo góc 20dp.
   - Root ngoài cùng trong suốt; card tím bên trong dùng drawable shape và `clipToOutline="true"`.

2. **Chỉ dùng View Android gốc trong IME Dialog**
   - Không dùng `MaterialCardView`, `MaterialButton`, `Theme.Material3.*` hoặc `?attr/color...`.
   - Inflate bằng context của dialog.
   - Kiểm tra kiểu của mọi `findViewById` khớp tuyệt đối với XML.

3. **Không có góc đen/xám**
   - Theme kế thừa `@android:style/Theme.Dialog`.
   - Window background trong suốt, không frame/content overlay/elevation.
   - DecorView trong suốt, padding bằng 0.
   - `WindowManager.LayoutParams.format = PixelFormat.TRANSLUCENT`.

4. **Không làm tụt bàn phím**
   - Dialog dùng window token của keyboard.
   - Dùng `TYPE_APPLICATION_ATTACHED_DIALOG` và `FLAG_ALT_FOCUSABLE_IM`.
   - Rộng 94%, tối đa 400dp, neo phía trên keyboard.
   - Đóng popup khi `onWindowHidden()` và `onDestroy()`.

5. **Nút đóng luôn nhận chạm**
   - Kích thước 40dp × 40dp.
   - Đặt cuối cùng trong `FrameLayout`.
   - `bringToFront()`, `clickable`, `focusable`, elevation 8dp.

## Quy tắc màu và nút

- Card: `#7C3AED`, viền trắng mờ.
- Chữ chính: `#FFFFFF`.
- Chữ mô tả: `#F5F3FF`.
- Nút chính: nền trắng, chữ tím đậm `#6D28D9`, bo góc 12dp.
- Nút phụ: nền trắng mờ `#26FFFFFF`, viền `#66FFFFFF`, chữ trắng, bo góc 12dp.
- Hai nút ngang: chia đều bằng weight 1, cao 48dp, không có icon Play thừa.

## Áp dụng trong mã hiện tại

Popup được dựng trong `LatinIME.java` bằng attached `AlertDialog`. `showPremiumAttachedDialog()` là điểm inflate và bind; `showPremiumOptionDialog()` chịu trách nhiệm cấu hình window IME. `PremiumUnlockActivity` chỉ làm bridge headless cho quảng cáo, Billing và Restore, không vẽ popup.
