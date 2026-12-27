# Third-Party Notices

## Keyline Icons

The icons in `android/app/src/main/res/drawable/ic_keyline_*.xml` are
converted from Keyline Icons (stroke style, rounded, 2px, 24x24 grid),
`icons/stroke/*.svg`, by `android/tools/convert-keyline.py`. The conversion
rewrites the SVG into Android VectorDrawable XML: `path d` is copied verbatim
into `android:pathData`, and the output stroke width is 1.25 (the source
set is 2; thinned in two 2026-12-12 weight rounds, 2 -> 1.5 -> 1.25,
because the user found the lines too thick) with round caps/joins,
and the colour is the theme attribute `?android:attr/colorControlNormal`
(the source uses `stroke="currentColor"`). No converted icon artwork was
redrawn.

Two files are NOT converted. `ic_keyline_circle_ban.xml` is hand-drawn
by this project in Keyline style (24x24, stroke 1.25, round caps/joins):
a circle with a diagonal slash, the prohibited/ban mark used for Unload
in the model picker, because the Keyline stroke set has no ban icon.
It is our own drawing, not Keyline source material, so it is not
covered by the MIT notice below and is not in the converted list.
`ic_keyline_mic_wide.xml` is hand-drawn by
this project in Keyline style (24x24, stroke 1.25, round caps/joins) from
a reference image the user supplied, because the Keyline stroke mic
is visibly skinnier (6x12-unit capsule) than the reference (wider
capsule, shorter stem, thicker base). It is our own drawing, not
Keyline source material, so it is not covered by the MIT notice
below and is not in the converted list. The old converted
`ic_keyline_mic.xml` stays in the tree, unused, because the
converter regenerates it from the source set.

Keyline Icons is distributed under the MIT License, reproduced in full below:

```
MIT License

Copyright (c) 2026 Keyline Icons

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Converted icons (122)

- `activity`
- `arrow-down-to-line`
- `arrow-left`
- `arrow-right`
- `arrow-up`
- `arrow-up-down`
- `award`
- `badge-check`
- `battery-medium`
- `bin`
- `bluetooth`
- `bot`
- `bot-message`
- `brain`
- `camera`
- `chart-scatter`
- `check`
- `chevron-down`
- `chevron-right`
- `circle-check`
- `circle-dashed`
- `circle-plus`
- `circle-stop`
- `circuit-board`
- `clipboard-copy`
- `cloud-download`
- `code`
- `compass`
- `copy`
- `cpu`
- `download`
- `eye`
- `file-search`
- `file-text`
- `files`
- `filter`
- `folder`
- `folder-open`
- `folder-plus`
- `folder-tree`
- `gauge`
- `git-branch`
- `globe`
- `grid-2x2`
- `hard-drive`
- `history`
- `image`
- `image-plus`
- `info`
- `key`
- `key-round`
- `keyboard`
- `list`
- `list-filter`
- `list-nested`
- `list-sort`
- `loader-circle`
- `maximize`
- `menu`
- `message`
- `message-circle`
- `message-sparkles`
- `message-square`
- `message-square-plus`
- `mic`
- `mic-off`
- `monitor`
- `moon`
- `more-horizontal`
- `more-vertical`
- `package`
- `palette`
- `panel-left`
- `paperclip`
- `pause`
- `pen`
- `pen-line`
- `pin`
- `play`
- `plug`
- `plug-zap`
- `plus`
- `puzzle`
- `refresh-cw`
- `reply`
- `rocket`
- `rotate-ccw`
- `router`
- `scan`
- `scan-search`
- `search`
- `send`
- `send-horizontal`
- `server`
- `server-off`
- `settings`
- `share`
- `shield`
- `shield-alert`
- `shield-check`
- `sliders-horizontal`
- `smartphone`
- `sparkles`
- `square`
- `square-arrow-out-up-right`
- `sun`
- `sun-moon`
- `terminal`
- `thermometer`
- `thermometer-sun`
- `triangle-alert`
- `trophy`
- `upload`
- `user-cog`
- `users`
- `video`
- `volume`
- `volume-x`
- `wifi`
- `wrench`
- `x`
- `zap`

## Poppins

The body and display typefaces (`android/app/src/main/res/font/poppins_*.ttf`)
are the Poppins static fonts (`Poppins-<Weight>.ttf`, Thin 100 … Black 900),
downloaded from the google/fonts repository (`ofl/poppins`) on 2026-12-11. No
modification was made to the files.

Poppins is distributed under the SIL Open Font License, Version 1.1, reproduced
in full below:

```
Copyright 2020 The Poppins Project Authors (https://github.com/itfoundry/Poppins)

This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at:
http://scripts.sil.org/OFL


-----------------------------------------------------------
SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
-----------------------------------------------------------

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide
development of collaborative font projects, to support the font creation
efforts of academic and linguistic communities, and to provide a free and
open framework in which fonts may be shared and improved in partnership
with others.

The OFL allows the licensed fonts to be used, studied, modified and
redistributed freely as long as they are not sold by themselves. The
fonts, including any derivative works, can be bundled, embedded,
redistributed and/or sold with any software provided that any reserved
names are not used by derivative works. The fonts and derivatives,
however, cannot be released under any other type of license. The
requirement for fonts to remain under this license does not apply
to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright
Holder(s) under this license and clearly marked as such. This may
include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the
copyright statement(s).

"Original Version" refers to the collection of Font Software components as
distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting,
or substituting -- in part or in whole -- any of the components of the
Original Version, by changing formats or by porting the Font Software to a
new environment.

"Author" refers to any designer, engineer, programmer, technical
writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining
a copy of the Font Software, to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components,
in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled,
redistributed and/or sold with any software, provided that each copy
contains the above copyright notice and this license. These can be
included either as stand-alone text files, human-readable headers or
in the appropriate machine-readable metadata fields within text or
binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font
Name(s) unless explicit written permission is granted by the corresponding
Copyright Holder. This restriction only applies to the primary font name as
presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font
Software shall not be used to promote, endorse or advertise any
Modified Version, except to acknowledge the contribution(s) of the
Copyright Holder(s) and the Author(s) or with their explicit written
permission.

5) The Font Software, modified or unmodified, in part or in whole,
must be distributed entirely under this license, and must not be
distributed under any other license. The requirement for fonts to
remain under this license does not apply to any document created
using the Font Software.

TERMINATION
This license becomes null and void if any of the above conditions are
not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT
OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE
COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL
DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF OR IN CONNECTION WITH THE FONT SOFTWARE OR THE USE OR
OTHER DEALINGS IN THE FONT SOFTWARE.
```

## Maker brand icons (model list / chat pill)

Small brand marks shown next to model names purely to identify each
model's maker (nominative use). Each mark is the trademark of its
owner; no endorsement is implied. Fetched 2026-12-12:

- Qwen, Meta, Mistral AI, DeepSeek, NVIDIA, Hugging Face — vector
  paths from Simple Icons (https://simpleicons.org, CC0 1.0 icon
  set; the underlying marks remain their owners' trademarks),
  converted to Android vector drawables (`ic_maker_*.xml`).
- Liquid AI, Prism ML, Microsoft — the makers' own official
  organisation avatars from Hugging Face
  (huggingface.co/LiquidAI, /prism-ml, /microsoft),
  resized to 96 px PNG (`ic_maker_*.png`). Microsoft is
  not in Simple Icons (brand-policy removal), hence the avatar.
- IBM — the eight-bar wordmark without a backing square, from
  Wikimedia Commons (File:IBM logo.svg, public-domain text logo;
  the mark remains IBM's trademark), converted to an Android
  vector drawable (`ic_maker_ibm.xml`, registered-sign dropped).
- Expanded 2026-12-12 to open-weight makers and finetuners.
  Vector paths from Simple Icons (CC0 1.0 set, converted to
  `ic_maker_*.xml`, brand colour kept): Moonshot AI, MiniMax, Baidu, Tencent, ByteDance, Databricks, Snowflake, Apple, Samsung, LG AI Research, NAVER, Kakao, Xiaomi.
  The makers'/finetuners' own official Hugging Face organisation
  or user avatars, resized to 96 px PNG (`ic_maker_*.png`):
  Dolphin (huggingface.co/dphn), Nous Research (huggingface.co/NousResearch), Teknium (huggingface.co/teknium), OpenChat (huggingface.co/openchat), Allen AI (huggingface.co/allenai), EleutherAI (huggingface.co/EleutherAI), Stability AI (huggingface.co/stabilityai), TII (huggingface.co/tiiuae), Cohere (huggingface.co/CohereLabs), xAI (huggingface.co/xai-org), Zhipu AI (huggingface.co/zai-org), 01.AI (huggingface.co/01-ai), InternLM (huggingface.co/internlm), OpenBMB (huggingface.co/openbmb), WizardLM (huggingface.co/WizardLM), LMSYS (huggingface.co/lmsys), Unsloth (huggingface.co/unsloth), Arcee AI (huggingface.co/arcee-ai), Sakana AI (huggingface.co/SakanaAI), Reka AI (huggingface.co/RekaAI), AI21 (huggingface.co/ai21labs), Upstage (huggingface.co/upstage), Writer (huggingface.co/Writer), Gryphe (huggingface.co/Gryphe), Sao10K (huggingface.co/Sao10K), NeverSleep (huggingface.co/NeverSleep), Undi95 (huggingface.co/Undi95), DavidAU (huggingface.co/DavidAU), OpenOrca (huggingface.co/Open-Orca), Pygmalion (huggingface.co/PygmalionAI), bartowski (huggingface.co/bartowski), TheBloke (huggingface.co/TheBloke), Nexa AI (huggingface.co/NexaAI), Berkeley Nest (huggingface.co/berkeley-nest), OpenAI (huggingface.co/openai), H2O.ai (huggingface.co/h2oai), Deci AI (huggingface.co/Deci), JetBrains (huggingface.co/JetBrains), Salesforce (huggingface.co/Salesforce), BigCode (huggingface.co/bigcode), TNG (huggingface.co/tngtech), StepFun (huggingface.co/stepfun-ai), Skywork (huggingface.co/Skywork), Meituan LongCat (huggingface.co/meituan-longcat), inclusionAI (huggingface.co/inclusionAI), Swiss AI (huggingface.co/swiss-ai), UTTER (huggingface.co/utter-project), AI Singapore (huggingface.co/aisingapore), KoboldAI (huggingface.co/KoboldAI), Infermatic (huggingface.co/Infermatic), Alignment Lab (huggingface.co/AlignmentLab-AI), BeaverAI (huggingface.co/BeaverAI), Lewdiculous (huggingface.co/Lewdiculous), Prime Intellect (huggingface.co/PrimeIntellect), QCRI (huggingface.co/QCRI), SILMA AI (huggingface.co/silma-ai), Rakuten (huggingface.co/Rakuten), SB Intuitions (huggingface.co/sbintuitions), SK Telecom (huggingface.co/skt), ServiceNow (huggingface.co/ServiceNow), OpenGVLab (huggingface.co/OpenGVLab), Poolside (huggingface.co/poolside), Reflection (huggingface.co/reflection), Thinking Machines (huggingface.co/thinkingmachines).
  Added 2026-12-14 from the Artificial Analysis open-source list
  cross-check, same official-HF-avatar route: Amazon
  (huggingface.co/amazon), Institute of Foundation Models / MBZUAI
  K2 Horizon (huggingface.co/ifm), Aleph Alpha
  (huggingface.co/Aleph-Alpha), AMD (huggingface.co/AMD),
  Cloudflare (huggingface.co/cloudflare), Krafton
  (huggingface.co/KRAFTON), Moondream (huggingface.co/moondream),
  Motif Technologies (huggingface.co/Motif-Technologies), Nanbeige
  (huggingface.co/Nanbeige), Nex AGI (huggingface.co/nex-agi),
  Sarvam AI (huggingface.co/sarvamai), SenseTime
  (huggingface.co/SenseTime), XingChen AGI
  (huggingface.co/XingChen-AGI), Zyphra (huggingface.co/zyphra).
  Voltron (Akahsizrr's LFM3 finetune family, added
  2026-12-15) has no verified brand mark — the author's
  Hugging Face avatar is a personal photo — so it shows
  the generic robot mark, never an invented logo.
  No mark is shown where no real logo could be verified
  (generated identicon/gravatar avatars do not count); those
  makers fall back to the generic robot mark.
- Chip maker marks in the Hardware Processor card (MediaTek,
  Snapdragon, Samsung, Google, Apple) — vector paths from Simple
  Icons (CC0 1.0 set; marks remain their owners' trademarks),
  shown monochrome and theme-tinted, nominative identification
  only (`ic_soc_*.xml`). No HiSilicon mark is shown: the set has
  none, and an unknown maker shows no logo.
- Operating-system marks in the Hardware OS card (Android, iOS,
  HarmonyOS) — same Simple Icons CC0 route, monochrome and
  theme-tinted, nominative identification only (`ic_os_*.xml`).
- Phone-brand marks in the My Device Brand card (Samsung, Google,
  Xiaomi, OnePlus, Apple, Motorola, Sony, ASUS, Honor, OPPO,
  vivo, Huawei, LG, Nokia, HTC, Lenovo, Meizu, Fairphone,
  BlackBerry, Sharp, Razer, Purism) — same Simple Icons CC0
  route, monochrome and theme-tinted, nominative identification
  only (`ic_brand_*.xml`). Nothing and Realme are not in Simple
  Icons; their wordmarks come from Wikimedia Commons
  (File:Nothing.svg, File:Realme logo SVG.svg, the latter with
  its backing rectangle dropped), likewise monochrome,
  theme-tinted and nominative only. An unknown brand shows no
  logo.
- Google — Google's official multicolour "G" from Google's own
  branding CDN (gstatic.com, googleg_standard_color_128dp),
  resized to 96 px PNG.

## SDT llama-bench

The SDT speed-test engine (`libllama_bench_sdt.so`) is llama-bench
from the SDT-patched llama.cpp tree, sha256
`ed7c4d81598e2f01b0e8cbc255bacea73ef7d5d535ae5677f909f0f626fb449c`.
llama.cpp is distributed under the MIT License.

## bitnet.cpp (microsoft/BitNet)

The bitnet.cpp sidecar server (`libbitnet_server.so`, sha256
`7f8ef0b6c73061fcb50465d2ded300a8b90da15cd629e614285f783c9c3a63d4`)
is the SDT-patched build from ChukarAI/BitNet branch `sdt/stage-6`
(kernel commit `c02803f`, builder `52e69ec`): llama-server for
Android arm64 from the patched `3rdparty/llama.cpp` tree
(isHuangXin/llama.cpp fork at
`390c307752ab78fd8189f359d6954c9ba1be74af` plus
`src/sdt/llama-patch/0001-sdt-ggml-registration-and-loader.patch`),
serving both SDT qwen3 models and BitNet I2_S. Upstream
microsoft/BitNet commit `0b341e582afbf9e1011f24744b554c96a3477eb5`.
BitNet is distributed under the MIT License:

```
MIT License

Copyright (c) Microsoft Corporation.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Visual-effects inspirations (liquid-metal ring, generative loaders, voice waveform)

Added 2026-12-12. These are pattern inspirations recreated
natively in Jetpack Compose; no web code was copied into this
project.

- **metal-fx** (https://metal.jakubantalik.com) — the animated
  liquid-metal ring around buttons/chips (silver preset) inspired
  `ui/common/LiquidMetal.kt`. metal-fx is distributed under the
  MIT License. Our implementation is original: the AGSL shader
  (angular silver flow through this app's SILVER palette), the
  static-gradient fallback, and the Compose wiring were written
  for Vibe Local and do not reproduce metal-fx source code. In
  particular the shader is not a port of Paper Shaders'
  `liquidMetal` shader (Apache-2.0) — it was written from
  scratch for a thin ring, so no Paper Shaders code or shader
  approach is used.
- **generativeloaders.com** — the React text-loader patterns
  (Decode, Skeleton, Cascade, among others) inspired
  `ui/common/GenerativeLoaders.kt`: a Decode scramble-resolve
  thinking label, Skeleton lines while waiting for a reply, and
  a Cascade block reveal when the finished reply lands. Pattern
  recreation only; no code copied.
- **Voice waveform** (`ui/common/VoiceWaveform.kt`) is original:
  thin silver bars driven by the system speech recogniser's real
  microphone level (`SpeechRecognizer.onRmsChanged`). No
  third-party waveform code or assets.

- **vitro** (https://github.com/itshedimisawi/vitro, Apache-2.0)
  — the liquid-glass material calibration behind
  `ui/common/Glass.kt`: slight blur, strong bevel refraction
  over a 12 dp rim, dispersion along the pull, and the
  light/dark material veil curves. Studied 2026-12-14 at the
  user's request; the shader here is our own single-shape
  implementation (no library dependency, no code copied),
  with brightness tuned more transparent than its Regular
  preset.

## Design-system effect patterns (uiverse.io)

Added 2026-12-12. The approved Figma design system adapts
interaction patterns from uiverse.io elements into this app's own
language (silver default, thin lines, Poppins Light, theme accent).
These are pattern recreations written natively in Jetpack Compose
(`ui/common/DesignEffects.kt`, picker disc in
`ui/chat/ModelPalPickerSheet.kt`); no uiverse code (HTML/CSS/JS)
was copied into this project, and our own signs are kept where the
app already has them (Load up-arrow, Unload ban mark — never an X).

- **unlucky-sheep-74** — neumorphic inset switch → `VibeSwitch`.
- **weak-squid-36** (by _2944) — switch animation: spring-
  overshoot thumb slide, gooey press stretch filling the track,
  accent glow and one pulse ring on turning on → `VibeSwitch`
  animation (added 2026-12-13 at the user's request).
- **massive-quail-70** (by Creatlydev) — circular light/dark
  toggle whose icon rotates a full turn while scaling out/in
  → the three-state Light/Dark/System mode toggle overlapping
  the Customization preview corner (added 2026-12-13 at the
  user's request; System state and smartphone icon are ours).
- **selfish-starfish-81** (by Admin12121) — layered fire loader:
  centre flame, two side flames, rising sparks, blurred glow at
  the base → the temperature-warning disc beside the chat menu
  button (added 2026-12-13 at the user's request; drawn lighter
  and softer than the component, flames overflowing the disc).
- **tender-fireant-6** (by vinodjangid07) — product card with
  its hover behaviour: fixed-height card, tag pill top-left,
  centred logo in a tall image area that shrinks on hover
  (170 → 120) while the full-width pill action, clipped below
  the card edge at rest, rises into view (300 ms) → the Models
  Catalog cards and the Connectors cards (2026-12-13/14 form,
  behaviour 2026-12-15 at the user's request; touch has no
  hover, so the first tap is the hover. Card colours are the
  app's theme surfaces and the Download/Connect pill takes the
  theme pastel, never the component's greenyellow/black;
  status dot top-right is ours).
- **gentle-cheetah-21** — blurred gradient blob inside a pill
  button → `VibePrimaryButton`.
- **thin-hound-49** — hand-drawn scribble checkbox that overshoots
  the box → `VibeCheckbox`.
- **jolly-robin-0** — neumorphic disc that sinks when pressed →
  the picker Load/Unload disc.
- **young-walrus-64** — lava-orb send disc while thinking →
  `LavaOrbStopDisc` (silver blobs, white stop square).
- **quiet-bulldog-16** — floating Zzz wake state → `WakeZzz`,
  with shake-to-reload and a tap path.
- **red-duck-82** — rising starfield particles → the empty-home
  silver particles (`RisingParticles`), only before chat starts.
- **foolish-shrimp-59** (by ilkhoeri) — gradient button with a
  bottom-centre glow and small points floating up inside →
  the drawer New chat capsule (added 2026-12-13 at the user's
  request; recoloured to the theme accent over the bubble
  pastel, points slowed to match the chat background field).
- **little-wombat-0** (by byllzz) — wheel radio selector:
  labels rotate on a far pivot through a centre slot, neighbours
  tilted, blurred and faded, tap to spin → the advanced
  thinking-level selector in the model picker (added 2026-12-13
  at the user's request; compact, no card, theme accent dot,
  levels are real token budgets).
- **slimy-chipmunk-97** (by chase2k25) — glass radio glider:
  pill overshoots and settles on a springy cubic-bezier with a
  gradient and glow → the Models Catalog/Installed/Remote
  segmented indicator animation only (added 2026-12-13 at the
  user's request; theme pastel gradient, our bar unchanged).
- **smooth-robin-3** (by _1380) — glass radio group with a
  springy vertical glider (overshoot cubic-bezier, gradient,
  glow) → the model picker's selected-row highlight animation
  only (added 2026-12-13 at the user's request; theme pastel
  gradient inside our glass, rows unchanged).
- **modern-mouse-31** — gradient tile with inner frosted-glass
  icon square → the About page link tiles (`AppInfoScreen.kt`),
  recoloured to the theme accent.

## Connector product logos

Real product marks on connector cards, nominative identification
only, vector drawables only (`ic_connector_*.xml`), fetched
2026-12-26 and audited 2026-12-27: Gmail, Google Calendar, Google
Keep, Google Photos, Google Chrome and Google Maps from
gilbarbara/logos SVG files (CC0); Google Contacts and Google Files
icons from Wikimedia Commons SVG files; Home Assistant and Android
from Simple Icons (CC0 1.0 set). Gradient paths are shown in their
dominant brand colours. No official Google Clock logo SVG was
found, so scheduled jobs use a vector clock face drawn in Google
Clock colours instead. Marks remain their owners' trademarks; no
endorsement is implied.
