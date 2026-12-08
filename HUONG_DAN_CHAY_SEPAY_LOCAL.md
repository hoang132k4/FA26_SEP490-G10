# Hướng dẫn chạy SePay Sandbox trên local

## 1. Cấu hình local

Mở PowerShell tại thư mục dự án:

```powershell
Set-Location 'C:\Users\tripl\Downloads\JEPS\FA26_SEP490-G10'
notepad .env.local
```

Trong `.env.local`, đặt các giá trị riêng cho local:

```properties
LOCAL_BANK_ACCOUNT_NUMBER=<so-tai-khoan-nhan-tien-6-den-20-so>
LOCAL_SEPAY_WEBHOOK_SECRET=<Shared-Secret-cua-SePay-Sandbox>
```

Thay các phần trong dấu `<...>` bằng giá trị của bạn và bỏ dấu ngoặc. Không dùng secret production cho Sandbox; không gửi các giá trị này qua chat và không commit `.env.local`.

Profile `local` được bảo vệ để chỉ chạy với PostgreSQL cục bộ tên `jeps_test`, SMTP giả lập và thư mục upload cô lập. Không cấu hình URL Supabase trong profile này; guard sẽ chặn trước khi ứng dụng kết nối. Nếu cần chạy ứng dụng với dữ liệu Supabase, dùng profile `supabase` ở mục 2.

Profile `local` đã tắt Hibernate tự động cập nhật schema và bỏ qua việc tạo thông báo mẫu lúc khởi động. Dù vậy, webhook Sandbox vẫn ghi dữ liệu vào database đang cấu hình; chỉ dùng database test đã cô lập.

Không lưu giá trị thật của database hoặc secret trong `application.yml`; giữ chúng trong `.env.local`, vốn đã được Git bỏ qua.

## 2. Chạy ứng dụng với Supabase

Nếu ứng dụng dùng dữ liệu Supabase, không bật profile `local`: profile này chỉ chấp nhận database kiểm thử `jeps_test` trên localhost. Trong PowerShell tại thư mục có `pom.xml`, đặt cấu hình thanh toán thật của môi trường đang dùng:

```powershell
$env:SPRING_PROFILES_ACTIVE = 'supabase'
$env:PAYMENT_BANK_ACCOUNT_NUMBER = '<so-tai-khoan-nhan-tien>'
$env:PAYMENT_SEPAY_WEBHOOK_SECRET = '<webhook-secret-cua-moi-truong>'
mvn '-Dmaven.test.skip=true' spring-boot:run
```

Không dùng secret Sandbox với webhook production. Profile `supabase` kết nối tới Supabase; chỉ thử webhook Sandbox trên database test/đã cô lập. Giữ terminal mở và chỉ truy cập trang web sau khi log hiện `Started JepsApplication`:

```text
http://localhost:8081
```

## 3. Chạy SePay CLI

Mở terminal PowerShell thứ hai và chạy:

```powershell
Set-Location 'C:\Users\tripl\Downloads\JEPS\FA26_SEP490-G10'
sepay webhook listen --forward http://localhost:8081/api/webhooks/sepay --print
```

Endpoint đúng là `/api/webhooks/sepay` (có chữ `s`). CLI phải được đăng nhập/cấu hình để nghe webhook SePay Sandbox.

## 4. Kiểm tra và xử lý lỗi thường gặp

- Trang checkout báo thiếu `BANK_ACCOUNT_NUMBER` hoặc `SEPAY_WEBHOOK_SECRET`: khi chạy profile `supabase`, kiểm tra `PAYMENT_BANK_ACCOUNT_NUMBER` và `PAYMENT_SEPAY_WEBHOOK_SECRET`; khi chạy profile `local`, kiểm tra hai dòng `LOCAL_*` trong `.env.local`. Khởi động lại app sau khi đổi cấu hình.
- `ERR_CONNECTION_REFUSED`: app chưa lắng nghe cổng 8081; xem lỗi trong terminal Maven và đảm bảo có log `Started JepsApplication`.
- `NoClassDefFoundError: org/springframework/boot/SpringApplication`: không chạy `debugjava -cp target\classes`; lệnh đó thiếu các thư viện Maven. Dùng `mvn spring-boot:run` ở thư mục có `pom.xml`.
- Webhook trả `401`: kiểm tra đúng Shared Secret Sandbox, timestamp và chữ ký do SePay CLI gửi.

Dừng app và CLI bằng `Ctrl+C` trong terminal tương ứng.

> Nếu mật khẩu database hoặc secret đã từng được lưu trong file được Git theo dõi hoặc chia sẻ qua chat, hãy đổi secret đó và cập nhật lại Railway cùng `.env.local`. Không commit secret mới.
