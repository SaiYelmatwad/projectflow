#!/usr/bin/env bash
# Run after `git add`, before `git push`. Checks what git tracks, not what is on disk.
set -uo pipefail
cd "$(git rev-parse --show-toplevel)" || exit 1
failed=0
fail() { echo "FAIL: $1"; failed=1; }

tracked=$(git ls-files)
[ -n "$tracked" ] || fail "nothing is staged or committed yet"

grep -E '(^|/)\.env($|\.)' <<<"$tracked" | grep -v '\.env\.example$' && fail "an env file is tracked"
git log --all --name-only --pretty=format: 2>/dev/null | grep -qE '(^|/)\.env$' && fail ".env is in git history"
grep -E '(^|/)(node_modules|target|dist|coverage)/' <<<"$tracked" | head -5 | grep . && fail "build output is tracked"
grep -E '^(POSTGRES_PASSWORD|REDIS_PASSWORD|JWT_SECRET)=.+' .env.example >/dev/null && fail ".env.example holds a secret"

# Real values from your .env must not appear in any tracked file. Values are never printed.
if [ -f .env ]; then
  for name in POSTGRES_PASSWORD REDIS_PASSWORD JWT_SECRET; do
    value=$(grep -E "^$name=" .env | head -1 | cut -d= -f2- | tr -d '\r')
    if [ "${#value}" -ge 8 ] && git grep --cached -qF -e "$value"; then fail "$name value appears in a tracked file"; fi
  done
fi

git grep --cached -nIE 'BEGIN [A-Z ]*PRIVATE KEY|AKIA[0-9A-Z]{16}|gh[pousr]_[A-Za-z0-9]{36}' \
  -- . ':!scripts/verify-push.sh' && fail "possible credential"

[ "$failed" -eq 0 ] && echo "OK: no problems found (pattern checks cannot prove there are no secrets)"
exit "$failed"
