#!/usr/bin/env bash
# Generates fresh production secrets into a NEW directory outside any git repository.
# Never reuse the keys from .env.example: they are public.
# Usage: bash deploy/gen-keys.sh ~/foodrescue-prod-keys
set -euo pipefail

OUT="${1:?usage: gen-keys.sh <new output directory outside the repo>}"
[[ ! -e "$OUT" ]] || { echo "$OUT already exists; refusing to overwrite keys" >&2; exit 1; }
PARENT="$(dirname "$OUT")"
[[ -d "$PARENT" ]] || { echo "Parent directory $PARENT does not exist" >&2; exit 1; }
if git -C "$PARENT" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "$OUT is inside a git repository; choose a directory outside it" >&2
  exit 1
fi

umask 077
mkdir -p "$OUT"
b64() { openssl rand -base64 "$1" | tr -d '\n'; }

# PKCS#8 private key + X.509 public key, the formats JwtConfiguration reads.
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$OUT/jwt-private.pem" 2>/dev/null
openssl pkey -in "$OUT/jwt-private.pem" -pubout -out "$OUT/jwt-public.pem"

cat > "$OUT/secrets.env" <<EOF
# Copy these lines into /srv/foodrescue/config/app.env. DB_PASSWORD is also the password for the RDS app user.
JWT_KEY_ID=prod-$(date +%Y-%m)
RATE_LIMIT_KEY_SECRET=$(b64 48)
PICKUP_CODE_ACTIVE_KEY_ID=v1
PICKUP_CODE_KEYS=v1:$(b64 32)
PAYOUT_ACCOUNT_ACTIVE_KEY_ID=v1
PAYOUT_ACCOUNT_KEYS=v1:$(b64 32)
DB_PASSWORD=$(openssl rand -hex 24)
EOF

echo "Wrote $OUT/{jwt-private.pem,jwt-public.pem,secrets.env}."
echo "Back this directory up offline: without these keys, encrypted data in the database cannot be read."
