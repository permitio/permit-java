#!/usr/bin/env bash
set -euo pipefail

: "${GPG_SIGNING_KEY:?Configure GPG_SIGNING_KEY for the release environment}"
: "${GPG_SIGNING_PASSPHRASE:?Configure GPG_SIGNING_PASSPHRASE for the release environment}"
export GNUPGHOME
GNUPGHOME=$(mktemp -d "$RUNNER_TEMP/gnupg.XXXXXXXX")
trap 'gpgconf --kill gpg-agent; find "$GNUPGHOME" -depth -delete' EXIT
printf '%s\n' "$GPG_SIGNING_KEY" | gpg --batch --import
unset GPG_SIGNING_KEY
cd "$RUNNER_TEMP/candidate"
sha256sum --check SHA256SUMS
directory="io/permit/permit-sdk-java/$RELEASE_TAG"
bundle="$RUNNER_TEMP/central"
mkdir -p "$bundle/$directory"
cp "permit-sdk-java-$RELEASE_TAG"{.jar,-sources.jar,-javadoc.jar,.pom,.module} "$bundle/$directory/"
cd "$bundle/$directory"
for file in *.jar *.pom *.module; do
  printf '%s\n' "$GPG_SIGNING_PASSPHRASE" |
    gpg --batch --pinentry-mode loopback --passphrase-fd 0 --armor --detach-sign "$file"
  gpg --batch --verify "$file.asc" "$file"
  # Central requires legacy checksums alongside the signatures and SHA-256.
  for algorithm in md5 sha1 sha256 sha512; do
    "${algorithm}sum" "$file" | cut -d ' ' -f 1 >"$file.$algorithm"
  done
done
cd "$bundle"
zip -q -r "$RUNNER_TEMP/central.zip" io
