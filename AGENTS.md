# AGENTS.md

- Read README.md first: protocol, build and the version rule.
- **Versioning:** `0.YYMMDD.N` from git at build time (`tools/build-version.sh`, Agent-Teams
  `general/rules/versioning.md`). A change never edits `versionCode`/`versionName`;
  `version.properties` is edited only when a build is prepared for users. The major stays 0 until the
  maintainer declares a release.
- No addresses, MAC addresses, serials or Wi-Fi names in commits; tests use 192.168.1.50 and 12:34:56:ab:cd:ef.
