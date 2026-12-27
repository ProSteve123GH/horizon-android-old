# The registry index and `.hpack`

The registry index reference lives in the modding book: [the registry index and `.hpack`](../modding/src/reference/registry-index.md).

Horizon's launcher and website find `index.json` through the registry list at
`https://dl.playhorizon.dev/dist/registry.json`, a signed list (format 2, role `registry`)
that pins `index.json` by SHA-256 and size; the index is fetched from
`https://dl.playhorizon.dev/mods/objects/<sha256>`. A reader that cannot use the list falls
back to the legacy `https://horizon-rust.github.io/horizon-mods/index.json`.
