# Gacha-wiki-tool

Bản đồ tương tác Genshin Impact (Teyvat): vị trí thần đồng, rương, nguyên liệu, đặc sản, quặng, quái… (~90.000 điểm, tiếng Việt).

- Tìm kiếm không dấu (`than dong`, `ruong`, `hoa ngot`…), tích mục để hiện điểm trên bản đồ.
- Bấm vào điểm → **Đánh dấu đã nhặt**; tiến độ `đã nhặt/tổng` lưu trong trình duyệt (localStorage). Có nút ẩn điểm đã nhặt.

## App Android (APK)

Cài file `TeyvatMap.apk` (bật "Cho phép cài từ nguồn không xác định"). App cần Internet, Android 8.0 trở lên.

Tự build: cần JDK 17+ và Android SDK (đặt `ANDROID_HOME` hoặc `android/local.properties`), rồi:

```
cd android && ./gradlew assembleDebug
```

APK ra ở `android/build/outputs/apk/debug/`. App Android thuần (không WebView, không thư viện ngoài): bản đồ tự vẽ trong `MapView.java`, dữ liệu đọc trong `MapData.java`. Kéo để di chuyển, chụm 2 ngón hoặc chạm đúp để zoom, nút ☰ để ẩn/hiện danh mục.

## Chạy trên máy tính

```
python3 server.py
```

Mở http://localhost:8000. Cần Python 3 (không cần cài gì thêm) và mạng Internet.

Dữ liệu điểm và ảnh bản đồ lấy trực tiếp từ API công khai của bản đồ tương tác HoYoLAB; `server.py` chỉ làm proxy vì API đó không cho trình duyệt gọi thẳng. Đây là tool fan làm, không liên quan HoYoverse.
