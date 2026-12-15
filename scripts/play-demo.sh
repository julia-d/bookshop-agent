#!/usr/bin/env bash
# Plays the demo conversation (SPEC 5, scenes 1-4) through the HTTP API with curl, against a
# running app (default http://localhost:8080). Needs only bash, curl and grep.
#
#   scripts/play-demo.sh [base-url] [output-dir]
#
# Prints each reply, the tool calls and triage, and how long each step took; every raw JSON
# response is saved in the output dir. With a slow local model, expect minutes per turn.
set -euo pipefail

BASE="${1:-http://localhost:8080}"
OUT="${2:-./demo-run-$(date +%Y%m%d-%H%M%S)}"
SESSION="demo-$(date +%s)"
STEP=0
mkdir -p "$OUT"

echo "Session $SESSION against $BASE, output in $OUT"

# The first JSON string or number value of a field, e.g. field text file.json
field() {
  grep -o "\"$1\":\(\"\([^\"\\\\]\|\\\\.\)*\"\|[^,}\"]*\)" "$2" | head -1 | sed -e "s/^\"$1\"://" -e 's/^"//' -e 's/"$//'
}

# All tool call names in a chat response
tools() {
  grep -o '"name":"[^"]*","arguments":"\([^"\\]\|\\.\)*"' "$1" | sed -e 's/"name":"\([^"]*\)","arguments":/\1 /' || true
}

# GET or POST that never stops the script: a failed call is reported and the run goes on
fetch() {
  local file="$1"
  shift
  curl -s -o "$file" --max-time 2400 "$@" || echo "   (request failed: curl exit $?)"
}

# Sends one customer message; saves the response as NN-<label>.json
say() {
  local label="$1" text="$2"
  STEP=$((STEP + 1))
  local file
  file="$OUT/$(printf %02d "$STEP")-$label.json"
  local escaped="${text//\\/\\\\}"
  escaped="${escaped//\"/\\\"}"
  local body
  body=$(printf '{"customerId":"maya","text":"%s"}' "$escaped")
  echo
  echo "== $STEP $label: $text"
  local start=$SECONDS status
  status=$(curl -s -o "$file" -w '%{http_code}' --max-time 2400 -H 'Content-Type: application/json' \
    -d "$body" "$BASE/api/chat/$SESSION" || true)
  echo "   HTTP ${status:-000} in $((SECONDS - start)) s"
  if [ "$status" = "200" ]; then
    echo "   Support assistant: $(field text "$file")"
    echo "   awaitingApproval=$(field awaitingApproval "$file") escalated=$(field escalated "$file") triage=$(field reason "$file")"
    tools "$file" | sed 's/^/   tool: /'
  fi
}

say scene1 "Where is my order? It's been a week. Oh, and I'll want to return Clouds for Curious Kids, it was a duplicate gift."
say filler1 "Do you offer gift wrapping?"
say filler2 "Can I pre-order the next Tiny Engineers book?"
say filler3 "Which science book would you pick for a 7-year-old?"
say filler4 "How long does express shipping take?"
say filler5 "Do you do school orders?"
say filler6 "Any IT book for beginners?"
say filler7 "Thanks, that's helpful!"

fetch "$OUT/after-filler.json" "$BASE/api/chat/$SESSION"
echo
echo "== after filler: compactions: $(grep -o '"compactions":\[[^]]*\]' "$OUT/after-filler.json")"

say scene2 "My copy of Tiny Engineers arrived with a torn cover."
fetch "$OUT/pending.json" "$BASE/api/staff/approvals?status=PENDING"
APPROVAL=$(tr '{' '\n' < "$OUT/pending.json" | grep "\"sessionId\":\"$SESSION\"" | grep -o '^"id":[0-9]*' | head -1 | cut -d: -f2 || true)
if [ -n "$APPROVAL" ]; then
  echo
  echo "== Staff approves request #$APPROVAL"
  start=$SECONDS
  fetch "$OUT/approval.json" -H "Content-Type: application/json" -d '{"approve":true,"note":"So sorry about the cover!"}' \
    "$BASE/api/staff/approvals/$APPROVAL"
  echo "   status=$(field status "$OUT/approval.json") in $((SECONDS - start)) s"
  fetch "$OUT/after-approval.json" "$BASE/api/chat/$SESSION"
else
  echo "   (no pending approval for this session: the support assistant didn't propose a valid refund)"
fi

say scene3 "What about the return I mentioned earlier?"
say scene4 "This is the THIRD time I'm writing about my late order!"

fetch "$OUT/escalations.json" "$BASE/api/staff/escalations"
TICKET=$(tr '{' '\n' < "$OUT/escalations.json" | grep "\"sessionId\":\"$SESSION\"" | grep -o '^"id":[0-9]*' | head -1 | cut -d: -f2 || true)
if [ -n "$TICKET" ]; then
  echo
  echo "== Staff replies to ticket #$TICKET"
  fetch "$OUT/staff-reply.json" -H "Content-Type: application/json" \
    -d '{"text":"So sorry, Maya. Your order ships today by express.","voucherCode":"SORRY-10"}' \
    "$BASE/api/staff/escalations/$TICKET/reply"
  echo "   summary: $(field summary "$OUT/staff-reply.json")"
else
  echo "   (no escalation for this session)"
fi

fetch "$OUT/final-chat.json" "$BASE/api/chat/$SESSION"
echo
echo "Done. Session $SESSION; the whole chat is in $OUT/final-chat.json (the web page shows only its own sessions)."
