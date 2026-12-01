#!/usr/bin/env bash
# One-time setup of the EC2 host (Amazon Linux 2023). Run as root:
#   bash ec2-bootstrap.sh <aws-account-id> <region> <ebs-device>
#   e.g. bash ec2-bootstrap.sh 123456789012 ap-southeast-1 /dev/nvme1n1   (find the device with: lsblk)
# The EBS device is formatted only when it has no filesystem yet; existing data is kept.
set -euo pipefail

ACCOUNT_ID="${1:?usage: ec2-bootstrap.sh <aws-account-id> <region> <ebs-device>}"
REGION="${2:?usage: ec2-bootstrap.sh <aws-account-id> <region> <ebs-device>}"
DEVICE="${3:?usage: ec2-bootstrap.sh <aws-account-id> <region> <ebs-device>}"
STATE_DIR=/srv/foodrescue
REPO_URL=https://github.com/Phuc1232/Project-Food-Rescue.git
APP_UID=10001

[[ "$(id -u)" -eq 0 ]] || { echo "Run as root" >&2; exit 1; }
[[ "$ACCOUNT_ID" =~ ^[0-9]{12}$ ]] || { echo "Account id must be 12 digits" >&2; exit 1; }
[[ -b "$DEVICE" ]] || { echo "$DEVICE is not a block device (check lsblk)" >&2; exit 1; }
root_disk="$(lsblk -no PKNAME "$(findmnt -no SOURCE /)")"
[[ "$(basename "$DEVICE")" != "$root_disk" && "$(lsblk -no PKNAME "$DEVICE" 2>/dev/null)" != "$root_disk" ]] \
  || { echo "$DEVICE belongs to the root disk; pass the extra EBS volume" >&2; exit 1; }

dnf install -y docker git amazon-ecr-credential-helper
systemctl enable --now docker

if ! docker compose version >/dev/null 2>&1; then
  mkdir -p /usr/local/lib/docker/cli-plugins
  curl -fsSL -o /usr/local/lib/docker/cli-plugins/docker-compose \
    "https://github.com/docker/compose/releases/latest/download/docker-compose-linux-$(uname -m)"
  chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
fi

# Pull from ECR with the instance role; no docker login or stored credentials.
mkdir -p /root/.docker
cat > /root/.docker/config.json <<EOF
{ "credHelpers": { "$ACCOUNT_ID.dkr.ecr.$REGION.amazonaws.com": "ecr-login" } }
EOF

if ! blkid "$DEVICE" >/dev/null 2>&1; then mkfs.xfs "$DEVICE"; fi
mkdir -p "$STATE_DIR"
uuid="$(blkid -s UUID -o value "$DEVICE")"
grep -q "UUID=$uuid" /etc/fstab || echo "UUID=$uuid $STATE_DIR xfs defaults,nofail 0 2" >> /etc/fstab
mountpoint -q "$STATE_DIR" || mount "$STATE_DIR"

mkdir -p "$STATE_DIR"/{config,keys,data/files,data/payment-codes,caddy/data,caddy/config}
chown -R "$APP_UID:$APP_UID" "$STATE_DIR/data"
chown root:"$APP_UID" "$STATE_DIR/keys" && chmod 750 "$STATE_DIR/keys"
chmod 700 "$STATE_DIR/config"

# Deploy files come from the public repository at the exact commit being deployed.
[[ -d "$STATE_DIR/repo/.git" ]] || git clone --filter=blob:none --no-checkout "$REPO_URL" "$STATE_DIR/repo"

cat <<EOF
Bootstrap done. Next:
  1. $STATE_DIR/config/compose.env  <- deploy/compose.env.example (chmod 600)
  2. $STATE_DIR/config/app.env      <- deploy/env.prod.example + secrets.env from gen-keys.sh (chmod 600)
  3. $STATE_DIR/keys/jwt-private.pem, jwt-public.pem (chown root:$APP_UID, chmod 640)
  4. Run the GitHub workflow "backend" from master to build and deploy.
EOF
