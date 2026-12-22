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

APK ra ở `android/build/outputs/apk/debug/`.

**Gói offline (~100–300 MB, không lưu trong git):** `python3 tools/build_offline.py` tải toàn bộ ô bản đồ (mọi mức zoom, 7 bản đồ), dữ liệu điểm, ảnh biểu tượng và tranh nhân vật (cần `pip install pillow`) vào `android/offline-assets/`, rồi build lại. Có gói này thì app xem bản đồ và ảnh không cần mạng; dữ liệu điểm vẫn ưu tiên lấy mới từ mạng, mất mạng thì dùng bản trong gói. Build không có gói thì app vẫn chạy, chỉ cần mạng.

**Gợi ý build từng nhân vật** (thánh di vật, chỉ số chính/phụ, vũ khí, thiên phú): `cd tools && npm run builds` chụp lại dữ liệu từ API công khai của genshin-builds.com vào `tools/builds.json`, rồi `npm run wiki`. App Android thuần (không WebView, không thư viện ngoài): bản đồ tự vẽ trong `MapView.java`, dữ liệu đọc trong `MapData.java`. Kéo để di chuyển, chụm 2 ngón hoặc chạm đúp để zoom, chạm thanh tiêu đề của bảng dưới để ẩn/hiện danh mục.

App có 5 tab (Vũ khí và Thánh di vật nằm chung trong Kho đồ):
- **Bản đồ**: 7 bản đồ (Teyvat, Enkanomiya, Vực Đá Sâu, Biển Kỷ Nguyên Cũ, Núi Thánh Viễn Cổ, Thần Điện Không Gian, Sương Nguyệt).
- **Nhân vật / Vũ khí**: chỉ số, thiên phú, cung mệnh, tổng nguyên liệu đột phá và thiên phú; xem được offline. Dữ liệu lấy từ gói [genshin-db](https://www.npmjs.com/package/genshin-db), cập nhật bằng `cd tools && npm install && npm run wiki`, rồi build lại.
- **Di vật**: 65 bộ thánh di vật, hiệu ứng 2/4 món và tên từng món. Tab Nhân vật/Vũ khí có nút lọc theo nguyên tố/loại vũ khí.
- **Đội hình**: các đội meta (nguồn và phiên bản ghi trong `tools/meta_teams.json`). Nhập UID để đọc các nhân vật đang trưng bày trong hồ sơ (qua [Enka.Network](https://enka.network)), app xếp hạng đội ráp được, gợi ý thay người cùng nguyên tố. Cập nhật meta: sửa `tools/meta_teams.json` rồi `npm run wiki`. Kiểm tra: `cd android && ./gradlew testDebugUnitTest`.
- **Cẩm nang**: nên chọn nhân vật nào, đội hình, cơ chế gacha cho người mới (`android/src/main/assets/guide.txt`).

**Bản đồ nổi trên game:** tab Bản đồ → *Nổi lên game* (`FloatService.java`). Lần đầu cần bật quyền "Hiển thị trên ứng dụng khác". Nút ◎ hiện vị trí nhân vật: app xin quyền đọc màn hình, so minimap với bản đồ Teyvat (`Locator.java`, kiểm tra trên ảnh game thật trong `LocatorTest`). Ảnh chỉ nằm trong bộ nhớ, không lưu, không gửi đi. Cần để minimap cố định hướng bắc; không dùng được trong hang, dưới nước, trong nhà.

**Tài khoản:** nhập UID ở tab Đội hình, đọc qua Enka.Network (công khai, không cần đăng nhập). Hoặc **Đăng nhập HoYoLAB** (`LoginActivity`, `Hoyolab.java`): mở đúng trang HoYoLAB, app dùng phiên đăng nhập để đọc toàn bộ nhân vật, nhựa, ủy thác. API không chính thức, chỉ dùng cá nhân; phiên chỉ nằm trong máy, không sao lưu, chỉ gửi tới hoyolab.com.

**Tên app:** sửa `android/app_name.txt` rồi build lại (tên dưới biểu tượng ở màn hình chính). Tên hiện ở đầu app đổi được ngay trong app: tab Cẩm nang, nút góc trên phải.

**Ảnh giao diện (không cần máy ảo):** `cd android && ./gradlew recordPaparazziDebug`, ảnh ra ở `android/src/test/snapshots/images/`.

## Chạy trên máy tính

```
python3 server.py
```

Mở http://localhost:8000. Cần Python 3 (không cần cài gì thêm) và mạng Internet.

Dữ liệu điểm và ảnh bản đồ lấy trực tiếp từ API công khai của bản đồ tương tác HoYoLAB; `server.py` chỉ làm proxy vì API đó không cho trình duyệt gọi thẳng. Đây là tool fan làm, không liên quan HoYoverse.
