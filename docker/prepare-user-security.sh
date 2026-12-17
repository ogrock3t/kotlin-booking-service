#!/bin/sh
set -eu

directory=${1:-.local/user-security}
if [ -d "$directory" ]; then
    for file in ca.pem server.pem server-key.pem booking.pem booking-key.pem health.pem health-key.pem pepper; do
        test -s "$directory/$file" || { printf '%s\n' "Missing security material: $directory/$file" >&2; exit 1; }
    done
    exit 0
fi

umask 077
mkdir -p "$(dirname "$directory")"
lock="$directory.lock"
mkdir "$lock" || { printf '%s\n' 'User security provisioning is already running' >&2; exit 1; }
temporary=$(mktemp -d "$(dirname "$directory")/.user-security.XXXXXX")
trap 'rm -rf "$temporary"; rmdir "$lock"' EXIT
mkdir "$temporary/output"
openssl req -x509 -newkey rsa:3072 -nodes -sha256 -days 3650 -subj '/CN=Booking local CA' \
    -keyout "$temporary/ca-key.pem" -out "$temporary/output/ca.pem" 2>"$temporary/openssl.log"

issue() {
    name=$1
    identity=$2
    usage=$3
    san=$4
    printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=%s\nsubjectAltName=%s\n' \
        "$usage" "$san" > "$temporary/extensions"
    openssl req -new -newkey rsa:2048 -nodes -subj "/CN=$identity" -keyout "$temporary/output/$name-key.pem" \
        -out "$temporary/request.pem" 2>>"$temporary/openssl.log"
    openssl x509 -req -in "$temporary/request.pem" -CA "$temporary/output/ca.pem" -CAkey "$temporary/ca-key.pem" \
        -CAserial "$temporary/serial" -CAcreateserial -days 365 -sha256 -extfile "$temporary/extensions" \
        -out "$temporary/output/$name.pem" 2>>"$temporary/openssl.log"
}

issue server user-service serverAuth 'DNS:user-service,DNS:user-service.railway.internal,DNS:localhost,IP:127.0.0.1'
issue booking booking-service clientAuth 'DNS:booking-service'
issue health user-health clientAuth 'DNS:user-health'
openssl rand -out "$temporary/output/pepper" 32
# Compose mounts individual files for the non-root container users.
chmod 644 "$temporary/output/"*
mv "$temporary/output" "$directory"
