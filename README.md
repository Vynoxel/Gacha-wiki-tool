# Gacha-wiki-tool

Bản đồ tương tác Genshin Impact (Teyvat): vị trí thần đồng, rương, nguyên liệu, đặc sản, quặng, quái… (~90.000 điểm, tiếng Việt).

- Tìm kiếm không dấu (`than dong`, `ruong`, `hoa ngot`…), tích mục để hiện điểm trên bản đồ.
- Bấm vào điểm → **Đánh dấu đã nhặt**; tiến độ `đã nhặt/tổng` lưu trong trình duyệt (localStorage). Có nút ẩn điểm đã nhặt.

## Chạy

```
python3 server.py
```

Mở http://localhost:8000. Cần Python 3 (không cần cài gì thêm) và mạng Internet.

Dữ liệu điểm và ảnh bản đồ lấy trực tiếp từ API công khai của bản đồ tương tác HoYoLAB; `server.py` chỉ làm proxy vì API đó không cho trình duyệt gọi thẳng. Đây là tool fan làm, không liên quan HoYoverse.
