#!/usr/bin/env bash
set -euo pipefail

: "${GPG_SIGNING_KEY:?Configure GPG_SIGNING_KEY for the release environment}"
: "${GPG_SIGNING_PASSPHRASE:?Configure GPG_SIGNING_PASSPHRASE for the release environment}"
: "${GPG_SIGNING_FINGERPRINT:?Set GPG_SIGNING_FINGERPRINT to the fingerprint of the signing key}"
export GNUPGHOME
GNUPGHOME=$(mktemp -d "$RUNNER_TEMP/gnupg.XXXXXXXX")
trap 'gpgconf --kill gpg-agent; find "$GNUPGHOME" -depth -delete' EXIT
printf '%s\n' "$GPG_SIGNING_KEY" | gpg --batch --import
unset GPG_SIGNING_KEY
# The first fpr line after each sec line is a primary key. Those of subkeys follow.
keys=$(gpg --batch --with-colons --list-secret-keys |
  awk -F: '$1 == "sec" {primary = 1} $1 == "fpr" && primary {print $10; primary = 0}')
if [[ $keys != "$GPG_SIGNING_FINGERPRINT" ]]; then
  found=${keys:-no secret key}
  echo "::error::GPG_SIGNING_KEY holds ${found//$'\n'/ }, not $GPG_SIGNING_FINGERPRINT."
  exit 1
fi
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
  # The last field is the primary key, also if a subkey signed.
  signer=$(gpg --batch --status-fd 1 --verify "$file.asc" "$file" |
    awk '$2 == "VALIDSIG" {print $NF}')
  if [[ $signer != "$GPG_SIGNING_FINGERPRINT" ]]; then
    echo "::error::$file.asc is signed by ${signer//$'\n'/ }, not $GPG_SIGNING_FINGERPRINT."
    exit 1
  fi
  for algorithm in md5 sha1 sha256 sha512; do
    "${algorithm}sum" "$file" | cut -d ' ' -f 1 >"$file.$algorithm"
  done
done
