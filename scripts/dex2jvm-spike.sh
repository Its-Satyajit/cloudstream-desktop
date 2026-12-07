#!/usr/bin/env bash
set -euo pipefail

# Experimental DEX-to-JVM spike (reproducible).
# NOT a production feature. Requires: JDK 21, python3, git, curl, unzip.
# Usage: bash scripts/dex2jvm-spike.sh [workdir]

WORKDIR="${1:-/tmp/cs-dex2jvm-spike}"
DEX2JVM_DIR="$WORKDIR/dex2jvm"
ART_DIR="$WORKDIR/artifacts"
OUT_DIR="$WORKDIR/out"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

mkdir -p "$ART_DIR" "$OUT_DIR"

echo "== dex2jvm =="
if [ ! -d "$DEX2JVM_DIR" ]; then
  git clone --depth 1 https://github.com/kksimp/dex2jvm.git "$DEX2JVM_DIR"
fi
(cd "$DEX2JVM_DIR" && bash build.sh >/dev/null)
DEX2JVM_JAR="$DEX2JVM_DIR/build/dex2jvm.jar"

echo "== download official extensions =="
MANIFEST_URL="https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json"
PLUGINS_URL=$(curl -fsSL "$MANIFEST_URL" | python3 -c 'import sys,json; print(json.load(sys.stdin)["pluginLists"][0])')
curl -fsSL "$PLUGINS_URL" > "$ART_DIR/plugins.json"

python3 - <<'PY' "$ART_DIR/plugins.json" "$ART_DIR"
import json,sys,urllib.request,hashlib,os
plugins=json.load(open(sys.argv[1]))
out=sys.argv[2]
want={"DailymotionProvider","InternetArchiveProvider"}
for p in plugins:
    if p.get("internalName") in want:
        for key,name in [("url", p["internalName"]+".cs3"),("jarUrl", p["internalName"]+".jar")]:
            url=p[key]; path=os.path.join(out,name)
            data=urllib.request.urlopen(url).read()
            sha=hashlib.sha256(data).hexdigest()
            open(path,'wb').write(data)
            print(name, len(data), sha)
PY

echo "== convert .cs3 (classes.dex) =="
for name in DailymotionProvider InternetArchiveProvider; do
  unzip -p "$ART_DIR/$name.cs3" classes.dex > "$ART_DIR/$name.classes.dex"
  java -jar "$DEX2JVM_JAR" "$ART_DIR/$name.classes.dex" "$OUT_DIR/$name.dex2jvm.jar"
done

echo "== compare class inventories =="
python3 "$REPO_ROOT/scripts/dex2jvm_spike_compare.py" "$ART_DIR/DailymotionProvider.jar" "$OUT_DIR/DailymotionProvider.dex2jvm.jar" "$ART_DIR/DailymotionProvider.cs3"
python3 "$REPO_ROOT/scripts/dex2jvm_spike_compare.py" "$ART_DIR/InternetArchiveProvider.jar" "$OUT_DIR/InternetArchiveProvider.dex2jvm.jar" "$ART_DIR/InternetArchiveProvider.cs3"

echo "== execution smoke (requires built desktop installDist classpath) =="
echo "Run: ./gradlew :desktopApp:installDist  (from repo root) then:"
echo "CP=\$(ls $REPO_ROOT/desktopApp/build/install/desktopApp/lib/*.jar | tr '\\n' ':')"
echo "kotlin -cp \"\$CP\" scripts/dex2jvm-spike-run.kt  (or use python harness below)"
