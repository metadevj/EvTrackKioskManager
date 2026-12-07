# Rule: privacy

- Logs carry counts, sizes, outcomes, versions and types, never a credential, token, signed URL (ARCS CloudFront
  `Signature=`/`Key-Pair-Id=`), licence, key, serial or full URL with a query. This holds in tests, debug output and
  run notes too.
- The ARCS licence JWT holds a private key: `local.properties` only, never logged, never in git.
- Kiosk logs shared in issues or chat have signed URLs and keys redacted first.
