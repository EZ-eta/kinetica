# tinyasr, as Kinetica ships it

`src/`, `include/`, `Cargo.toml` and `LICENSE` are an unchanged copy of
[dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) at commit
`82df8aaa266baacd80f54f80459028dd24e55b31` (library version 10), Apache-2.0.
Kinetica adds only `rust-toolchain.toml`, `Cargo.lock` and this note.

It is copied rather than fetched because the build must run offline and
reproduce, and the upstream repository also carries about 1.3 GB of models
that a submodule or git dependency would download. tinyasr has no
dependencies of its own.

The speech models are not here and not in the APK: the user downloads them
in a browser and picks the files in Settings > Voice input.

To update: copy the same four items from a newer commit, change the commit
above, and check `tinyasr_version()` against the `version` of the models in
the upstream `models.json` (see `SpeechPacks.LIBRARY_VERSION`).
