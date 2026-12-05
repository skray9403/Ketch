#!/usr/bin/env bash
set -euo pipefail

# Shared GitHub Developer Command Centre -> ntfy.sh publisher.
# Reads all inputs from environment variables to prevent shell injection.
# Never uses `set -x` so secrets (NTFY_TOPIC, NTFY_TOKEN) are never logged.

NTFY_SERVER="${NTFY_SERVER:-https://ntfy.sh}"
NTFY_TOPIC="${NTFY_TOPIC:-}"
NTFY_TOKEN="${NTFY_TOKEN:-}"
NTFY_TITLE="${NTFY_TITLE:-GitHub Notification}"
NTFY_PRIORITY="${NTFY_PRIORITY:-3}"
NTFY_TAGS="${NTFY_TAGS:-}"
NTFY_CLICK="${NTFY_CLICK:-}"
NTFY_ACTIONS="${NTFY_ACTIONS:-}"
NTFY_BODY="${NTFY_BODY:-}"
NTFY_STRICT="${NTFY_STRICT:-0}"

if [[ -z "${NTFY_TOPIC}" ]]; then
  echo "::warning::NTFY_TOPIC secret is not configured; skipping ntfy notification." >&2
  exit 0
fi

sanitize_header() {
  # Strip CR/LF and trim leading/trailing whitespace so HTTP headers stay valid.
  printf '%s' "$1" | tr '\r\n' '  ' | sed -e 's/[[:space:]]\+/ /g' -e 's/^ //' -e 's/ $//'
}

TITLE_CLEAN="$(sanitize_header "${NTFY_TITLE}")"
PRIORITY_CLEAN="$(sanitize_header "${NTFY_PRIORITY}")"
TAGS_CLEAN="$(sanitize_header "${NTFY_TAGS}")"
CLICK_CLEAN="$(sanitize_header "${NTFY_CLICK}")"
ACTIONS_CLEAN="$(sanitize_header "${NTFY_ACTIONS}")"

case "${PRIORITY_CLEAN}" in
  1|2|3|4|5) ;;
  *) PRIORITY_CLEAN="3" ;;
esac

URL="${NTFY_SERVER%/}/${NTFY_TOPIC}"

CURL_ARGS=(
  --fail
  --silent
  --show-error
  --retry 3
  --retry-delay 2
  --retry-all-errors
  --connect-timeout 10
  --max-time 25
  -X POST
  -H "Title: ${TITLE_CLEAN}"
  -H "Priority: ${PRIORITY_CLEAN}"
)

if [[ -n "${TAGS_CLEAN}" ]]; then
  CURL_ARGS+=(-H "Tags: ${TAGS_CLEAN}")
fi

if [[ -n "${CLICK_CLEAN}" ]]; then
  CURL_ARGS+=(-H "Click: ${CLICK_CLEAN}")
fi

if [[ -n "${ACTIONS_CLEAN}" ]]; then
  CURL_ARGS+=(-H "Actions: ${ACTIONS_CLEAN}")
fi

if [[ -n "${NTFY_TOKEN}" ]]; then
  CURL_ARGS+=(-H "Authorization: Bearer ${NTFY_TOKEN}")
fi

if ! printf '%s' "${NTFY_BODY}" | curl "${CURL_ARGS[@]}" --data-binary @- "${URL}" >/dev/null; then
  echo "::warning::Failed to deliver ntfy notification (continuing without failing workflow)." >&2
  if [[ "${NTFY_STRICT}" == "1" ]]; then
    exit 1
  fi
  exit 0
fi

echo "ntfy notification delivered successfully."
