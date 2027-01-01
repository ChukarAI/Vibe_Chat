package com.vibelocal.app.ui.common

import androidx.compose.foundation.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import com.vibelocal.app.core.Maker
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.hairlineColor

/**
 * A maker's real brand mark, shown next to the model name (chat
 * pill, picker rows, Models list) like the user's reference.
 * Sources + licence notes: THIRD_PARTY_NOTICES.md. Vector where a
 * clean one exists (Simple Icons), 96 px PNG otherwise (official
 * HF org avatars; Google's own multicolour G).
 *
 * Visibility, checked on light + dark surfaces (contact sheet,
 * 2026-12-12): most marks carry their own background and read on
 * both. The dark-on-transparent ones below vanish on dark, so
 * they alone get a subtle light disc backing in dark theme.
 * Liquid AI's black mark instead carries a thin white outline
 * baked into its PNG (user, 2026-12-14) — visible on dark,
 * near-invisible on the light disc. Unknown
 * maker = the generic robot mark below (user, 2026-12-12:
 * "اگه مدلی لوگوش نبود، یک لوگو رندوم یا ربات بزار").
 */
@Composable
fun MakerIcon(
    maker: Maker,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    // Voltron has no verified brand mark (the author's HF
    // avatar is a personal photo): generic robot, never an
    // invented logo.
    if (maker == Maker.VOLTRON) {
        // The robot glyph is a placeholder, but the maker is
        // known — TalkBack still hears "Voltron", like every
        // other maker's display name below.
        FallbackMakerIcon(
            modifier = modifier,
            size = size,
            contentDescription = maker.displayName,
        )
        return
    }
    val res = when (maker) {
        Maker.CHUKARAI -> R.drawable.ic_maker_chukarai
        Maker.TUCY -> R.drawable.ic_maker_tucy
        Maker.LIQUID_AI -> R.drawable.ic_maker_liquidai
        Maker.QWEN -> R.drawable.ic_maker_qwen
        Maker.GOOGLE -> R.drawable.ic_maker_google
        Maker.META -> R.drawable.ic_maker_meta
        Maker.MISTRAL_AI -> R.drawable.ic_maker_mistralai
        Maker.MICROSOFT -> R.drawable.ic_maker_microsoft
        Maker.DEEPSEEK -> R.drawable.ic_maker_deepseek
        Maker.NVIDIA -> R.drawable.ic_maker_nvidia
        Maker.IBM -> R.drawable.ic_maker_ibm
        Maker.HUGGING_FACE -> R.drawable.ic_maker_huggingface
        Maker.PRISM_ML -> R.drawable.ic_maker_prismml
        Maker.DOLPHIN -> R.drawable.ic_maker_dolphin
        Maker.NOUS_RESEARCH -> R.drawable.ic_maker_nousresearch
        Maker.TEKNIUM -> R.drawable.ic_maker_teknium
        Maker.OPENCHAT -> R.drawable.ic_maker_openchat
        Maker.ALLEN_AI -> R.drawable.ic_maker_allenai
        Maker.ELEUTHERAI -> R.drawable.ic_maker_eleutherai
        Maker.STABILITY_AI -> R.drawable.ic_maker_stabilityai
        Maker.TII -> R.drawable.ic_maker_tii
        Maker.COHERE -> R.drawable.ic_maker_cohere
        Maker.XAI -> R.drawable.ic_maker_xai
        Maker.MOONSHOT_AI -> R.drawable.ic_maker_moonshotai
        Maker.ZHIPU_AI -> R.drawable.ic_maker_zhipuai
        Maker.MINIMAX -> R.drawable.ic_maker_minimax
        Maker.BAIDU -> R.drawable.ic_maker_baidu
        Maker.TENCENT -> R.drawable.ic_maker_tencent
        Maker.BYTEDANCE -> R.drawable.ic_maker_bytedance
        Maker.YI_01AI -> R.drawable.ic_maker_01ai
        Maker.INTERNLM -> R.drawable.ic_maker_internlm
        Maker.OPENBMB -> R.drawable.ic_maker_openbmb
        Maker.WIZARDLM -> R.drawable.ic_maker_wizardlm
        Maker.LMSYS -> R.drawable.ic_maker_lmsys
        Maker.UNSLOTH -> R.drawable.ic_maker_unsloth
        Maker.ARCEE_AI -> R.drawable.ic_maker_arceai
        Maker.SAKANA_AI -> R.drawable.ic_maker_sakanaai
        Maker.REKA_AI -> R.drawable.ic_maker_rekaai
        Maker.AI21 -> R.drawable.ic_maker_ai21
        Maker.DATABRICKS -> R.drawable.ic_maker_databricks
        Maker.SNOWFLAKE -> R.drawable.ic_maker_snowflake
        Maker.APPLE -> R.drawable.ic_maker_apple
        Maker.SAMSUNG -> R.drawable.ic_maker_samsung
        Maker.LG_AI -> R.drawable.ic_maker_lgai
        Maker.NAVER -> R.drawable.ic_maker_naver
        Maker.KAKAO -> R.drawable.ic_maker_kakao
        Maker.UPSTAGE -> R.drawable.ic_maker_upstage
        Maker.WRITER -> R.drawable.ic_maker_writer
        Maker.GRYPHE -> R.drawable.ic_maker_gryphe
        Maker.SAO10K -> R.drawable.ic_maker_sao10k
        Maker.NEVERSLEEP -> R.drawable.ic_maker_neversleep
        Maker.UNDI95 -> R.drawable.ic_maker_undi95
        Maker.DAVIDAU -> R.drawable.ic_maker_davidau
        Maker.OPENORCA -> R.drawable.ic_maker_openorca
        Maker.PYGMALION -> R.drawable.ic_maker_pygmalion
        Maker.BARTOWSKI -> R.drawable.ic_maker_bartowski
        Maker.THEBLOKE -> R.drawable.ic_maker_thebloke
        Maker.NEXA_AI -> R.drawable.ic_maker_nexaai
        Maker.BERKELEY_NEST -> R.drawable.ic_maker_berkeleynest
        Maker.OPENAI -> R.drawable.ic_maker_openai
        Maker.H2O_AI -> R.drawable.ic_maker_h2oai
        Maker.DECI_AI -> R.drawable.ic_maker_deciai
        Maker.JETBRAINS -> R.drawable.ic_maker_jetbrains
        Maker.SALESFORCE -> R.drawable.ic_maker_salesforce
        Maker.BIGCODE -> R.drawable.ic_maker_bigcode
        Maker.TNG_TECH -> R.drawable.ic_maker_tngtech
        Maker.STEPFUN -> R.drawable.ic_maker_stepfun
        Maker.SKYWORK -> R.drawable.ic_maker_skywork
        Maker.XIAOMI -> R.drawable.ic_maker_xiaomi
        Maker.MEITUAN_LONGCAT -> R.drawable.ic_maker_longcat
        Maker.INCLUSION_AI -> R.drawable.ic_maker_inclusionai
        Maker.SWISS_AI -> R.drawable.ic_maker_swissai
        Maker.UTTER -> R.drawable.ic_maker_utter
        Maker.AI_SINGAPORE -> R.drawable.ic_maker_aisingapore
        Maker.KOBOLDAI -> R.drawable.ic_maker_koboldai
        Maker.INFERMATIC -> R.drawable.ic_maker_infermatic
        Maker.ALIGNMENT_LAB -> R.drawable.ic_maker_alignmentlab
        Maker.BEAVERAI -> R.drawable.ic_maker_beaverai
        Maker.LEWDICULOUS -> R.drawable.ic_maker_lewdiculous
        Maker.PRIME_INTELLECT -> R.drawable.ic_maker_primeintellect
        Maker.QCRI -> R.drawable.ic_maker_qcri
        Maker.SILMA_AI -> R.drawable.ic_maker_silmaai
        Maker.RAKUTEN -> R.drawable.ic_maker_rakuten
        Maker.SB_INTUITIONS -> R.drawable.ic_maker_sbintuitions
        Maker.SK_TELECOM -> R.drawable.ic_maker_sktelecom
        Maker.SERVICENOW -> R.drawable.ic_maker_servicenow
        Maker.OPENGVLAB -> R.drawable.ic_maker_opengvlab
        Maker.POOLSIDE -> R.drawable.ic_maker_poolside
        Maker.REFLECTION -> R.drawable.ic_maker_reflection
        Maker.THINKING_MACHINES -> R.drawable.ic_maker_thinkingmachines
        Maker.AMAZON -> R.drawable.ic_maker_amazon
        Maker.IFM -> R.drawable.ic_maker_ifm
        Maker.ALEPH_ALPHA -> R.drawable.ic_maker_alephalpha
        Maker.AMD -> R.drawable.ic_maker_amd
        Maker.CLOUDFLARE -> R.drawable.ic_maker_cloudflare
        Maker.KRAFTON -> R.drawable.ic_maker_krafton
        Maker.MOONDREAM -> R.drawable.ic_maker_moondream
        Maker.MOTIF -> R.drawable.ic_maker_motif
        Maker.NANBEIGE -> R.drawable.ic_maker_nanbeige
        Maker.NEX_AGI -> R.drawable.ic_maker_nexagi
        Maker.SARVAM_AI -> R.drawable.ic_maker_sarvamai
        Maker.SENSETIME -> R.drawable.ic_maker_sensetime
        Maker.XINGCHEN -> R.drawable.ic_maker_xingchen
        Maker.ZYPHRA -> R.drawable.ic_maker_zyphra
        Maker.VOLTRON -> R.drawable.ic_keyline_bot // unreachable, handled above
    }
    val needsLightBacking = maker in setOf(
        // PRISM_ML is not here: its dark mark carries a baked
        // thin white outline instead of the white circle
        // (user, 2026-12-15), like the Liquid AI mark.
        Maker.CHUKARAI, Maker.THINKING_MACHINES, Maker.OPENAI, Maker.WRITER, Maker.YI_01AI,
        Maker.UNDI95, Maker.APPLE, Maker.MOONSHOT_AI,
        // Dark marks whose baked white square was removed
        // 2026-12-12 (user: white square behind some logos).
        Maker.XAI, Maker.REKA_AI, Maker.SAKANA_AI, Maker.SK_TELECOM,
        Maker.AMD, Maker.AMAZON, Maker.IFM, Maker.ALEPH_ALPHA, Maker.NEX_AGI, Maker.ZYPHRA, Maker.XINGCHEN,
    )
    if (needsLightBacking && LocalVibeDark.current) {
        Box(
            modifier = modifier
                .size(size)
                .background(Color(0xFFF2F2F2), CircleShape),
        ) {
            Image(
                painter = painterResource(res),
                contentDescription = maker.displayName,
                modifier = Modifier.size(size),
            )
        }
    } else {
        Image(
            painter = painterResource(res),
            contentDescription = maker.displayName,
            modifier = modifier.size(size),
        )
    }
}

/**
 * The maker mark on a neutral soft-silver disc — the model-list
 * signature (user, 2026-12-12: the list had become very similar
 * to Atomic, change it a little). The disc is deliberately NOT
 * the theme colour (user, 2026-12-12: "رنگ تم ربطی به رنگ پشت
 * آیکن مدل ها نداشته باشه") — peach/blue/etc. behind every brand
 * mark fought the logos' own colours. Neutral silver in light,
 * neutral charcoal in dark, 0.5 dp hairline edge; the mark's
 * brand colours stay untouched. Used in the picker rows and the
 * Models-page cards; the chat pill keeps the bare mark (too
 * tight for a disc).
 */
@Composable
private fun makerDiscColor(): Color =
    if (LocalVibeDark.current) Color(0xFF2A2A2A) else Color(0xFFEFF1F3)

@Composable
fun MakerDisc(
    maker: Maker,
    modifier: Modifier = Modifier,
    discSize: Dp = 38.dp,
    iconSize: Dp = 22.dp,
    // Override for surfaces the default disc would vanish into
    // (the dark catalog card is the same #2A2A2A as the disc).
    discColor: Color? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(discSize)
            .background(discColor ?: makerDiscColor(), CircleShape)
            .border(0.5.dp, hairlineColor(), CircleShape),
    ) {
        MakerIcon(maker = maker, size = iconSize)
    }
}

/**
 * Generic robot mark for a model whose maker is unknown (user,
 * 2026-12-12). The Keyline bot in muted silver — clearly a
 * placeholder, never a guessed brand.
 */
@Composable
fun FallbackMakerIcon(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    // Null for a truly unknown maker; a known maker with no
    // brand mark (Voltron) passes its display name.
    contentDescription: String? = null,
) {
    Icon(
        painter = painterResource(R.drawable.ic_keyline_bot),
        contentDescription = contentDescription,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(size),
    )
}

/** The robot fallback on the same neutral disc as [MakerDisc]. */
@Composable
fun FallbackMakerDisc(
    modifier: Modifier = Modifier,
    discSize: Dp = 38.dp,
    iconSize: Dp = 22.dp,
    discColor: Color? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(discSize)
            .background(discColor ?: makerDiscColor(), CircleShape)
            .border(0.5.dp, hairlineColor(), CircleShape),
    ) {
        FallbackMakerIcon(size = iconSize)
    }
}
