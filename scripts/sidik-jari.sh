#!/usr/bin/env bash
# v0.36.461: cetak sidik jari SHA-256 sertifikat tanda tangan sebuah APK (nilai PUBLIK, aman dibagikan; bukan keystore/kata sandi).
# Dipakai workflow (ringkasan job) dan manual: bash scripts/sidik-jari.sh Bungkus-v0.36.461.apk
# Nilai hex kecil di baris terakhir masuk `AllowedAPKSigningKeys` di metadata F-Droid (fdroiddata).
# v0.36.577 (AB1): --pin <berkas> membandingkan sidik jari lawan pin di repo dan gagal
# (exit 1) kalau pin belum diisi/tidak valid, APK kunci debug, atau sidik jari beda.
# Tanpa --pin perilaku lama: hanya melapor, kunci debug cukup diperingatkan.
set -u
apk="${1:-}"
pin=""
if [ "${2:-}" = "--pin" ]; then
  pin="${3:-}"
  if [ -z "$pin" ] || [ ! -f "$pin" ]; then
    echo "berkas pin tidak ada: ${pin:-<kosong>}" >&2
    exit 1
  fi
elif [ -n "${2:-}" ]; then
  echo "pemakaian: bash scripts/sidik-jari.sh <berkas.apk> [--pin <berkas-pin>]" >&2
  exit 2
fi
if [ -z "$apk" ] || [ ! -f "$apk" ]; then
  echo "pemakaian: bash scripts/sidik-jari.sh <berkas.apk> [--pin <berkas-pin>]" >&2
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
  if [ -n "$pin" ]; then
    echo "GAGAL: APK bertanda kunci debug, pin rilis menolaknya." >&2
    exit 1
  fi
  echo "PERINGATAN: ini kunci debug (bukan kunci rilis tetap). Jangan dimasukkan ke AllowedAPKSigningKeys."
fi
echo "AllowedAPKSigningKeys: $hex"

if [ -n "$pin" ]; then
  # Pin: baris bukan komentar/kosong, tepat satu, 64 hex (titik dua/spasi/huruf besar dinormalkan).
  pin_hex="$(grep -Ev '^[[:space:]]*(#|$)' "$pin" | tr -d ': \t\r' | tr 'A-F' 'a-f')"
  if ! printf '%s' "$pin_hex" | grep -Eq '^[0-9a-f]{64}$'; then
    echo "GAGAL: pin di $pin belum diisi sidik jari rilis yang valid (satu baris 64 hex)." >&2
    echo "Isi dari APK rilis terpercaya yang sudah terbit, lalu commit sebelum membuat tag." >&2
    exit 1
  fi
  if [ "$pin_hex" != "$hex" ]; then
    echo "GAGAL: sidik jari APK ($hex) tidak sama dengan pin rilis ($pin_hex)." >&2
    echo "Kunci tanda tangan beda dari kunci rilis yang di-pin: menolak menerbitkan." >&2
    exit 1
  fi
  echo "Pin rilis: cocok."
fi
