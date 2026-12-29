#!/bin/bash

# Builds Electric Eel Bridge (bridge/) for Android TV and Fire TV, and uploads both to the "latest" release under names that never
# change. ATVBridgePresenter and AmazonBridgePresenter download them from there:
#   https://github.com/cygnusx-1-org/electriceel/releases/download/latest/ElectricEel_ATV_Bridge.apk
#   https://github.com/cygnusx-1-org/electriceel/releases/download/latest/ElectricEel_FireTV_Bridge.apk
# Separate from the app's releases: scripts/release-github.sh only replaces its own APKs on "latest", so these stay.
# Raise versionCode in bridge/build.gradle first, or the new build won't install over the last one.

GITHUB_REPO="cygnusx-1-org/electriceel"
LATEST_TAG="latest"
BRIDGE_DIR="bridge"
APK_DIR="${BRIDGE_DIR}/build/outputs/apk"

# Flavor (bridge/build.gradle) -> its release asset
declare -A ASSETS=(
  ["androidtv"]="ElectricEel_ATV_Bridge.apk"
  ["firetv"]="ElectricEel_FireTV_Bridge.apk"
)

# The bridge is signed with the app's key, which is how the app tells it from another bridge (BridgePresenter#isOldApkInstalled).
# Without keystore.properties, Gradle builds unsigned APKs.
if [ ! -f keystore.properties ]; then
  echo "Error: keystore.properties not found. The bridge must be signed with the app's key."
  exit 1
fi

# The APK names carry no commit, so build only bridge/ as git has it
if [ -n "$(git status --porcelain -- "${BRIDGE_DIR}")" ]; then
  echo "Error: ${BRIDGE_DIR}/ differs from git, so the APKs would not match its source."
  git status --short -- "${BRIDGE_DIR}"
  exit 1
fi

# scripts/release-github.sh creates it, published before every versioned release (see there)
if ! gh release view "${LATEST_TAG}" --repo "${GITHUB_REPO}" > /dev/null 2>&1; then
  echo "Error: there's no ${LATEST_TAG} release yet. scripts/release-github.sh creates it."
  exit 1
fi

./gradlew :bridge:assembleAndroidtvRelease :bridge:assembleFiretvRelease || exit 1

UPLOAD_DIR=$(mktemp -d) || exit 1
trap 'rm -rf "${UPLOAD_DIR}"' EXIT

for FLAVOR in "${!ASSETS[@]}"; do
  # Unsigned, it would be bridge-<flavor>-release-unsigned.apk
  APK="${APK_DIR}/${FLAVOR}/release/bridge-${FLAVOR}-release.apk"

  if [ ! -f "${APK}" ]; then
    echo "Error: ${APK} was not built."
    exit 1
  fi

  # A release asset is named after the file it was uploaded from
  cp "${APK}" "${UPLOAD_DIR}/${ASSETS[${FLAVOR}]}" || exit 1
done

# --clobber deletes the old asset before uploading the new one, so each link 404s for the seconds its upload takes
if ! gh release upload "${LATEST_TAG}" "${UPLOAD_DIR}"/*.apk --repo "${GITHUB_REPO}" --clobber; then
  echo "Error: could not upload the bridge APKs to the ${LATEST_TAG} release."
  exit 1
fi

for FLAVOR in "${!ASSETS[@]}"; do
  echo "Uploaded https://github.com/${GITHUB_REPO}/releases/download/${LATEST_TAG}/${ASSETS[${FLAVOR}]}"
done
