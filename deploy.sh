#!/bin/bash
# Deploy spring-session-data-arcus to Maven Central.
#
# Credentials (Central Publisher Portal user token) are read from one of the followings.
#   - ORG_GRADLE_PROJECT_sonatypeUsername, ORG_GRADLE_PROJECT_sonatypePassword env variables
#   - sonatypeUsername, sonatypePassword in ~/.gradle/gradle.properties
#   - <server> whose id is ossrh in ~/.m2/settings.xml (same as arcus-java-client)
# Artifacts are signed with the default key of the local gpg command.
set -euo pipefail
cd "$(dirname "$0")"

export GPG_TTY=$(tty || true)

if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  export JAVA_HOME=$(/usr/libexec/java_home -v 17)
fi

if [ -z "${ORG_GRADLE_PROJECT_sonatypeUsername:-}" ] && [ -f ~/.m2/settings.xml ] \
    && ! grep -qs '^sonatypeUsername' ~/.gradle/gradle.properties; then
  read_ossrh() {
    python3 -I - "$1" <<'PY'
import os, sys, xml.etree.ElementTree as ET
root = ET.parse(os.path.expanduser('~/.m2/settings.xml')).getroot()
ns = {'m': root.tag[1:].split('}')[0]} if root.tag.startswith('{') else {'m': ''}
p = 'm:' if ns['m'] else ''
for server in root.iterfind(f'.//{p}servers/{p}server', ns):
    if server.findtext(f'{p}id', namespaces=ns) == 'ossrh':
        print(server.findtext(f'{p}{sys.argv[1]}', namespaces=ns) or '')
PY
  }
  export ORG_GRADLE_PROJECT_sonatypeUsername=$(read_ossrh username)
  export ORG_GRADLE_PROJECT_sonatypePassword=$(read_ossrh password)
fi

./gradlew clean \
  :spring-session-data-arcus:test \
  :spring-session-data-arcus:publishToSonatype \
  closeAndReleaseSonatypeStagingRepository \
  -Psigning.gnupg.executable=gpg \
  "$@"
