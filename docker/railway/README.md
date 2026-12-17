# Railway security

Run from the repository root to generate a separate certificate set once.

    sh docker/prepare-user-security.sh .local/railway-security
    chmod 600 .local/railway-security/*
    python3 docker/railway/export-secrets.py

Append .local/railway/user-service.env to the user service variables and
.local/railway/booking-service.env to the booking service variables using
Railway's Raw Editor. Preserve the existing database variables.
These local files contain secrets and are ignored by Git.

Name the user service user-service. Its certificate includes the internal
hostname user-service.railway.internal. For another hostname, issue a matching
certificate and update the booking service host.

The Docker entrypoint decodes base64 variables into owner-only temporary files
before starting Java. Without base64 variables, existing Compose file-based
configuration continues to apply. Base64 is transport encoding, not encryption.

Preserve the pepper and admin key across redeployments. Regenerating the pepper
makes existing credentials and sessions unverifiable. Redeploy both services
when replacing the CA.

The generated admin-key file contains the bootstrap API key for Swagger and
initial account setup. It is not a login password. No database URL or password
is stored by the export script.
