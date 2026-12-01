# Deploy backend FoodRescue lên AWS (EC2 + RDS + ECR)

Luồng: GitHub Actions build và test, đẩy image arm64 lên **ECR**, rồi qua **SSM Run Command** bảo EC2 chạy
`deploy.sh`. Trên EC2 có **Caddy** lo HTTPS cho `api.<domain>`. Database là **RDS PostgreSQL**. File upload và sổ mã
thanh toán payOS nằm trên một **ổ EBS** riêng.

```
Android ──HTTPS──> api.<domain> (Elastic IP) ──> Caddy :443 ──> app :8080 ──> RDS (private)
                                                                   └──> /srv/foodrescue/data (EBS)
GitHub Actions ──OIDC──> ECR (push image) + SSM (deploy.sh <sha> trên EC2)
```

| File | Vai trò |
|---|---|
| `../Dockerfile` | Image chạy jar đã build sẵn, user không phải root (uid 10001) |
| `docker-compose.prod.yml` | `app` + `caddy` trên EC2 |
| `Caddyfile` | HTTPS, chặn `/actuator` (trừ health), trang `/payment/return` và `/payment/cancel` |
| `deploy.sh` | Pull, chạy, đợi readiness, tự rollback về tag trước nếu lỗi |
| `ec2-bootstrap.sh` | Cài máy EC2 một lần: Docker, compose, ECR helper, mount EBS, thư mục, clone repo |
| `gen-keys.sh` | Sinh khóa prod mới (chạy trên máy bạn) |
| `compose.env.example`, `env.prod.example` | Mẫu cấu hình trên server |
| `aws/*.json` | Policy cho ECR lifecycle và role của GitHub |
| `/.github/workflows/backend.yml` | CI/CD |

Trong các file mẫu, thay `ACCOUNT_ID` bằng AWS account id (12 chữ số) và `api.example.com` bằng domain thật.
Region mặc định là `ap-southeast-1`.

## 1. Chuẩn bị (một lần)

1. **Khóa prod:** `bash deploy/gen-keys.sh ~/foodrescue-prod-keys`, chạy trong thư mục `CODE/backend`.
   Backup thư mục này offline. Mất khóa thì dữ liệu mã hóa không đọc lại được.
2. **payOS:** tạo kênh thanh toán riêng cho prod, lấy 3 khóa.
3. **SMTP:** ví dụ Gmail app password (cổng 587, STARTTLS).
4. **AWS:** bật MFA cho root, đặt Budget alert, cài `aws` CLI và chạy `aws configure` trên máy bạn.

## 2. Tạo tài nguyên AWS

1. **Security Group**
   - `sg-ec2`: mở 80 và 443 cho `0.0.0.0/0`. Không cần mở 22 vì dùng SSM Session Manager.
   - `sg-rds`: mở 5432 chỉ cho `sg-ec2`.
2. **RDS:** PostgreSQL 16, db.t4g.micro, 20 GB gp3, Public access = **No**, gắn `sg-rds`, backup 7 ngày, bật
   deletion protection.
3. **ECR:**
   ```bash
   aws ecr create-repository --repository-name foodrescue-backend \
     --image-tag-mutability IMMUTABLE --image-scanning-configuration scanOnPush=true
   aws ecr put-lifecycle-policy --repository-name foodrescue-backend \
     --lifecycle-policy-text file://deploy/aws/ecr-lifecycle-policy.json
   ```
4. **OIDC cho GitHub:** IAM → Identity providers → Add → OpenID Connect, URL
   `https://token.actions.githubusercontent.com`, audience `sts.amazonaws.com`.
5. **Role `foodrescue-github-deploy`:** trust policy `aws/github-oidc-trust-policy.json`, inline policy
   `aws/github-deploy-policy.json`. Ghi ARN của role vào `AWS_ROLE_ARN` trong `.github/workflows/backend.yml`.
6. **Role cho EC2 `foodrescue-ec2`:** managed policy `AmazonSSMManagedInstanceCore` và
   `AmazonEC2ContainerRegistryReadOnly`.
7. **EC2:** t4g.small, Amazon Linux 2023 arm64, gắn `sg-ec2` và role `foodrescue-ec2`, **tag `Name=foodrescue-prod`**.
   Thêm một ổ EBS gp3 khoảng 10 GB. Cấp **Elastic IP** và gắn vào instance. Bật snapshot EBS hằng ngày (Data Lifecycle
   Manager).

## 3. Cài EC2 (một lần, qua Session Manager)

```bash
sudo -i
lsblk                                   # tìm ổ EBS thêm, thường là /dev/nvme1n1
curl -fsSLO https://raw.githubusercontent.com/Phuc1232/Project-Food-Rescue/master/CODE/backend/deploy/ec2-bootstrap.sh
bash ec2-bootstrap.sh <ACCOUNT_ID> ap-southeast-1 /dev/nvme1n1
```

Tạo user và database cho app trên RDS (đăng nhập bằng user master):

```bash
docker run --rm -it postgres:16-alpine psql "host=<RDS_ENDPOINT> user=postgres dbname=postgres sslmode=require"
-- CREATE ROLE foodrescue LOGIN PASSWORD '<DB_PASSWORD từ secrets.env>';
-- CREATE DATABASE foodrescue_db OWNER foodrescue;
```

Đặt cấu hình (chép nội dung từ máy bạn):

- `/srv/foodrescue/config/compose.env`: lấy từ `compose.env.example`.
- `/srv/foodrescue/config/app.env`: lấy từ `env.prod.example` cộng với `secrets.env`.
- `/srv/foodrescue/keys/jwt-private.pem` và `jwt-public.pem`.

```bash
chmod 600 /srv/foodrescue/config/*.env
chown root:10001 /srv/foodrescue/keys/*.pem && chmod 640 /srv/foodrescue/keys/*.pem
```

## 4. DNS (Cloudflare)

Tạo bản ghi `A api` trỏ về Elastic IP, để **DNS only (mây xám)**. Đợi `dig +short api.<domain>` trả về đúng IP rồi
mới deploy, vì Caddy cần DNS đúng và cổng 80 mở thì mới xin được chứng chỉ.

## 5. Deploy

- **Lần đầu:** GitHub → Actions → `backend` → Run workflow (nhánh `master`). Xem log của job `deploy`.
- **Các lần sau:** `git tag backend-v1.0.1 && git push origin backend-v1.0.1`.
- **Kiểm tra:** `curl https://api.<domain>/actuator/health/readiness` phải trả `{"status":"UP"}`.
- **Rollback tay:** `deploy.sh` tự rollback khi health check lỗi. Muốn quay về bản cũ thì chạy lại workflow trên
  commit cũ, hoặc trên EC2 chạy `bash /srv/foodrescue/repo/CODE/backend/deploy/deploy.sh <sha-cũ>`.
- **Lưu ý về migration:** Flyway không lùi lại được. Rollback chỉ an toàn khi migration mới chỉ thêm (bảng hoặc
  cột mới).
- **Thời gian gián đoạn:** mỗi lần deploy khởi động lại app, gián đoạn khoảng 30–60 giây. Không chạy 2 instance:
  job nền và `PaymentCodeRegistry` được thiết kế cho một máy.

## 6. Chuyển payOS sang server

1. Trong `app.env`: `PAYOS_RETURN_URL=https://api.<domain>/payment/return`, `PAYOS_CANCEL_URL=.../payment/cancel`.
   Sau đó chạy lại `deploy.sh <tag hiện tại>` (xem `/srv/foodrescue/config/current-tag`).
2. Vào my.payos.vn, mở kênh prod, đặt Webhook URL = `https://api.<domain>/api/v1/payments/webhooks/payos`. payOS gửi
   một request thử, app phải trả 200.
3. Tắt Cloudflare Tunnel trên laptop. Thanh toán thật một khoản nhỏ để kiểm tra.

## Ai deploy được

Ai có quyền push vào `master` hoặc push tag `backend-v*` đều deploy được, và sửa được workflow để chạy lệnh trên
EC2. Đây là cái giá của CD không dùng secret. Nếu cần chặt hơn, chủ repo bật tag protection cho `backend-v*`.
