#!/usr/bin/env bash
# Builds the plugin without Gradle: compiles with the Kotlin compiler bundled in IntelliJ,
# against the installed IDE's own jars, and packs an "Install Plugin from Disk" zip.
#
#   ./build.sh          build build/refine-marks-<version>.zip
#   ./build.sh test     build, then run the self checks
#   ./build.sh install  build, then copy the zip into the IDE's plugins folder (restart IntelliJ after)
#   ./build.sh skill    copy the /refine skill into ~/.claude/skills/refine
set -euo pipefail
cd "$(dirname "$0")"

IDE="${IDE_HOME:-/Applications/IntelliJ IDEA.app/Contents}"
JBR="$IDE/jbr/Contents/Home"
KOTLINC="$IDE/plugins/Kotlin/kotlinc/bin/kotlinc"
VERSION="$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' src/main/resources/META-INF/plugin.xml)"
ZIP="build/refine-marks-$VERSION.zip"

classpath() {
  find "$IDE/lib" "$IDE/plugins/terminal/lib" "$IDE/plugins/mcpserver/lib" -name '*.jar' | tr '\n' ':'
}

build() {
  rm -rf build
  mkdir -p build/classes build/dist/refine-marks/lib
  echo "Compiling with $(JAVA_HOME="$JBR" "$KOTLINC" -version 2>&1 | tail -1)"
  JAVA_HOME="$JBR" "$KOTLINC" -jvm-target 21 -jdk-home "$JBR" -no-stdlib -no-reflect \
    -cp "$(classpath)" -d build/classes src/main/kotlin 2>&1 | grep -v '^warning: the JDK' || true
  [ -f build/classes/net/sthlabs/refinemarks/core/RefineMark.class ] || { echo "Compile failed"; exit 1; }
  cp -R src/main/resources/. build/classes/
  (cd build/classes && zip -qr ../dist/refine-marks/lib/refine-marks.jar .)
  (cd build/dist && zip -qr "../refine-marks-$VERSION.zip" refine-marks)
  echo "Built $ZIP"
}

selfcheck() {
  mkdir -p build/test-classes
  local cp="build/classes:$IDE/lib/util-8.jar:$IDE/lib/module-intellij.libraries.gson.jar"
  JAVA_HOME="$JBR" "$KOTLINC" -jvm-target 21 -jdk-home "$JBR" -no-stdlib -no-reflect \
    -cp "$cp" -d build/test-classes src/test/kotlin 2>&1 | grep -v '^warning: the JDK' || true
  "$JBR/bin/java" -cp "build/test-classes:$cp" net.sthlabs.refinemarks.core.SelfCheckKt
}

install() {
  local plugins
  plugins="$(ls -d "$HOME/Library/Application Support/JetBrains/IntelliJIdea"* | sort | tail -1)/plugins"
  rm -rf "$plugins/refine-marks"
  unzip -q "$ZIP" -d "$plugins"
  echo "Installed into $plugins/refine-marks. Restart IntelliJ."
}

skill() {
  mkdir -p "$HOME/.claude/skills/refine"
  cp claude/skills/refine/SKILL.md "$HOME/.claude/skills/refine/SKILL.md"
  echo "Installed the /refine skill into $HOME/.claude/skills/refine"
}

[ "${1:-}" = skill ] && { skill; exit 0; }
build
case "${1:-}" in
  test) selfcheck ;;
  install) install ;;
esac
