#!/usr/bin/env bash
set -euo pipefail

# Discovers installable Android APKs from CI output, validates them, computes SHA-256
# checksums, and publishes them to the rolling `ci-latest` GitHub prerelease with --clobber.

APK_SEARCH_DIR="${APK_SEARCH_DIR:-build/apk-artifact}"
REPO_SLUG="${REPO_SLUG:-${GITHUB_REPOSITORY:-}}"
BRANCH_NAME="${BRANCH_NAME:-unknown}"
COMMIT_SHA="${COMMIT_SHA:-unknown}"
RUN_NUMBER="${RUN_NUMBER:-0}"
RUN_URL="${RUN_URL:-}"
RELEASE_TAG="${RELEASE_TAG:-ci-latest}"
RELEASE_TITLE="${RELEASE_TITLE:-Latest CI Build}"
APK_VARIANT="${APK_VARIANT:-direct-debug}"
APK_ALLOW_SMALL_TEST="${APK_ALLOW_SMALL_TEST:-0}"
DRY_RUN="${DRY_RUN:-0}"

if [[ -z "${REPO_SLUG}" ]]; then
  echo "ERROR: REPO_SLUG / GITHUB_REPOSITORY is required." >&2
  exit 1
fi

REPO_NAME="${REPO_SLUG##*/}"
SHORT_SHA="${COMMIT_SHA:0:7}"
STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "${STAGE_DIR}"' EXIT

write_output() {
  local key="$1"
  local val="$2"
  if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    printf '%s=%s\n' "${key}" "${val}" >> "${GITHUB_OUTPUT}"
  fi
}

# Discover candidate .apk files, excluding test, unsigned, and intermediate APKs.
mapfile -t CANDIDATES < <(
  find "${APK_SEARCH_DIR}" -type f -name '*.apk' \
    ! -iname '*androidTest*' \
    ! -iname '*-test*.apk' \
    ! -iname '*unsigned*' \
    ! -iname '*unaligned*' \
    2>/dev/null | sort
)

if [[ "${#CANDIDATES[@]}" -eq 0 ]]; then
  echo "ERROR: No installable APKs found under ${APK_SEARCH_DIR}." >&2
  write_output "published" "false"
  exit 1
fi

# Prefer universal APK(s) if split APKs coexist; never upload raw ABI splits as standalone installers.
UNIVERSAL=()
NON_SPLIT=()
for apk in "${CANDIDATES[@]}"; do
  base="$(basename "${apk}")"
  if [[ "${base}" == *universal* ]]; then
    UNIVERSAL+=("${apk}")
  elif [[ "${base}" != *armeabi* && "${base}" != *arm64* && "${base}" != *x86* ]]; then
    NON_SPLIT+=("${apk}")
  fi
done

if [[ "${#UNIVERSAL[@]}" -gt 0 ]]; then
  SELECTED=("${UNIVERSAL[@]}")
elif [[ "${#NON_SPLIT[@]}" -gt 0 ]]; then
  SELECTED=("${NON_SPLIT[@]}")
else
  echo "ERROR: Only split ABI APKs were found with no universal installer." >&2
  write_output "published" "false"
  exit 1
fi

UPLOAD_FILES=()
APK_NAMES=()
CHECKSUM_LINES=()

for idx in "${!SELECTED[@]}"; do
  src="${SELECTED[$idx]}"
  size_bytes="$(wc -c < "${src}" | tr -d '[:space:]')"
  min_bytes=102400
  if [[ "${APK_ALLOW_SMALL_TEST}" == "1" ]]; then
    min_bytes=1
  fi
  if [[ "${size_bytes}" -lt "${min_bytes}" ]]; then
    echo "ERROR: Candidate APK ${src} is unexpectedly small (${size_bytes} bytes)." >&2
    write_output "published" "false"
    exit 1
  fi

  # Basic archive validation: Android APKs are ZIP containers.
  if command -v python3 >/dev/null 2>&1; then
    if ! python3 -c "import sys, zipfile; z=zipfile.ZipFile(sys.argv[1]); sys.exit(0 if z.testzip() is None else 1)" "${src}" 2>/dev/null; then
      echo "ERROR: Candidate APK ${src} failed ZIP integrity validation." >&2
      write_output "published" "false"
      exit 1
    fi
  fi

  variant_slug="${APK_VARIANT}"
  if [[ "${#SELECTED[@]}" -gt 1 ]]; then
    variant_slug="${APK_VARIANT}-$((idx + 1))"
  fi

  stable_name="${REPO_NAME}-${variant_slug}.apk"
  dest="${STAGE_DIR}/${stable_name}"
  cp "${src}" "${dest}"

  sha="$(sha256sum "${dest}" | awk '{print $1}')"
  printf '%s  %s\n' "${sha}" "${stable_name}" > "${dest}.sha256"

  UPLOAD_FILES+=("${dest}" "${dest}.sha256")
  APK_NAMES+=("${stable_name}")
  CHECKSUM_LINES+=("- \`${stable_name}\` (\`${sha}\`)")
done

RELEASE_URL="https://github.com/${REPO_SLUG}/releases/tag/${RELEASE_TAG}"
PRIMARY_APK="${APK_NAMES[0]}"
PRIMARY_URL="https://github.com/${REPO_SLUG}/releases/download/${RELEASE_TAG}/${PRIMARY_APK}"

ACTIONS="view, Download APK, ${PRIMARY_URL}"
if [[ "${#APK_NAMES[@]}" -gt 1 ]]; then
  ACTIONS="view, Download ${APK_NAMES[0]}, ${PRIMARY_URL}; view, All APKs, ${RELEASE_URL}"
fi
if [[ -n "${RUN_URL}" ]]; then
  ACTIONS="${ACTIONS}; view, Build Logs, ${RUN_URL}"
fi

NOTES="$(cat <<EOF
Rolling CI build published automatically from a trusted workflow run.

- **Branch:** \`${BRANCH_NAME}\`
- **Commit:** \`${SHORT_SHA}\`
- **Run:** #${RUN_NUMBER} (${RUN_URL})
- **Variant:** \`${APK_VARIANT}\`

### SHA-256 Checksums
$(printf '%s\n' "${CHECKSUM_LINES[@]}")
EOF
)"

if [[ "${DRY_RUN}" == "1" ]]; then
  echo "DRY_RUN=1: validated ${#APK_NAMES[@]} APK(s):"
  printf '  %s -> %s\n' "${PRIMARY_APK}" "${PRIMARY_URL}"
  printf '  Actions: %s\n' "${ACTIONS}"
  write_output "published" "true"
  write_output "apk_count" "${#APK_NAMES[@]}"
  write_output "primary_apk_name" "${PRIMARY_APK}"
  write_output "primary_apk_url" "${PRIMARY_URL}"
  write_output "release_url" "${RELEASE_URL}"
  write_output "actions_header" "${ACTIONS}"
  exit 0
fi

if gh release view "${RELEASE_TAG}" --repo "${REPO_SLUG}" >/dev/null 2>&1; then
  gh release edit "${RELEASE_TAG}" \
    --repo "${REPO_SLUG}" \
    --title "${RELEASE_TITLE}" \
    --prerelease \
    --latest=false \
    --notes "${NOTES}"
else
  gh release create "${RELEASE_TAG}" \
    --repo "${REPO_SLUG}" \
    --title "${RELEASE_TITLE}" \
    --prerelease \
    --latest=false \
    --notes "${NOTES}"
fi

gh release upload "${RELEASE_TAG}" "${UPLOAD_FILES[@]}" --clobber --repo "${REPO_SLUG}"

write_output "published" "true"
write_output "apk_count" "${#APK_NAMES[@]}"
write_output "primary_apk_name" "${PRIMARY_APK}"
write_output "primary_apk_url" "${PRIMARY_URL}"
write_output "release_url" "${RELEASE_URL}"
write_output "actions_header" "${ACTIONS}"

echo "Published ${PRIMARY_APK} to ${RELEASE_TAG}: ${PRIMARY_URL}"
