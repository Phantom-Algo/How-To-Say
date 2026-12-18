#!/bin/sh
# Generate both local configurations together, never overwrite user edits.
set -eu
cd "$(dirname "$0")"
umask 077
set -C
for file in springboot_common/.env fastapi_agents/.env; do
    if [ -e "$file" ]; then
        echo "Existing $file, no changes. See backend/README.md." >&2
        exit 1
    fi
done
jwt=$(openssl rand -base64 32)
reuse=$(openssl rand -base64 32)
token=$(openssl rand -hex 32)
while IFS= read -r line; do
    case "$line" in
        JWT_SECRET=) printf 'JWT_SECRET=%s\n' "$jwt" ;;
        ANSWER_REUSE_KEY=) printf 'ANSWER_REUSE_KEY=%s\n' "$reuse" ;;
        SERVICE_TOKEN=) printf 'SERVICE_TOKEN=%s\n' "$token" ;;
        *) printf '%s\n' "$line" ;;
    esac
done < springboot_common/.env.example > springboot_common/.env
while IFS= read -r line; do
    case "$line" in
        SERVICE_TOKEN=) printf 'SERVICE_TOKEN=%s\n' "$token" ;;
        *) printf '%s\n' "$line" ;;
    esac
done < fastapi_agents/.env.example > fastapi_agents/.env
echo "Local settings created. Configure database credentials before use."
