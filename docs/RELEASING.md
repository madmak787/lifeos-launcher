# Releasing

## One-time: create the release key

```bash
./scripts/make-keystore.sh ~/lifeos-release.jks
```

Then add four repository secrets (Settings → Secrets and variables → Actions), or with the GitHub CLI:

```bash
base64 -w0 ~/lifeos-release.jks | gh secret set LIFEOS_KEYSTORE_BASE64
gh secret set LIFEOS_KEYSTORE_PASSWORD
gh secret set LIFEOS_KEY_ALIAS --body lifeos
gh secret set LIFEOS_KEY_PASSWORD
```

Back up the `.jks` file and password somewhere safe. If you lose them, existing users can't update — they would have to uninstall and reinstall.

Without these secrets CI still builds, but with the debug key; good for testing, not for a public release.

## Every release

Put the new version in the `VERSION` file and push to `main`:

```bash
echo 1.1.0 > VERSION
git commit -am "Release 1.1.0" && git push
```

When `main` holds a version that has no `v<version>` tag yet, CI creates the tag and the release. Pushing a tag `vX.Y.Z` yourself works too. A release is only published when the release key is present, so a debug-signed APK can never become a release.

The workflow builds the APK, fails if `INTERNET` shows up in its permissions, verifies the signature, and publishes a GitHub Release with:

- `LifeOS-Launcher.apk` (stable name, so `/releases/latest/download/LifeOS-Launcher.apk` always works)
- `LifeOS-Launcher-<version>.apk`
- `SHA256SUMS.txt`
- release notes listing the permissions and signing certificate

Pushes to `main` and pull requests build a test APK you can download from the workflow run's artifacts.
