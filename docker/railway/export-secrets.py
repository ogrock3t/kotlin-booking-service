#!/usr/bin/env python3
"""Write Railway Raw Editor files locally. Never print secret values."""
import base64
import os
from pathlib import Path
import secrets

root = Path(__file__).resolve().parents[2]
source = root / ".local/railway-security"
dest = root / ".local/railway"
dest.mkdir(parents=True, exist_ok=True)
os.chmod(dest, 0o700)

def encoded(filename):
    return base64.b64encode((source / filename).read_bytes()).decode("ascii")

admin = dest / "admin-key"
if not admin.exists():
    admin.touch(mode=0o600)
    admin.write_text(secrets.token_hex(32))
os.chmod(admin, 0o600)

def write(name, values):
    path = dest / name
    path.touch(mode=0o600)
    os.chmod(path, 0o600)
    path.write_text("".join(f"{key}={value}\n" for key, value in values.items()))
    print(f"Created {path.relative_to(root)} (secret values hidden)")

write("user-service.env", {
    "USER_TLS_CA_BASE64": encoded("ca.pem"),
    "USER_TLS_CERT_BASE64": encoded("server.pem"),
    "USER_TLS_KEY_BASE64": encoded("server-key.pem"),
    "USER_KEY_PEPPER_BASE64": encoded("pepper"),
    "USER_ADMIN_API_KEY": admin.read_text().strip(),
    "USER_ADMIN_NAME": "Администратор",
    "USER_ADMIN_EMAIL": "admin@booking.local",
})
write("booking-service.env", {
    "USER_TLS_CA_BASE64": encoded("ca.pem"),
    "USER_CLIENT_TLS_CERT_BASE64": encoded("booking.pem"),
    "USER_CLIENT_TLS_KEY_BASE64": encoded("booking-key.pem"),
    "USER_SERVICE_HOST": "user-service.railway.internal",
    "USER_GRPC_PORT": "9091",
    "USER_RPC_TIMEOUT_MS": "8000",
})
