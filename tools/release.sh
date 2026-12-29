#!/bin/sh
# Build what a release holds, in build/release: the APK, signed with the key that signing.local.properties names, the source of the
# GPL programs in it, and their checksums. Everything else has to be built already, see README.md.   NDK=PATH tools/release.sh
set -eu
cd "$(dirname "$0")/.."; to=build/release; rm -rf $to; mkdir -p $to
[ -f signing.local.properties ] || { echo "There is no signing.local.properties, so the APK could not replace an earlier release."; exit 1; }
# In a container, because the server holds the path of the folder that it was built in.
docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/palmwright -w /palmwright/server oven/bun:1.4.4 bun build.ts arm64
native/build.sh > /dev/null
# Where the model lies on the phone of whoever builds this is nobody else's business.
[ -f local.properties ] && mv local.properties build/local.properties.aside; trap '[ -f build/local.properties.aside ] && mv build/local.properties.aside local.properties' EXIT
${GRADLE:-./gradlew} -q :app:assembleArm64Release --console=plain
version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
cp app/build/outputs/apk/arm64/release/app-arm64-release.apk "$to/palmwright-$version.apk"
python3 tools/sources.py; cp build/gpl-sources.tar $to/
(cd $to && sha256sum ./* | sed 's#\./##' > SHA256SUMS); ls -la $to
if unzip -p "$to/palmwright-$version.apk" 'lib/*' | grep -qa -e "$HOME" -e "$(git config user.email)"; then echo "The APK holds something of this computer."; exit 1; fi
