#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$ROOT"
mvn -DskipTests package dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/agent-dependencies
STAGE="$ROOT/target/agent-fat"
rm -rf "$STAGE"
mkdir -p "$STAGE"
for dependency in "$ROOT"/target/agent-dependencies/*.jar; do
    (cd "$STAGE" && jar xf "$dependency")
done
rm -f "$STAGE/META-INF/MANIFEST.MF" "$STAGE/META-INF/INDEX.LIST"
jar uf "$ROOT/target/launchwrapper-java-agent-1.0.2.jar" -C "$STAGE" .
printf 'Built %s\n' "$ROOT/target/launchwrapper-java-agent-1.0.2.jar"
