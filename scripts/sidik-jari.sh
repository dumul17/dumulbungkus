#!/usr/bin/env bash
# v0.36.461: cetak sidik jari SHA-256 sertifikat tanda tangan sebuah APK (nilai PUBLIK, aman dibagikan; bukan keystore/kata sandi).
# Dipakai workflow (ringkasan job) dan manual: bash scripts/sidik-jari.sh Bungkus-v0.36.461.apk
# Nilai hex kecil di baris terakhir masuk `AllowedAPKSigningKeys` di metadata F-Droid (fdroiddata).
set -u
apk="${1:-}"
if [ -z "$apk" ] || [ ! -f "$apk" ]; then
  echo "pemakaian: bash scripts/sidik-jari.sh <berkas.apk>" >&2
  exit 2
fi

signer=""
if command -v apksigner >/dev/null 2>&1; then
  signer="$(command -v apksigner)"
else
  for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk"; do
    [ -n "$base" ] || continue
    cand="$(ls -d "$base"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n 1)"
    if [ -n "$cand" ]; then signer="$cand"; break; fi
  done
fi

hex=""
subject=""
if [ -n "$signer" ]; then
  out="$("$signer" verify --print-certs "$apk" 2>&1)" || { echo "apksigner gagal memverifikasi APK:" >&2; echo "$out" >&2; exit 1; }
  hex="$(printf '%s\n' "$out" | sed -n 's/.*certificate SHA-256 digest: *//p' | head -n 1)"
  subject="$(printf '%s\n' "$out" | sed -n 's/.*certificate DN: *//p' | head -n 1)"
elif command -v keytool >/dev/null 2>&1; then
  # cadangan tanpa apksigner: keytool membaca sertifikat dari tanda tangan di dalam APK
  out="$(keytool -printcert -jarfile "$apk" 2>&1)" || { echo "keytool gagal membaca APK:" >&2; echo "$out" >&2; exit 1; }
  hex="$(printf '%s\n' "$out" | sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p' | head -n 1 | tr -d ':')"
  subject="$(printf '%s\n' "$out" | sed -n 's/^Owner:[[:space:]]*//p' | head -n 1)"
else
  echo "tidak ada apksigner maupun keytool di mesin ini" >&2
  exit 1
fi

hex="$(printf '%s' "$hex" | tr -d ': ' | tr 'A-F' 'a-f')"
if ! printf '%s' "$hex" | grep -Eq '^[0-9a-f]{64}$'; then
  echo "sidik jari SHA-256 tidak terbaca dari $apk" >&2
  exit 1
fi

echo "APK: $(basename "$apk")"
[ -n "$subject" ] && echo "Pemilik sertifikat: $subject"
if printf '%s' "$subject" | grep -qi "Android Debug"; then
  echo "PERINGATAN: ini kunci debug (bukan kunci rilis tetap). Jangan dimasukkan ke AllowedAPKSigningKeys."
fi
echo "AllowedAPKSigningKeys: $hex"
