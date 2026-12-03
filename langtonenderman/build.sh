#!/usr/bin/env bash
# =====================================================================
#  LANGTON'S ENDERMAN - zero-setup builder for Linux / macOS
#  Finds or downloads Java 21, bootstraps Gradle, builds the mod,
#  and copies the jar into ./dist.  Needs: curl, unzip, tar.
# =====================================================================
set -euo pipefail
cd "$(dirname "$0")"

GRADLE_VERSION="8.10.2"
GRADLE_URL="https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"
BUILD_DIR=".build"
DIST_DIR="dist"

case "$(uname -s)" in
  Darwin) OS="mac" ;;
  *)      OS="linux" ;;
esac
case "$(uname -m)" in
  arm64|aarch64) ARCH="aarch64" ;;
  *)             ARCH="x64" ;;
esac
JDK_URL="https://api.adoptium.net/v3/binary/latest/21/ga/${OS}/${ARCH}/jdk/hotspot/normal/eclipse"

need() { command -v "$1" >/dev/null 2>&1 || { echo "[X] Missing required tool: $1"; exit 1; }; }
need curl
need unzip
need tar

mkdir -p "$BUILD_DIR" "$DIST_DIR"

echo "[1/3] Checking Java 21 (exact version required) ..."

# Reuse a JDK downloaded by a previous run of this script.
JDK_BIN="$(find "$BUILD_DIR/jdk" -maxdepth 4 -type f -name java 2>/dev/null | head -n1 || true)"
if [ -n "$JDK_BIN" ]; then
  JAVA_HOME="$(cd "$(dirname "$JDK_BIN")/.." && pwd)"
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
fi

MAJOR=0
if command -v java >/dev/null 2>&1; then
  MAJOR="$(java -version 2>&1 | head -n1 | sed -E 's/.*version "([0-9]+).*/\1/')"
  MAJOR="${MAJOR//[!0-9]/}"; MAJOR="${MAJOR:-0}"
fi

# Gradle 8.10.2 cannot run on Java 24/25 ("Unsupported class file major
# version 69") and NeoForge 1.21.1 targets Java 21 - so anything that is
# not EXACTLY 21 is ignored in favour of the bundled Temurin 21 below.
if [ "$MAJOR" != "21" ]; then
  if [ "$MAJOR" != "0" ]; then
    echo "      Found Java $MAJOR - need Java 21 exactly, ignoring it."
  fi
  echo "      Downloading Eclipse Temurin 21 (~190 MB, one time)..."
  mkdir -p "$BUILD_DIR/jdk"
  curl -fL "$JDK_URL" -o "$BUILD_DIR/jdk.tar.gz"
  tar -xzf "$BUILD_DIR/jdk.tar.gz" -C "$BUILD_DIR/jdk"
  JDK_BIN="$(find "$BUILD_DIR/jdk" -maxdepth 4 -type f -name java | head -n1)"
  if [ -z "$JDK_BIN" ]; then echo "[X] Could not unpack the JDK."; exit 1; fi
  JAVA_HOME="$(cd "$(dirname "$JDK_BIN")/.." && pwd)"
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
fi
echo "      $(java -version 2>&1 | head -n1)"

echo "[2/3] Preparing Gradle ${GRADLE_VERSION} ..."
if [ ! -x ./gradlew ]; then
  echo "      Wrapper missing - downloading Gradle (~130 MB, one time)..."
  curl -fL "$GRADLE_URL" -o "$BUILD_DIR/gradle.zip"
  unzip -q -o "$BUILD_DIR/gradle.zip" -d "$BUILD_DIR/gradle"
  rm -rf .gradle/configuration-cache
  "$BUILD_DIR/gradle/gradle-${GRADLE_VERSION}/bin/gradle" wrapper \
      --gradle-version "$GRADLE_VERSION" --distribution-type bin --no-configuration-cache
fi

echo "[3/3] Building the mod ..."
echo "      NeoForge and all libraries download on the first run."
echo "      Retrying automatically up to 3 times on flaky downloads."

GRADLE_OPTS_EXTRA="-Dorg.gradle.internal.http.socketTimeout=180000"
GRADLE_OPTS_EXTRA="$GRADLE_OPTS_EXTRA -Dorg.gradle.internal.http.connectionTimeout=180000"
GRADLE_OPTS_EXTRA="$GRADLE_OPTS_EXTRA -Dorg.gradle.internal.repository.max.retries=10"
GRADLE_OPTS_EXTRA="$GRADLE_OPTS_EXTRA -Dorg.gradle.internal.repository.initial.backoff=1000"

ATTEMPT=0
while :; do
  ATTEMPT=$((ATTEMPT + 1))
  echo "  ---- build attempt ${ATTEMPT} of 3 ----"
  if ./gradlew --no-daemon $GRADLE_OPTS_EXTRA build; then
    break
  fi
  if [ "$ATTEMPT" -ge 3 ]; then
    echo "[X] The Gradle build failed after 3 attempts. Scroll up for the real error."
    echo "    If it says 'Read timed out', run build.sh again - everything already"
    echo "    downloaded is kept, so the next run resumes where this one stopped."
    exit 1
  fi
  echo "    Attempt ${ATTEMPT} failed - waiting 15 s, then retrying..."
  sleep 15
done

rm -f "$DIST_DIR"/*.jar 2>/dev/null || true
shopt -s nullglob
for jar in build/libs/*.jar; do
  case "$jar" in *-sources.jar|*-javadoc.jar) continue ;; esac
  cp "$jar" "$DIST_DIR/"
  echo "  + $DIST_DIR/$(basename "$jar")"
done

echo
echo "BUILD SUCCESSFUL"
echo "Copy the jar from ./$DIST_DIR into your NeoForge 21.1.x mods folder."
echo "Then run:  /langton setspawn   and   /langton start"
