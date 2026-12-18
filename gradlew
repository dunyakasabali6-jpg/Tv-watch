#!/usr/bin/env sh
set -eu
VERSION="9.6.0"
DIST_NAME="gradle-${VERSION}-bin"
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/${DIST_NAME}/bootstrap"
GRADLE_HOME="${BASE}/gradle-${VERSION}"
if [ ! -x "${GRADLE_HOME}/bin/gradle" ]; then
  mkdir -p "${BASE}"
  ZIP="${BASE}/${DIST_NAME}.zip"
  if [ ! -f "${ZIP}" ]; then
    if command -v curl >/dev/null 2>&1; then
      curl -fL --retry 3 "https://services.gradle.org/distributions/${DIST_NAME}.zip" -o "${ZIP}"
    elif command -v wget >/dev/null 2>&1; then
      wget -O "${ZIP}" "https://services.gradle.org/distributions/${DIST_NAME}.zip"
    else
      echo "curl or wget is required to download Gradle ${VERSION}" >&2
      exit 1
    fi
  fi
  unzip -q -o "${ZIP}" -d "${BASE}"
fi
exec "${GRADLE_HOME}/bin/gradle" "$@"
