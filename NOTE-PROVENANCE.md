# Source provenance

This repository is a **snapshot of the current source tree only** — it has no prior git history.

- Source: the private repository `novyra-apps/power-pitch-private` (kept private because its history contains a signing-keystore password).
- Snapshot taken: 2026-12-28, from that repository's `main` at commit `f655f23` (v0.43).
- Changed for publication: the hard-coded default keystore password was removed from `build.sh` and `README.md`. Signing now requires `PP_KEYSTORE_PASS` to be set; there is no default.
- The signing keystore and built APKs are not in this repository and never were.

Everything else is the owner's code, unchanged.
