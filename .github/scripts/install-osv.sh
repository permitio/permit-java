#!/usr/bin/env bash
set -euo pipefail

version=2.7.1
case "$(uname -s)-$(uname -m)" in
Linux-x86_64)
  target=linux_amd64
  digest=fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8
  ;;
Darwin-arm64)
  target=darwin_arm64
  digest=b22c02877a811c8f78956e8643efa554932b7378f590d13f8e97d4e9448a29f3
  ;;
*)
  echo "Use the official OSV-Scanner $version binary for your platform." >&2
  exit 2
  ;;
esac
release="https://github.com/google/osv-scanner/releases/download/v$version"
scanner="$RUNNER_TEMP/osv-scanner"
curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
  --retry 3 --max-time 90 --output "$scanner.download" "$release/osv-scanner_$target"
actual=$(sha256sum "$scanner.download" | cut -d ' ' -f 1)
if [[ $actual != "$digest" ]]; then
  echo "::error::OSV-Scanner checksum mismatch. Verify the release." >&2
  exit 2
fi
chmod 700 "$scanner.download"
mv "$scanner.download" "$scanner"
