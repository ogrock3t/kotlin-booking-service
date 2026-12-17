#!/bin/sh
set -eu

# Compose continues to supply files directly. Railway supplies base64 variables.
if [ -n "${USER_TLS_CA_BASE64:-}" ]; then
    umask 077
    material=$(mktemp -d /tmp/booking-security.XXXXXX)
    decode() {
        test -n "$2" || { printf '%s\n' "Missing required secret: $1" >&2; exit 1; }
        printf '%s' "$2" | base64 -d > "$material/$3"
        test -s "$material/$3"
    }
    decode USER_TLS_CA_BASE64 "$USER_TLS_CA_BASE64" ca.pem
    export USER_TLS_CA_FILE="$material/ca.pem"
    case "${BOOKING_SERVICE_KIND:-}" in
        users)
            decode USER_TLS_CERT_BASE64 "${USER_TLS_CERT_BASE64:-}" server.pem
            decode USER_TLS_KEY_BASE64 "${USER_TLS_KEY_BASE64:-}" server-key.pem
            decode USER_KEY_PEPPER_BASE64 "${USER_KEY_PEPPER_BASE64:-}" pepper
            test "$(wc -c < "$material/pepper" | tr -d ' ')" = 32 || {
                printf '%s\n' 'Pepper must contain exactly 32 bytes' >&2
                exit 1
            }
            export USER_TLS_CERT_FILE="$material/server.pem"
            export USER_TLS_KEY_FILE="$material/server-key.pem"
            export USER_KEY_PEPPER_FILE="$material/pepper"
            ;;
        booking)
            decode USER_CLIENT_TLS_CERT_BASE64 "${USER_CLIENT_TLS_CERT_BASE64:-}" booking.pem
            decode USER_CLIENT_TLS_KEY_BASE64 "${USER_CLIENT_TLS_KEY_BASE64:-}" booking-key.pem
            export USER_CLIENT_TLS_CERT_FILE="$material/booking.pem"
            export USER_CLIENT_TLS_KEY_FILE="$material/booking-key.pem"
            ;;
        *) printf '%s\n' 'Unknown BOOKING_SERVICE_KIND' >&2; exit 1 ;;
    esac
    unset USER_TLS_CA_BASE64 USER_TLS_CERT_BASE64 USER_TLS_KEY_BASE64 USER_KEY_PEPPER_BASE64
    unset USER_CLIENT_TLS_CERT_BASE64 USER_CLIENT_TLS_KEY_BASE64
fi
exec "$@"
