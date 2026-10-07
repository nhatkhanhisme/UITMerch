# Hướng dẫn môi trường UITMerch

| Môi trường | Mục đích | Cơ sở dữ liệu | Tích hợp |
|---|---|---|---|
| `local` | Backend debug bằng IntelliJ/Maven | H2 trong RAM, mất dữ liệu khi tắt | Mail ghi log; AI/storage giả lập |
| `docker` | FE development và integration tại máy | PostgreSQL + pgvector, volume bền vững | SMTP qua Mailpit; AI/storage giả lập |
| `production` | Triển khai thật | PostgreSQL do bên vận hành cung cấp | SMTP, Supabase Storage thật; Gemini tùy chọn |

`test` chỉ thuộc hạ tầng kiểm thử, không phải môi trường để FE kết nối.
Không còn profile `default`, `dev`, `staging` hoặc alias `prod`. Không chọn profile sẽ báo lỗi kèm hướng dẫn.

## Backend developer

Cần Java 21. Chạy từ thư mục `backend`:

```bash
cp .env.example .env.local # chỉ khi chưa có file; không ghi đè cấu hình riêng
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

IntelliJ: main class `BackendApplication`, active profile `local`, working directory `backend`.
`.env.local` là tùy chọn, được Git ignore. Thứ tự ưu tiên: tham số CLI > biến process > file local > YAML; datasource H2 luôn được cưỡng chế cô lập. H2 luôn được cô lập khỏi biến PostgreSQL xuất sẵn trong terminal; Flyway không chạy trên H2.
Có thể bật `APP_DEV_SEED_DATA=true` và `APP_DEV_OTP_ENDPOINT=true` trong file này để dùng dữ liệu mẫu và endpoint OTP riêng cho phát triển. Mặc định hai chức năng đều tắt.

## Frontend developer

Chỉ cần Docker Compose v2 có hỗ trợ `include`, Node và npm; không cần Java, PostgreSQL, Redis hay tài khoản SMTP.
Tại root repository:

```bash
docker compose up -d --build
# Các lần sau: docker compose up -d
docker compose ps
cd frontend
npm ci
cp .env.example .env.local # chỉ khi chưa có file
npm run dev
```

Cũng có thể chạy Compose từ `backend/`. API: `http://localhost:8080/api/v1/public/events`.
Swagger: `http://localhost:8080/swagger-ui.html`. Mailpit: `http://localhost:8025` để đọc OTP/email thật gửi trong môi trường Docker.
Compose chờ PostgreSQL và Mailpit healthy trước khi khởi động backend; Flyway tự tạo/migrate schema.
Backend khởi tạo bean ngay để lỗi cấu hình xuất hiện trước khi healthy.

FE khuyến nghị dùng Vite proxy, giữ cấu hình đã sửa lỗi CORS:

```dotenv
VITE_API_BASE_URL=
API_PROXY_TARGET=http://localhost:8080
```

FE gửi `/api/...` đến Vite, Vite chuyển đến backend 8080. FE không chọn Spring profile.
Có thể dùng `VITE_API_BASE_URL=http://localhost:8080` để gọi trực tiếp; CORS cho phép `http://localhost:5173`, cookie development không yêu cầu HTTPS. Restart Vite khi đổi env.

```bash
docker compose logs -f backend
docker compose down # giữ database volume
# Chỉ khi muốn xóa toàn bộ dữ liệu development:
docker compose down -v
```

Compose không đọc `.env.docker` hay secrets cũ. Cấu hình development an toàn nằm trong Compose và `application-docker.yaml`.
Không có Redis vì ứng dụng hiện dùng Caffeine và PostgreSQL cho rate limit/job queue; thêm Redis không đem lại chức năng nào.
AI giả lập và storage chỉ trả placeholder URL như trước: môi trường này không chứng minh chất lượng Gemini hay upload file thật.
Frontend upload trực tiếp Supabase vẫn cần cấu hình public URL/anon key nếu muốn kiểm thử tích hợp đó. Không cần để khởi động và duyệt API.

## Kiểm thử tự động và kiểm tra trước deploy

Tại `backend/`:

```bash
./mvnw test
./scripts/test-postgres.sh
./mvnw package -DskipTests
```

Maven test dùng `src/test/resources/application.properties` và `application-test.yaml`, tắt dotenv.
Test H2 chọn `local` để kiểm chứng cấu hình H2; test PostgreSQL chọn `test` và nhận database tạm qua `UITMERCH_TEST_DATABASE_URL`.
Lệnh Maven thường bỏ qua test cần PostgreSQL nếu chưa có database harness, giống cơ chế sẵn có.
Script PostgreSQL tạo container pgvector riêng ở cổng ngẫu nhiên, chạy toàn bộ suite và xóa container khi kết thúc; không dùng database Compose hay production.
Các test startup lần lượt kiểm tra các profile runtime bằng fixture riêng, không đọc secrets của developer.

Trước deploy: chạy cả hai lệnh test, thử auth/OTP/checkout/flow FE trên `docker`, rồi build. Chưa có staging.
Các tích hợp thật (AI, storage, email production) cần một đợt kiểm tra riêng với credentials phù hợp; mock Docker không xác nhận chúng.

## Production

Dùng cùng Dockerfile hoặc JAR nhưng **không dùng Compose development để deploy**.
Thiết lập runtime/secret manager:

```text
SPRING_PROFILES_ACTIVE=production
APP_ENVIRONMENT=production
SPRING_DATASOURCE_URL=jdbc:postgresql://HOST:5432/DATABASE?sslmode=require
SPRING_DATASOURCE_USERNAME=...
SPRING_DATASOURCE_PASSWORD=...
APP_JWT_SECRET=... (ít nhất 32 bytes, private)
APP_CORS_ALLOWED_ORIGINS=https://frontend.example.com
MAIL_USERNAME=...
MAIL_PASSWORD=...
SUPABASE_STORAGE_ENDPOINT=...
SUPABASE_STORAGE_REGION=...
SUPABASE_STORAGE_S3_ACCESS_KEY_ID=...
SUPABASE_STORAGE_S3_SECRET_KEY=...
SUPABASE_PROJECT_URL=...
```

```bash
java -jar target/backend-0.0.1-SNAPSHOT.jar --spring.profiles.active=production
```

Production không tải bất kỳ `.env` nào, không có credential PostgreSQL mặc định.
Giữ nguyên guard: Secure cookies, HTTPS CORS cụ thể, shared rate limit, checkout expiration, cấm H2 console/mock mail/seed/OTP development và schema update/create.
JWT dùng `openssl rand -base64 48`. SMTP mặc định Gmail TLS; có thể dùng biến `SPRING_MAIL_*` để cấu hình nhà cung cấp khác.
PostgreSQL cần pgvector vì migration dùng extension `vector`.
Gemini key tùy chọn lúc boot; cần `GEMINI_API_KEY` hoặc `GEMINI_API_KEYS` để visual search thật hoạt động. Có thể chọn model bằng `GEMINI_VISION_MODEL`.

Bản build FE dùng `/api` cùng origin; cấu hình reverse proxy/Vercel rewrite đến backend production. `VITE_API_BASE_URL` chỉ được API client dùng lúc Vite dev.

## Chuyển từ cấu hình cũ

`dev` chuyển thành `local`; tích hợp PostgreSQL tại máy chuyển sang `docker`. Không dùng `default` hay `staging` nữa.
Các template `.env.default.example`, `.env.dev.example`, `.env.staging.example`, `.env.test.example`, `.env.docker.example`, `.env.production.example` được thay bằng `.env.example`.
Các file env runtime cũ đã được xóa theo yêu cầu dọn dẹp. Chỉ giữ `backend/.env.local`, `frontend/.env.local` và một `.env.example` cho mỗi ứng dụng. Cấu hình FE trước đây trong `.env` đã được gộp vào `.env.local`, giữ ưu tiên giá trị local. Script `scripts/upload-org-logos.mjs` nhận biến `SUPABASE_*` từ process environment; không tự đọc file env.
Tên các lớp `Dev*` và thuộc tính `app.dev.*` được giữ để tránh refactor không liên quan; chúng không có nghĩa là còn profile `dev`.

Kết quả build/test và danh sách thay đổi: [ENVIRONMENT_REFACTOR_VERIFICATION.md](ENVIRONMENT_REFACTOR_VERIFICATION.md).
