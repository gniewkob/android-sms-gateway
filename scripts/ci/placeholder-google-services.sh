#!/usr/bin/env bash
# Writes a NON-PRODUCTION placeholder app/google-services.json so that the
# com.google.gms.google-services Gradle plugin can configure the build.
# The file contains no credentials. It does NOT prove that the resulting APK
# makes no Firebase/Google network calls (see AGENTS.md §6).
set -euo pipefail
target="${1:-app/google-services.json}"
if [[ -e "$target" ]]; then
  echo "refusing to overwrite existing $target" >&2
  exit 1
fi
cat > "$target" <<'JSON'
{
  "project_info": {
    "project_number": "000000000000",
    "project_id": "ci-placeholder-not-real",
    "storage_bucket": "ci-placeholder-not-real.appspot.com"
  },
  "client": [
    {
      "client_info": {
        "mobilesdk_app_id": "1:000000000000:android:0000000000000000",
        "android_client_info": { "package_name": "me.capcom.smsgateway" }
      },
      "oauth_client": [],
      "api_key": [ { "current_key": "CI-PLACEHOLDER-NOT-A-REAL-KEY" } ],
      "services": { "appinvite_service": { "other_platform_oauth_client": [] } }
    }
  ],
  "configuration_version": "1"
}
JSON
echo "wrote placeholder $target"
