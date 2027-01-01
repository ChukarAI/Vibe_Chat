package com.vibelocal.app.core

/**
 * Model makers and finetuners we have a real, sourced brand icon
 * for (user, 2026-12-12: "search the internet and put their icon
 * next to the model, like this"; expanded the same day to every
 * open-weight maker and finetuner we could verify — Dolphin,
 * Prism ML and the like). Icon sources + licence notes:
 * THIRD_PARTY_NOTICES.md.
 *
 * Identification is from real metadata only: the GGUF
 * `general.organization` when known, otherwise the well-known
 * family/finetune name in the file or catalog name (Hermes is
 * Nous Research's finetune family, Dolphin is Cognitive
 * Computations'/dphn's, …). Finetune markers win over the base
 * family, so "Hermes-3-Llama-3.1" is Nous, not Meta. Anything
 * else is null — the UI shows the generic robot mark there,
 * never an invented or guessed brand.
 */
enum class Maker(val displayName: String) {
    CHUKARAI("ChukarAI"),
    // Tucy is ChukarAI's small/light model family; it carries
    // its own pink robot-head mark (supplied artwork,
    // 2027-01-01), not the ChukarAI bird.
    TUCY("Tucy"),
    LIQUID_AI("Liquid AI"),
    QWEN("Qwen"),
    GOOGLE("Google"),
    META("Meta"),
    MISTRAL_AI("Mistral AI"),
    MICROSOFT("Microsoft"),
    DEEPSEEK("DeepSeek"),
    NVIDIA("NVIDIA"),
    IBM("IBM"),
    HUGGING_FACE("Hugging Face"),
    PRISM_ML("Prism ML"),
    DOLPHIN("Dolphin"),
    NOUS_RESEARCH("Nous Research"),
    TEKNIUM("Teknium"),
    OPENCHAT("OpenChat"),
    ALLEN_AI("Allen AI"),
    ELEUTHERAI("EleutherAI"),
    STABILITY_AI("Stability AI"),
    TII("TII"),
    COHERE("Cohere"),
    XAI("xAI"),
    MOONSHOT_AI("Moonshot AI"),
    ZHIPU_AI("Zhipu AI"),
    MINIMAX("MiniMax"),
    BAIDU("Baidu"),
    TENCENT("Tencent"),
    BYTEDANCE("ByteDance"),
    YI_01AI("01.AI"),
    INTERNLM("InternLM"),
    OPENBMB("OpenBMB"),
    WIZARDLM("WizardLM"),
    LMSYS("LMSYS"),
    UNSLOTH("Unsloth"),
    ARCEE_AI("Arcee AI"),
    SAKANA_AI("Sakana AI"),
    REKA_AI("Reka AI"),
    AI21("AI21"),
    DATABRICKS("Databricks"),
    SNOWFLAKE("Snowflake"),
    APPLE("Apple"),
    SAMSUNG("Samsung"),
    LG_AI("LG AI Research"),
    NAVER("NAVER"),
    KAKAO("Kakao"),
    UPSTAGE("Upstage"),
    WRITER("Writer"),
    GRYPHE("Gryphe"),
    SAO10K("Sao10K"),
    NEVERSLEEP("NeverSleep"),
    UNDI95("Undi95"),
    DAVIDAU("DavidAU"),
    OPENORCA("OpenOrca"),
    PYGMALION("Pygmalion"),
    BARTOWSKI("bartowski"),
    THEBLOKE("TheBloke"),
    NEXA_AI("Nexa AI"),
    BERKELEY_NEST("Berkeley Nest"),
    OPENAI("OpenAI"),
    H2O_AI("H2O.ai"),
    DECI_AI("Deci AI"),
    JETBRAINS("JetBrains"),
    SALESFORCE("Salesforce"),
    BIGCODE("BigCode"),
    TNG_TECH("TNG"),
    STEPFUN("StepFun"),
    SKYWORK("Skywork"),
    XIAOMI("Xiaomi"),
    MEITUAN_LONGCAT("Meituan LongCat"),
    INCLUSION_AI("inclusionAI"),
    SWISS_AI("Swiss AI"),
    UTTER("UTTER"),
    AI_SINGAPORE("AI Singapore"),
    KOBOLDAI("KoboldAI"),
    INFERMATIC("Infermatic"),
    ALIGNMENT_LAB("Alignment Lab"),
    BEAVERAI("BeaverAI"),
    LEWDICULOUS("Lewdiculous"),
    PRIME_INTELLECT("Prime Intellect"),
    QCRI("QCRI"),
    SILMA_AI("SILMA AI"),
    RAKUTEN("Rakuten"),
    SB_INTUITIONS("SB Intuitions"),
    SK_TELECOM("SK Telecom"),
    SERVICENOW("ServiceNow"),
    OPENGVLAB("OpenGVLab"),
    POOLSIDE("Poolside"),
    REFLECTION("Reflection"),
    THINKING_MACHINES("Thinking Machines"),
    AMAZON("Amazon"),
    IFM("Institute of Foundation Models"),
    ALEPH_ALPHA("Aleph Alpha"),
    AMD("AMD"),
    CLOUDFLARE("Cloudflare"),
    KRAFTON("Krafton"),
    MOONDREAM("Moondream"),
    MOTIF("Motif Technologies"),
    NANBEIGE("Nanbeige"),
    NEX_AGI("Nex AGI"),
    SARVAM_AI("Sarvam AI"),
    SENSETIME("SenseTime"),
    XINGCHEN("XingChen AGI"),
    ZYPHRA("Zyphra"),
    // Voltron (Akahsizrr's LFM3 finetune family, user
    // 2026-12-15): no verified brand mark exists — the
    // author's HF avatar is a personal photo, not a logo —
    // so MakerIcon shows the generic robot for it, never an
    // invented mark. The name still identifies the finetune.
    VOLTRON("Voltron"),
}

// Precompiled: makerFromModelName runs per picker row / catalog
// card composition; compiling these per call was pure waste.
private val NON_ALNUM = Regex("[^a-z0-9]")
private val PHI_FAMILY = Regex("^phi[-_.0-9]")
private val YI_FAMILY = Regex("^yi[-_.0-9]")
private val STEP_FAMILY = Regex("^step[-_.0-9]")
private val LING_FAMILY = Regex("(^|[-_.])ling[-_.0-9]")
private val XING_FAMILY = Regex("^xing[0-9]")

private fun String.hasAny(vararg needles: String): Boolean =
    needles.any { contains(it) }

private fun String.startsAny(vararg prefixes: String): Boolean =
    prefixes.any { startsWith(it) }

/** Maker from a GGUF `general.organization` value, or null. */
fun makerFromOrganization(organization: String?): Maker? {
    val org = organization?.lowercase()?.replace(NON_ALNUM, "") ?: return null
    // JSON null read through JSONObject.optString arrives as the
    // literal string "null" — that is unknown, not a maker (the
    // picker showed "null · 1.7B · Q4_K_M", user report 2026-12-12).
    if (org.isEmpty() || org == "null") return null
    return when {
        // Finetuners / quantizers first: their names can embed the
        // base maker's name (e.g. an org string with "llama" in it).
        org.hasAny("tucy") -> Maker.TUCY
        org.hasAny("chukar") -> Maker.CHUKARAI
        org.hasAny("dolphin", "cognitivecomputations", "dphn", "quixi") -> Maker.DOLPHIN
        org.hasAny("nous") -> Maker.NOUS_RESEARCH
        org.hasAny("teknium") -> Maker.TEKNIUM
        org.hasAny("openchat") -> Maker.OPENCHAT
        org.hasAny("wizardlm") -> Maker.WIZARDLM
        org.hasAny("lmsys") -> Maker.LMSYS
        org.hasAny("unsloth") -> Maker.UNSLOTH
        org.hasAny("gryphe") -> Maker.GRYPHE
        org.hasAny("sao10k") -> Maker.SAO10K
        org.hasAny("neversleep") -> Maker.NEVERSLEEP
        org.hasAny("undi95") -> Maker.UNDI95
        org.hasAny("davidau") -> Maker.DAVIDAU
        org.hasAny("openorca", "openaccess") -> Maker.OPENORCA
        org.hasAny("pygmalion") -> Maker.PYGMALION
        // Voltron before bartowski: bartowski quantizes the
        // Voltron GGUFs, but the finetune identity wins.
        org.hasAny("voltron", "akahsizrr") -> Maker.VOLTRON
        org.hasAny("bartowski") -> Maker.BARTOWSKI
        org.hasAny("thebloke") -> Maker.THEBLOKE
        org.hasAny("kobold") -> Maker.KOBOLDAI
        org.hasAny("infermatic") -> Maker.INFERMATIC
        org.hasAny("alignmentlab") -> Maker.ALIGNMENT_LAB
        org.hasAny("beaverai") -> Maker.BEAVERAI
        org.hasAny("lewdiculous") -> Maker.LEWDICULOUS
        org.hasAny("arcee") -> Maker.ARCEE_AI
        // Nex AGI before Nexa AI: stripped "nexagi" contains "nexa",
        // so the Nexa check would otherwise swallow it (2026-12-13).
        org.hasAny("nexagi") -> Maker.NEX_AGI
        org.hasAny("nexa") -> Maker.NEXA_AI
        org.hasAny("berkeleynest", "berkeley") -> Maker.BERKELEY_NEST
        org.hasAny("tngtech") -> Maker.TNG_TECH
        // Base-model makers.
        org.hasAny("liquidai") || org == "liquid" -> Maker.LIQUID_AI
        org.hasAny("qwen", "alibaba") -> Maker.QWEN
        org.hasAny("google") -> Maker.GOOGLE
        org.hasAny("meta") -> Maker.META
        org.hasAny("mistral") -> Maker.MISTRAL_AI
        org.hasAny("microsoft") -> Maker.MICROSOFT
        org.hasAny("deepseek") -> Maker.DEEPSEEK
        org.hasAny("nvidia") -> Maker.NVIDIA
        org.hasAny("ibm") -> Maker.IBM
        org.hasAny("huggingface") -> Maker.HUGGING_FACE
        org.hasAny("prism") -> Maker.PRISM_ML
        org.hasAny("allenai", "alleninstitute", "ai2") -> Maker.ALLEN_AI
        org.hasAny("eleuther") -> Maker.ELEUTHERAI
        org.hasAny("stability") -> Maker.STABILITY_AI
        org.hasAny("tiiuae", "technologyinnovationinstitute") -> Maker.TII
        org.hasAny("cohere") -> Maker.COHERE
        org.hasAny("xai") -> Maker.XAI
        org.hasAny("moonshot") -> Maker.MOONSHOT_AI
        org.hasAny("zhipu", "thudm", "zai") -> Maker.ZHIPU_AI
        org.hasAny("minimax") -> Maker.MINIMAX
        org.hasAny("baidu") -> Maker.BAIDU
        org.hasAny("tencent") -> Maker.TENCENT
        org.hasAny("bytedance") -> Maker.BYTEDANCE
        org.hasAny("01ai", "lingyiwanwu") -> Maker.YI_01AI
        org.hasAny("opengvlab") -> Maker.OPENGVLAB
        org.hasAny("internlm", "shanghaiailab") -> Maker.INTERNLM
        org.hasAny("openbmb", "modelbest") -> Maker.OPENBMB
        org.hasAny("sakana") -> Maker.SAKANA_AI
        org.hasAny("reka") -> Maker.REKA_AI
        org.hasAny("ai21") -> Maker.AI21
        org.hasAny("databricks") -> Maker.DATABRICKS
        org.hasAny("snowflake") -> Maker.SNOWFLAKE
        org.hasAny("apple") -> Maker.APPLE
        org.hasAny("samsung") -> Maker.SAMSUNG
        org.hasAny("lgai", "lgairesearch") -> Maker.LG_AI
        org.hasAny("naver") -> Maker.NAVER
        org.hasAny("kakao") -> Maker.KAKAO
        org.hasAny("upstage") -> Maker.UPSTAGE
        org.hasAny("writer") -> Maker.WRITER
        org.hasAny("openai") -> Maker.OPENAI
        org.hasAny("h2o") -> Maker.H2O_AI
        org.hasAny("deci") -> Maker.DECI_AI
        org.hasAny("jetbrains") -> Maker.JETBRAINS
        org.hasAny("salesforce") -> Maker.SALESFORCE
        org.hasAny("bigcode") -> Maker.BIGCODE
        org.hasAny("stepfun") -> Maker.STEPFUN
        org.hasAny("skywork", "kunlun") -> Maker.SKYWORK
        org.hasAny("xiaomi") -> Maker.XIAOMI
        org.hasAny("meituan", "longcat") -> Maker.MEITUAN_LONGCAT
        org.hasAny("inclusionai", "antgroup") -> Maker.INCLUSION_AI
        org.hasAny("swissai") -> Maker.SWISS_AI
        org.hasAny("utter") -> Maker.UTTER
        org.hasAny("aisingapore") -> Maker.AI_SINGAPORE
        org.hasAny("primeintellect") -> Maker.PRIME_INTELLECT
        org.hasAny("qcri") -> Maker.QCRI
        org.hasAny("silma") -> Maker.SILMA_AI
        org.hasAny("rakuten") -> Maker.RAKUTEN
        org.hasAny("sbintuitions", "softbank") -> Maker.SB_INTUITIONS
        org.hasAny("sktelecom", "skt") -> Maker.SK_TELECOM
        org.hasAny("servicenow") -> Maker.SERVICENOW
        org.hasAny("poolside") -> Maker.POOLSIDE
        org.hasAny("reflection") -> Maker.REFLECTION
        org.hasAny("thinkingmachines") -> Maker.THINKING_MACHINES
        org.hasAny("amazon") -> Maker.AMAZON
        org.hasAny("mbzuai", "instituteoffoundationmodels") || org == "ifm" -> Maker.IFM
        org.hasAny("alephalpha") -> Maker.ALEPH_ALPHA
        org == "amd" || org.hasAny("advancedmicrodevices") -> Maker.AMD
        org.hasAny("cloudflare") -> Maker.CLOUDFLARE
        org.hasAny("krafton") -> Maker.KRAFTON
        org.hasAny("moondream") -> Maker.MOONDREAM
        org.hasAny("motif") -> Maker.MOTIF
        org.hasAny("nanbeige") -> Maker.NANBEIGE
        org.hasAny("sarvam") -> Maker.SARVAM_AI
        org.hasAny("sensetime") -> Maker.SENSETIME
        org.hasAny("xingchen") -> Maker.XINGCHEN
        org.hasAny("zyphra") -> Maker.ZYPHRA
        else -> null
    }
}

/**
 * Maker from a model/catalog name. Finetune markers anywhere in
 * the name win over the base family (Hermes-3-Llama is Nous);
 * otherwise the well-known family prefix decides. A name that
 * matches none returns null (the UI shows the generic robot).
 */
fun makerFromModelName(name: String?): Maker? {
    val n = name?.lowercase()?.substringAfterLast('/')?.trim() ?: return null
    return when {
        // Finetune / distill / merge families.
        // Tucy before ChukarAI: a Tucy file may carry both
        // names, and the model family mark wins.
        n.hasAny("tucy") -> Maker.TUCY
        n.hasAny("chukar") -> Maker.CHUKARAI
        n.hasAny("dolphin", "samantha") -> Maker.DOLPHIN
        n.hasAny("openhermes", "teknium") -> Maker.TEKNIUM
        n.hasAny("hermes", "nous", "capybara") -> Maker.NOUS_RESEARCH
        n.hasAny("openchat") -> Maker.OPENCHAT
        n.hasAny("wizardlm", "wizardcoder", "wizardmath") -> Maker.WIZARDLM
        n.hasAny("vicuna") -> Maker.LMSYS
        n.hasAny("mythomax", "gryphe") -> Maker.GRYPHE
        n.hasAny("fimbulvetr", "sao10k") -> Maker.SAO10K
        n.hasAny("noromaid", "neversleep") -> Maker.NEVERSLEEP
        n.hasAny("undi95") -> Maker.UNDI95
        n.hasAny("davidau") -> Maker.DAVIDAU
        n.hasAny("openorca", "slimorca", "llongorca", "mistralorca") -> Maker.OPENORCA
        n.hasAny("pygmalion") -> Maker.PYGMALION
        n.hasAny("starling") -> Maker.BERKELEY_NEST
        n.hasAny("kobold") -> Maker.KOBOLDAI
        n.hasAny("lewdiculous") -> Maker.LEWDICULOUS
        n.hasAny("infermatic") -> Maker.INFERMATIC
        n.hasAny("alignmentlab") -> Maker.ALIGNMENT_LAB
        n.hasAny("beaverai") -> Maker.BEAVERAI
        n.hasAny("voltron", "akahsizrr") -> Maker.VOLTRON
        n.hasAny("bartowski") -> Maker.BARTOWSKI
        n.hasAny("thebloke") -> Maker.THEBLOKE
        n.hasAny("unsloth") -> Maker.UNSLOTH
        n.hasAny("arcee", "virtuoso") -> Maker.ARCEE_AI
        // Nex-N1 etc. are post-trains on other bases
        // (DeepSeek-V3.1-Nex-N1, Qwen3-32B-Nex-N1), so the marker
        // anywhere in the name wins over the base family.
        n.hasAny("nex-n", "nex_n", "nex-agi") -> Maker.NEX_AGI
        n.hasAny("nexa") -> Maker.NEXA_AI
        n.hasAny("chimera") -> Maker.TNG_TECH
        n.hasAny("zephyr") -> Maker.HUGGING_FACE
        // Base families.
        n.startsAny("lfm") -> Maker.LIQUID_AI
        n.startsAny("qwen", "qwq", "qvq") -> Maker.QWEN
        n.startsAny("gemma") -> Maker.GOOGLE
        n.startsAny("llama") -> Maker.META
        n.startsAny(
            "mistral", "mixtral", "ministral", "codestral",
            "devstral", "magistral",
        ) -> Maker.MISTRAL_AI
        PHI_FAMILY.containsMatchIn(n) -> Maker.MICROSOFT
        n.startsAny("orca-") -> Maker.MICROSOFT
        // BitNet is Microsoft's family; its official GGUF ships as
        // ggml-model-i2_s.gguf with no organization metadata.
        n.hasAny("bitnet", "i2_s") -> Maker.MICROSOFT
        n.startsAny("deepseek") -> Maker.DEEPSEEK
        n.startsAny("nemotron") -> Maker.NVIDIA
        n.startsAny("granite") -> Maker.IBM
        n.startsAny("smollm", "smolvlm") -> Maker.HUGGING_FACE
        n.hasAny("bonsai") -> Maker.PRISM_ML
        n.startsAny("olmo") -> Maker.ALLEN_AI
        n.startsAny("pythia", "gpt-neox", "gpt-j") -> Maker.ELEUTHERAI
        n.startsAny("stablelm", "stable-code") -> Maker.STABILITY_AI
        n.startsAny("falcon") -> Maker.TII
        n.startsAny("command") -> Maker.COHERE
        n.startsAny("grok") -> Maker.XAI
        n.hasAny("kimi") -> Maker.MOONSHOT_AI
        n.startsAny("glm", "chatglm", "codegeex") -> Maker.ZHIPU_AI
        n.startsAny("minimax", "abab") -> Maker.MINIMAX
        n.startsAny("ernie") -> Maker.BAIDU
        n.startsAny("hunyuan") -> Maker.TENCENT
        n.startsAny("seed-", "seed_", "doubao") -> Maker.BYTEDANCE
        YI_FAMILY.containsMatchIn(n) -> Maker.YI_01AI
        n.startsAny("internvl") -> Maker.OPENGVLAB
        // Intern-S1/S2 are Shanghai AI Laboratory's, like InternLM
        // (huggingface.co/internlm/Intern-S1) — not SenseTime.
        n.startsAny("internlm", "intern-s", "intern_s") -> Maker.INTERNLM
        n.startsAny("minicpm") -> Maker.OPENBMB
        n.startsAny("reka") -> Maker.REKA_AI
        n.startsAny("jamba") -> Maker.AI21
        n.startsAny("dbrx") -> Maker.DATABRICKS
        n.startsAny("arctic") -> Maker.SNOWFLAKE
        n.startsAny("openelm") -> Maker.APPLE
        n.hasAny("gauss") -> Maker.SAMSUNG
        n.startsAny("exaone") -> Maker.LG_AI
        n.hasAny("hyperclova", "clova") -> Maker.NAVER
        n.hasAny("kanana") -> Maker.KAKAO
        n.startsAny("solar") -> Maker.UPSTAGE
        n.startsAny("palmyra") -> Maker.WRITER
        // GPT-2 is OpenAI's too (local file "gpt2-Q4_K_M.gguf"
        // showed the robot, user report 2026-12-14). EleutherAI's
        // gpt-neox/gpt-j are matched above, before this.
        n.startsAny(
            "gpt-oss", "gpt_oss", "gpt oss",
            "gpt2", "gpt-2", "gpt_2", "gpt 2",
            "openai-gpt", "openai_gpt",
        ) -> Maker.OPENAI
        n.startsAny("danube", "h2o") -> Maker.H2O_AI
        n.startsAny("deci") -> Maker.DECI_AI
        n.hasAny("mellum") -> Maker.JETBRAINS
        n.hasAny("xlam") -> Maker.SALESFORCE
        n.startsAny("starcoder") -> Maker.BIGCODE
        STEP_FAMILY.containsMatchIn(n) -> Maker.STEPFUN
        n.startsAny("skywork") -> Maker.SKYWORK
        n.hasAny("mimo") -> Maker.XIAOMI
        n.hasAny("longcat") -> Maker.MEITUAN_LONGCAT
        LING_FAMILY.containsMatchIn(n) -> Maker.INCLUSION_AI
        n.hasAny("apertus") -> Maker.SWISS_AI
        n.hasAny("eurollm") -> Maker.UTTER
        n.hasAny("sea-lion", "sealion") -> Maker.AI_SINGAPORE
        n.hasAny("fanar") -> Maker.QCRI
        n.hasAny("silma") -> Maker.SILMA_AI
        n.hasAny("rakuten") -> Maker.RAKUTEN
        n.hasAny("sarashina") -> Maker.SB_INTUITIONS
        n.startsAny("a.x") -> Maker.SK_TELECOM
        n.startsAny("laguna") -> Maker.POOLSIDE
        n.startsAny("beam") -> Maker.REFLECTION
        n.startsAny("inkling") -> Maker.THINKING_MACHINES
        n.startsAny("ergo", "nova-") || n.hasAny("amazon") -> Maker.AMAZON
        n.startsAny("k2-horizon", "k2_horizon", "k2 horizon", "jais") -> Maker.IFM
        n.hasAny("aleph", "bienenelfe", "kolibri", "luminous") -> Maker.ALEPH_ALPHA
        n.hasAny("moondream") -> Maker.MOONDREAM
        n.startsAny("motif") -> Maker.MOTIF
        n.startsAny("nanbeige") -> Maker.NANBEIGE
        n.startsAny("nex-", "nex_") -> Maker.NEX_AGI
        n.startsAny("sarvam") -> Maker.SARVAM_AI
        n.startsAny("sensenova", "sensetime") -> Maker.SENSETIME
        n.hasAny("zyphra", "zamba") -> Maker.ZYPHRA
        // Family names for the makers added 2026-12-13, so a local
        // file with no organization metadata still resolves:
        // AMD Instella, Krafton Raon, Cloudflare Clef/Clairic,
        // XingChen Xing4.x.
        n.startsAny("instella") -> Maker.AMD
        n.startsAny("raon") -> Maker.KRAFTON
        n.startsAny("clef", "clairic") -> Maker.CLOUDFLARE
        n.startsAny("xingchen") || XING_FAMILY.containsMatchIn(n) ->
            Maker.XINGCHEN
        else -> null
    }
}

/**
 * Organization metadata first, family name second, else null —
 * with one override: a Voltron finetune keeps its identity even
 * when the GGUF organization names the base maker (LiquidAI) or
 * the quantizer (bartowski), which is how the shipped Voltron
 * GGUF is actually tagged. The finetune name in the file is the
 * more specific truth there, like Hermes over Llama.
 */
fun makerForModel(organization: String?, modelName: String?): Maker? {
    val byName = makerFromModelName(modelName)
    if (byName == Maker.VOLTRON || byName == Maker.TUCY) return byName
    return makerFromOrganization(organization) ?: byName
}
