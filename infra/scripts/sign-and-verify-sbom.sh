#!/usr/bin/env bash
# Signs CycloneDX SBOM blobs with Cosign (or interoperable ECDSA P-256 OpenSSL fallback when
# cosign is not installed locally) and verifies both CycloneDX contents and cryptographic
# signatures using ONLY the public key (Sub-Task 1.7.3, HT-ASR-02).
#
# Usage:
#   Sign:   infra/scripts/sign-and-verify-sbom.sh sign   <private-key.pem> <sbom1.json> [sbom2.json ...]
#   Verify: infra/scripts/sign-and-verify-sbom.sh verify <public-key.pem>  <sbom1.json> [sbom2.json ...]

set -euo pipefail

MODE="${1:-}"
KEY_FILE="${2:-}"
shift 2 || true

if [[ -z "${MODE}" || -z "${KEY_FILE}" || $# -lt 1 ]]; then
  echo "Usage: $0 <sign|verify> <key.pem> <sbom1.json> [sbom2.json ...]" >&2
  exit 2
fi

USE_COSIGN=0
if command -v cosign >/dev/null 2>&1; then
  USE_COSIGN=1
fi

validate_cyclonedx() {
  local file="$1"
  node -e '
    const fs = require("node:fs");
    const bom = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
    if (bom.bomFormat !== "CycloneDX") {
      throw new Error(`Invalid bomFormat: ${bom.bomFormat}`);
    }
    if (!bom.specVersion || !Array.isArray(bom.components) || bom.components.length === 0) {
      throw new Error("CycloneDX SBOM missing specVersion or non-empty components array");
    }
    console.log(`  CycloneDX ${bom.specVersion} OK: ${process.argv[1]} (${bom.components.length} components)`);
  ' "${file}"
}

case "${MODE}" in
  sign)
    for sbom in "$@"; do
      validate_cyclonedx "${sbom}"
      sig="${sbom}.sig"
      if [[ "${USE_COSIGN}" -eq 1 ]]; then
        COSIGN_PASSWORD="${COSIGN_PASSWORD:-}" cosign sign-blob \
          --yes --tlog-upload=false \
          --key "${KEY_FILE}" \
          --output-signature "${sig}" \
          "${sbom}" >/dev/null
      else
        openssl dgst -sha256 -sign "${KEY_FILE}" "${sbom}" | base64 -w0 > "${sig}"
      fi
      echo "  Signed: ${sbom} -> ${sig}"
    done
    ;;

  verify)
    for sbom in "$@"; do
      sig="${sbom}.sig"
      if [[ ! -f "${sig}" ]]; then
        echo "FAIL: Missing signature file ${sig}" >&2
        exit 1
      fi
      validate_cyclonedx "${sbom}"
      if [[ "${USE_COSIGN}" -eq 1 ]]; then
        cosign verify-blob \
          --insecure-ignore-tlog \
          --key "${KEY_FILE}" \
          --signature "${sig}" \
          "${sbom}" >/dev/null
      else
        tmp_sig="$(mktemp)"
        base64 -d "${sig}" > "${tmp_sig}"
        if ! openssl dgst -sha256 -verify "${KEY_FILE}" -signature "${tmp_sig}" "${sbom}" >/dev/null 2>&1; then
          rm -f "${tmp_sig}"
          echo "FAIL: Signature verification FAILED for ${sbom}" >&2
          exit 1
        fi
        rm -f "${tmp_sig}"
      fi
      echo "  Verified signature OK: ${sbom}"
    done
    ;;

  *)
    echo "Unknown mode '${MODE}'; expected 'sign' or 'verify'" >&2
    exit 2
    ;;
esac
