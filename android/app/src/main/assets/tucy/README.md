# Bundled Tucy tokenizer

`tokenizer.json.gz` is the Tucy A Chat phone package
`tokenizer.json` (staging package 2026-12-29), gzipped.
Uncompressed: 17,077,484 bytes, sha256
623c34567aebb18582765289fbe23d901c62704d6518d71866e0e58db892b5b7.

It is bundled so a lone `.sdt` model file loads from the
normal model list without package sidecars beside it. A
`tokenizer.json` beside the model file still wins.

Packaging note: AAPT decompresses `.gz` assets and strips
the suffix, so inside the APK this file is
`assets/tucy/tokenizer.json` (raw, 17,077,484 bytes), not
`tokenizer.json.gz`. Code must open the packaged name;
opening the `.gz` name failed on the phone on 2027-01-01
with "Tucy's tokenizer file is missing" although the
tokenizer was bundled. `TucyChatRunner.bundledTokenizer`
lists the packaged asset names and accepts either shape,
and CI asserts the packaged name in the APK.
