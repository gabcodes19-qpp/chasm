# Publishing a release

CHASM releases are built and signed by GitHub Actions.

## The key

A PKCS12 keystore (RSA 4096, alias `chasm`, valid 10,000 days) lives outside the repo, in
`~/.chasm-signing/chasm-release.jks`, with its password in the files beside it. A copy of the settings
sits in the project root as `keystore.properties`, which git ignores. `app/build.gradle.kts` reads that
file, or the `CHASM_KEYSTORE_FILE`, `CHASM_KEYSTORE_PASSWORD`, `CHASM_KEY_ALIAS` and
`CHASM_KEY_PASSWORD` environment variables. With neither, the release APK is built unsigned.

The same keystore is stored in the repository's Actions secrets (`CHASM_KEYSTORE_BASE64`,
`CHASM_KEYSTORE_PASSWORD`, `CHASM_KEY_ALIAS`, `CHASM_KEY_PASSWORD`), so every release from
`.github/workflows/release.yml` carries the same certificate. Its SHA-256 fingerprint is
`40a771ca4c08b39641cdb3871e2d44ddfbb8878c57e439fbc7f6c241d4b53979` (`CN=Gab`).

**Back the keystore up** (a password manager and an offline copy). Every release must be signed with
it: an APK signed with a different key can't install over an existing CHASM.

## Steps

1. Raise `versionName`, and `versionCode` as `major * 1,000,000 + minor * 1,000 + patch`.
2. Commit the change on `main`.
3. Tag the commit `v<versionName>` and push the tag:
   `git tag -a v3.2.0 -m "CHASM 3.2.0" && git push origin v3.2.0`.
4. The workflow checks that the tag matches `versionName`, builds the signed
   `CHASM.v<versionName>.apk`, verifies its certificate, uploads it as a build artifact, and publishes
   a GitHub Release with the APK attached. No manual APK upload is needed.
5. Every installed CHASM checks `gabcodes19-qpp/chasm`'s latest release shortly after launch; a higher
   `v<versionName>` is offered in the update sheet and installs because it is signed with this key.

A `workflow_dispatch` run builds and uploads the signed APK as an artifact without publishing a
release. Never commit APKs or the keystore.

## The website

`site/` still holds AETHER's original marketing site and is not part of the CHASM app. Don't host APKs
there; releases live on GitHub.
