#!/usr/bin/env bash
set -euo pipefail

: "${GPG_SIGNING_KEY:?Configure GPG_SIGNING_KEY for the release environment}"
: "${GPG_SIGNING_PASSPHRASE:?Configure GPG_SIGNING_PASSPHRASE for the release environment}"
export GNUPGHOME
GNUPGHOME=$(mktemp -d "$RUNNER_TEMP/gnupg.XXXXXXXX")
trap 'gpgconf --kill gpg-agent; find "$GNUPGHOME" -depth -delete' EXIT
printf '%s\n' "$GPG_SIGNING_KEY" | gpg --batch --import
unset GPG_SIGNING_KEY
stem=$ARTIFACT_ID-$RELEASE_VERSION
signed="$RUNNER_TEMP/signed/io/permit/$ARTIFACT_ID/$RELEASE_VERSION"
mkdir -p "$signed"
cp "$RUNNER_TEMP/candidate/$stem"{.jar,-sources.jar,-javadoc.jar,.pom,.module} "$signed/"
cd "$signed"
for file in *.jar *.pom *.module; do
  # A signature contains its time, so keep the ones of a version that is already published.
  if [[ ! -e $file.asc ]]; then
    printf '%s\n' "$GPG_SIGNING_PASSPHRASE" |
      gpg --batch --pinentry-mode loopback --passphrase-fd 0 --armor --detach-sign "$file"
  fi
  gpg --batch --verify "$file.asc" "$file"
  for algorithm in md5 sha1 sha256 sha512; do
    "${algorithm}sum" "$file" | cut -d ' ' -f 1 >"$file.$algorithm"
  done
done
