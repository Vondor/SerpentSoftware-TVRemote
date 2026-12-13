#!/bin/sh
# Prints this build's version as "<name> <code>", for example "0.261213.2 261213002".
#
# The standard for every product (Agent-Teams general/rules/versioning.md): <major>.YYMMDD.N, where
# YYMMDD is the UTC date of the commit the build comes from and N its place among that day's commits on
# the first-parent line (from 0). Worked out from git at build time, never typed by hand. A build that
# is not from a clean main says so with "-dev". Without git (a source archive) the values in
# version.properties are used; only the pull request that prepares a build for users edits that file.
#
# versionCode = YYMMDD * 1000 + N, so every new build installs over the last one.
set -eu
cd "$(dirname "$0")/.."
MAJOR=0
MAIN=main

if ! git rev-parse --verify -q HEAD >/dev/null 2>&1; then
    name=$(sed -n 's/^versionName=//p' version.properties)
    code=$(sed -n 's/^versionCode=//p' version.properties)
    echo "$name $code"
    exit 0
fi

day=$(TZ=UTC git log -1 --format=%cd --date=format-local:%y%m%d HEAD)
count=$(TZ=UTC git log --first-parent --format=%cd --date=format-local:%y%m%d HEAD | grep -c "^$day\$" || true)
n=$((count - 1))
name="$MAJOR.$day.$n"
code=$((day * 1000 + n))  # YY is 10..99 until 2100, so no leading zero

branch=$(git rev-parse --abbrev-ref HEAD)
if [ "$branch" != "$MAIN" ] || [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    name="$name-dev"
fi
echo "$name $code"
