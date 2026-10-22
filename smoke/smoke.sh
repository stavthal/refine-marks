#!/usr/bin/env bash
# Smoke test in a second, throwaway IntelliJ: own config, own MCP port, a sample git project.
# Your running IntelliJ is never touched. Everything lives in .smoke/ (git ignored).
#
#   smoke/smoke.sh scenario    fresh sandbox, then: IDE edit, AI disk edit, resolve; checks mark lines
#   smoke/smoke.sh up          fresh sandbox only (plugin + test harness + sample project with 2 marks)
#   smoke/smoke.sh call JSON   MCP tool calls, e.g. '[["refine_list_marks", {"status": "ALL"}]]'
#   smoke/smoke.sh shot FILE   paint the sandbox IDE window into a PNG
#   smoke/smoke.sh down        stop the sandbox IDE, delete the sample's marks
#
# Harness tools for `call`: harness_goto, harness_mark + harness_fill_dialog (Mark action with its
# dialog), harness_diff, harness_action, harness_toolwindow, harness_terminal(_text), harness_screenshot.
set -euo pipefail
cd "$(dirname "$0")/.."

IDE="${IDE_HOME:-/Applications/IntelliJ IDEA.app/Contents}"
JBR="$IDE/jbr/Contents/Home"
PORT=64399
WORK="$PWD/.smoke"
SANDBOX="$WORK/sandbox"
SAMPLE="$WORK/sample"
FILE="$SAMPLE/src/Payments.java"
FAILED=0

marks_file() {
  python3 -I -c 'import os, re, sys; p = os.path.realpath(sys.argv[1]).rstrip("/"); print(os.path.expanduser("~/.refine-marks/") + re.sub(r"[^A-Za-z0-9._]", "-", p) + "/marks.json")' "$SAMPLE"
}

call() { python3 -I smoke/mcp_call.py "$PORT" "$1"; }

settle() { for _ in 1 2 3; do sleep 1; done; }

lines() {
  python3 -I -c 'import json, sys; d = json.load(open(sys.argv[1])); print(" ".join("{}:{}..{}:{}".format(m["id"], m["startLine"], m["endLine"], m["status"]) for m in d["marks"]))' "$(marks_file)"
}

expect() {
  local got
  got="$(lines)"
  if [ "$got" = "$2" ]; then echo "ok    $1: $got"; else echo "FAIL  $1: got $got, want $2"; FAILED=1; fi
}

classpath() { find "$IDE/lib" "$IDE/plugins/terminal/lib" "$IDE/plugins/mcpserver/lib" -name '*.jar' | tr '\n' ':'; }

sandbox_pid() {
  local pid
  pid="$(lsof -nP -iTCP:$PORT -sTCP:LISTEN -t 2>/dev/null || true)"
  if [ -n "$pid" ] && ps -p "$pid" -o command= | grep -q "IntelliJ IDEA"; then echo "$pid"; fi
}

down() {
  local pid
  pid="$(sandbox_pid)"
  if [ -n "$pid" ]; then
    kill "$pid"
    for _ in $(seq 1 30); do [ -z "$(sandbox_pid)" ] && break; sleep 1; done
  fi
  rm -rf "$(dirname "$(marks_file)")"
  rmdir "$HOME/.refine-marks" 2>/dev/null || true
}

build_harness() {
  local classes="$WORK/harness-classes" lib="$SANDBOX/plugins/harness/lib"
  rm -rf "$classes" && mkdir -p "$classes/META-INF" "$lib"
  JAVA_HOME="$JBR" "$IDE/plugins/Kotlin/kotlinc/bin/kotlinc" -jvm-target 21 -jdk-home "$JBR" -no-stdlib -no-reflect \
    -cp "$(classpath)" -d "$classes" smoke/harness/Harness.kt 2>&1 | grep -A2 'error:' || true
  [ -f "$classes/harness/Harness.class" ] || { echo "Harness compile failed"; exit 1; }
  cp smoke/harness/plugin.xml "$classes/META-INF/"
  (cd "$classes" && zip -qr "$lib/harness.jar" .)
}

seed_sample() {
  rm -rf "$SAMPLE" && mkdir -p "$SAMPLE/src"
  cat > "$FILE" <<'EOF'
public class Payments {

  public String status(int amountCents, boolean suspect) {
    if (amountCents <= 0) {
      return "REJECTED";
    }
    if (suspect) {
      System.out.println("suspect payment " + amountCents);
      return "SUSPECT";
    }
    return "OK";
  }

  public int fee(int amountCents) {
    return amountCents * 2 / 100;
  }
}
EOF
  (cd "$SAMPLE" && git init -q && git add . && git -c user.name=smoke -c user.email=smoke@localhost commit -qm init)
  # The "AI change" under review, so the sample has a diff.
  sed -i '' 's|return amountCents \* 2 / 100;|double fee = amountCents * 0.02;\n    return (int) fee;|' "$FILE"
  local marks
  marks="$(marks_file)"
  mkdir -p "$(dirname "$marks")"
  python3 -I - "$marks" "$(python3 -I -c 'import os, sys; print(os.path.realpath(sys.argv[1]))' "$SAMPLE")" <<'EOF'
import json, sys
marks_file, project = sys.argv[1], sys.argv[2]
lines = open(project + "/src/Payments.java").read().split("\n")
def mark(id_, start, end, note):
    return {"id": id_, "file": "src/Payments.java", "startLine": start, "endLine": end,
            "code": "\n".join(lines[start - 1:end]), "note": note, "status": "OPEN", "reply": None,
            "createdAt": "2026-10-22T15:10:00Z", "updatedAt": "2026-10-22T15:10:00Z"}
json.dump({"version": 1, "project": project, "branch": "master", "marks": [
    mark("m1", 7, 10, "log with a logger, not System.out"),
    mark("m2", 15, 16, "no double for money, use integer math"),
]}, open(marks_file, "w"), indent=2)
EOF
}

up() {
  down
  ./build.sh >/dev/null
  rm -rf "$SANDBOX" && mkdir -p "$SANDBOX"/config/options "$SANDBOX"/system "$SANDBOX"/plugins "$SANDBOX"/log
  unzip -q build/refine-marks-*.zip -d "$SANDBOX/plugins"
  build_harness
  cat > "$SANDBOX/idea.properties" <<EOF
idea.config.path=$SANDBOX/config
idea.system.path=$SANDBOX/system
idea.plugins.path=$SANDBOX/plugins
idea.log.path=$SANDBOX/log
idea.initially.ask.config=never
jb.consents.confirmation.enabled=false
jb.privacy.policy.text=<!--999.999-->
ide.show.tips.on.startup.default.value=false
idea.trust.all.projects=true
EOF
  cat > "$SANDBOX/config/options/mcpServer.xml" <<EOF
<application>
  <component name="McpServerSettings">
    <option name="enableBraveMode" value="true" />
    <option name="enableMcpServer" value="true" />
    <option name="mcpServerPort" value="$PORT" />
  </component>
</application>
EOF
  seed_sample
  IDEA_PROPERTIES="$SANDBOX/idea.properties" nohup "$IDE/MacOS/idea" "$SAMPLE" > "$SANDBOX/stdout.log" 2>&1 &
  for _ in $(seq 1 90); do [ -n "$(sandbox_pid)" ] && break; sleep 1; done
  [ -n "$(sandbox_pid)" ] || { echo "Sandbox IDE did not open port $PORT. Log: $SANDBOX/log/idea.log"; exit 1; }
  for _ in 1 2 3 4 5 6; do sleep 1; done
  echo "Sandbox up on port $PORT. Marks: $(lines)"
}

scenario() {
  up
  expect "seeded" "m1:7..10:OPEN m2:15..16:OPEN"

  call '[["open_file_in_editor", {"filePath": "src/Payments.java"}], ["replace_text_in_file", {"pathInProject": "src/Payments.java", "oldText": "public class Payments {\n", "newText": "public class Payments {\n  // line added above the marks\n  // and another one\n", "replaceAll": false, "caseSensitive": true}]]' >/dev/null
  settle
  expect "IDE edit, 2 lines above both marks" "m1:9..12:OPEN m2:17..18:OPEN"

  # What a CLI agent does: edit the file on disk (a line on top, a rewrite inside m1), then resolve m1 in marks.json.
  sed -i '' '1s|^|// header added on disk\n|' "$FILE"
  sed -i '' 's|      System.out.println("suspect payment " + amountCents);|      LOG.warn("suspect payment {}", amountCents);|' "$FILE"
  python3 -I - "$(marks_file)" <<'EOF'
import json, sys
d = json.load(open(sys.argv[1]))
for m in d["marks"]:
    if m["id"] == "m1":
        m["status"], m["reply"], m["updatedAt"] = "DONE", "logs with LOG.warn now", "2026-10-22T15:20:00Z"
json.dump(d, open(sys.argv[1], "w"), indent=2)
EOF
  settle
  expect "AI disk edit + m1 DONE in marks.json" "m1:10..13:DONE m2:18..19:OPEN"

  call '[["refine_resolve_mark", {"id": "m2", "reply": "fee now uses integer math"}]]' >/dev/null
  settle
  expect "m2 resolved over MCP" "m1:10..13:DONE m2:18..19:DONE"

  local frames
  frames="$(grep -cE 'at net\.sthlabs\.refinemarks' "$SANDBOX/log/idea.log" || true)"
  if [ "$frames" = "0" ]; then echo "ok    no exception passes through plugin code"; else echo "FAIL  $frames stack frames in plugin code, see $SANDBOX/log/idea.log"; FAILED=1; fi

  echo
  if [ "$FAILED" = 0 ]; then echo "Smoke scenario passed. Sandbox still up: smoke/smoke.sh down"; else echo "Smoke scenario FAILED. Sandbox left up for a look."; fi
  exit "$FAILED"
}

case "${1:-}" in
  up) up ;;
  scenario) scenario ;;
  call) call "$2" ;;
  shot) call "[[\"harness_screenshot\", {\"path\": \"$(cd "$(dirname "$2")" && pwd)/$(basename "$2")\"}]]" ;;
  down) down ;;
  *) sed -n '2,13p' "$0"; exit 1 ;;
esac
