# Paste

Android file picker entry that returns what's on your clipboard. Show up in any "choose file" dialog as "Paste".

- No permissions, no network, no logging, no dependencies.
- Clipboard files (content:// URIs, e.g. a copied image) pass through with a read grant.
- Copied text/HTML becomes a temporary `clipboard.txt` / `clipboard.html` (cache files deleted after 1 hour).
- Respects the caller's MIME filter and multi-select.
- Handles GET_CONTENT and OPEN_DOCUMENT.

Build: `gradle :app:assembleDebug` (or grab the APK from the Actions artifact). Inspired by Evidlo/pastefromclipboard, rewritten from scratch.

## Install

Download `paste-<version>.apk` from the latest release, check it against the `.sha256` file, and sideload it. Releases are signed with a fixed key, so updates install over older versions.
