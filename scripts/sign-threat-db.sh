#!/usr/bin/env bash
# Signs the malware list for publishing. TV Guard downloads the result from the main branch on GitHub.
# The first line of the result is the signature, and the rest is the exact list that was signed.
set -euo pipefail
cd "$(dirname "$0")/.."

key="${TVGUARD_SIGNING_KEY:-$HOME/.tvguard/threat-db-signing-key.pem}"
list="app/src/main/assets/threat-db.json"
public_key="app/src/main/assets/threat-db-key.pub"
published="threat-db/threat-db.signed"

fail() {
	echo "sign-threat-db: $1" >&2
	exit 1
}

version_in() {
	sed -n 's/.*"databaseVersion": *\([0-9][0-9]*\).*/\1/p' | head -n 1
}

[ -f "$key" ] || fail "no signing key at $key"

# Boxes ignore a changed list that keeps its old version number.
if [ -f "$published" ] && ! tail -n +2 "$published" | cmp -s - "$list"; then
	old_version="$( tail -n +2 "$published" | version_in )"
	new_version="$( version_in < "$list" )"
	[ "$new_version" -gt "$old_version" ] || fail "the list changed, so raise databaseVersion above $old_version"
fi

signature="$( mktemp )"
trap 'rm -f "$signature" "$published.new"' EXIT
openssl dgst -sha256 -sign "$key" -out "$signature" "$list"
openssl dgst -sha256 -verify "$public_key" -signature "$signature" "$list" > /dev/null \
	|| fail "the key does not match $public_key"

mkdir -p "$( dirname "$published" )"
{ openssl base64 -A -in "$signature"; echo; cat "$list"; } > "$published.new"
mv "$published.new" "$published"
echo "sign-threat-db: signed version $( version_in < "$list" ) into $published"
