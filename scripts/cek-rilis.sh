#!/usr/bin/env bash
# Satu pintu cek rilis (batch refactor 11, O6): tag == versionName dan changelog
# Fastlane id/en untuk versionCode ada, tidak kosong, di bawah 500 byte.
# Pakai: bash scripts/cek-rilis.sh [tag]   (tanpa tag: hanya changelog)
set -euo pipefail
cd "$(dirname "$0")/.."

VN=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
VC=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)

if [ $# -ge 1 ] && [ -n "$1" ]; then
  if [ "$1" != "v${VN}" ]; then
    echo "::error::Tag $1 tidak sama dengan versionName v${VN}; app akan terus menawarkan update yang sama."
    exit 1
  fi
fi

for lang in id en-US; do
  f="fastlane/metadata/android/${lang}/changelogs/${VC}.txt"
  if [ ! -s "$f" ]; then
    echo "::error::Changelog $f hilang atau kosong untuk versionCode ${VC}."
    exit 1
  fi
  bytes=$(wc -c < "$f")
  if [ "$bytes" -ge 500 ]; then
    echo "::error::Changelog $f ${bytes} byte, wajib di bawah 500 byte."
    exit 1
  fi
done

echo "cek-rilis ok: versionName ${VN} versionCode ${VC}"
