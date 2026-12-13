package com.vibelocal.app.data

import androidx.compose.ui.graphics.Color

/**
 * App accent colour (Settings → Customization). SILVER is
 * the main/default theme (user, 2026-12-12: "set the main theme to
 * silver for now"); PEACH and the rest stay pickable. One accent drives the app accent (`primary`), the
 * user chat bubble (`primaryContainer`), the strip ring arcs and the
 * selected-state rings — the logo and brand marks stay as they are.
 *
 * The palette is taken from the Muse app's Appearance page
 * (measured from the reference screenshot 2026-12-11 — no yellow,
 * no saturated brights anywhere in the theme): seven soft pastels,
 * character dot excluded (we have no avatar), plus SILVER first —
 * our own addition in the same pastel spirit (light silver bubble
 * #D9DDE2, primary the same cool grey darkened to #67707A).
 * Dots-row order (user, 2026-12-13 — black in the middle jarred):
 * SILVER, BEIGE, PEACH, RED, PINK, LAVENDER, ICE, OLIVE, YELLOW,
 * BLACK last; a soft warm-to-cool sweep. Enum order IS the dots order;
 * stored values are names, so reordering never changes a choice.
 * The dots show the bubble colour; the selected dot gets a
 * thin ring in a slightly deeper shade of itself ([ring]) with a
 * white gap — no checkmark.
 *
 * Each accent carries four shades, all verified by WCAG contrast
 * computation (see the ratios below; every text pair is ≥ 4.5:1):
 * - [bubble]: the filled user-bubble colour, both themes — the
 *   measured Muse pastel. Text on it is [onBubble] (near-black,
 *   white for BLACK).
 * - [primaryLight] / [onPrimaryLight]: the foreground accent in the
 *   light theme — the pastel darkened (same hue) until it reads
 *   ≥ 5.0:1 on white, so icons, ring arcs and filled buttons stay
 *   visible. Used for `primary` in light. These are deep shades,
 *   not brights: they exist only where contrast demands them.
 * - [primaryDark] / [onPrimaryDark]: the foreground accent in the
 *   dark theme — the pastel itself (already light enough on
 *   #121212), except BLACK, whose dark primary is #E5E5E5. Used
 *   for `primary` in dark.
 * - [ring]: the selected-dot ring — the bubble darkened slightly
 *   (same hue), so the ring reads as the same colour, deeper.
 *
 * Verified ratios (bubble+text / light primary+white / dark primary+#121212):
 * - SILVER 14.51 / 5.03 / 13.73 — icon on fill: white on the light
 *   primary 5.03:1, near-black on the dark primary (= bubble) 14.51:1.
 * - ICE 15.25 / 5.08 / 14.43
 * - BLACK 16.30 / 17.01 / 14.87 — charcoal, not pure black
 *   (user, 2026-12-13: several steps lighter, still black, not
 *   grey). Light fill #1C1C1E, white text 16.30:1. Dark fill
 *   steps up to #2C2C2E ([bubbleDark]) so the bubble shape
 *   separates from the #121212 background (1.34:1, was 1.12:1
 *   for pure black) while white text still reads 13.35:1;
 *   dark foreground stays #E5E5E5 (14.87:1 on #121212) so
 *   icons/labels never sink into the dark fill.
 * - BEIGE 14.48 / 5.05 / 13.70
 * - OLIVE 14.84 / 5.11 / 14.04 — pastel olive green (user,
 *   2026-12-13: two blues was one too many; SKY became OLIVE,
 *   ICE stays the one blue. A stored SKY choice migrates to
 *   OLIVE in [AppPrefs].)
 * - LAVENDER 12.60 / 5.04 / 11.92
 * - RED 11.08 / 5.16 / 10.48 — pastel true red, hue 4°
 *   (user, 2026-12-13: red was missing; it must not become
 *   pink or orange). Bubble #F7B0AB is the same pastel
 *   lightness/saturation family as the rest, at a true red
 *   hue — between PEACH (30°) and PINK (329°) in the row.
 * - PINK 12.46 / 5.03 / 11.79
 * - PEACH 14.96 / 5.06 / 14.16
 * - YELLOW 14.95 / 5.68 / 14.15 — lemon (user, 2026-12-12;
 *   reviewed 2026-12-13 with the colour skill: the old bubble
 *   #FFEF7A was the lightest (OKLCH L 0.94) and most chromatic
 *   (C 0.14) pastel in the row — neon next to the others, and
 *   its dot separated least from the white card, 1.17:1). The
 *   bubble is now #F0DF8C (L 0.90, C 0.11 — yellow keeps a
 *   little extra chroma or it stops reading yellow at pastel
 *   lightness). Readability audit 2026-12-13 (user: not just
 *   softer — readable in light AND dark): the light primary
 *   deepened #816C00 -> #756200 so accent text/icons pass
 *   4.5:1 on every light surface, not just white (5.99 white /
 *   5.50 #F5F5F5 drawer / 4.76 #E5E5E5 container; slider dots
 *   on the bubble fill 4.46:1), and the selected-dot ring
 *   deepened #DCC45A -> #A98F1F so the selection indicator
 *   passes the 3:1 non-text rule on the white card (3.16:1,
 *   was 1.74:1). Dark already passed everywhere: primaryDark
 *   (= bubble) 11.70:1 on the #232323 card, 8.47:1 even on
 *   #3A3A3A; near-black text on the bubble 14.74:1 both themes;
 *   switch thumb dot (primaryLight on white) 5.99:1. Family
 *   match 2026-12-13 (user: yellow still ugly, others all
 *   beautiful — only yellow changes): measured against the
 *   row, yellow was the chroma outlier (OKLCH C 0.105 vs
 *   0.044–0.088 for every other pastel) and its ring the
 *   contrast outlier (3.16:1 dark mustard vs 1.53–2.49:1
 *   pastel rings). Bubble now butter #EFE0A3 (L 0.904,
 *   C 0.080 — inside the family band, still reads yellow),
 *   ring #CDB254 (2.08:1, family range), primaryLight
 *   warmed to #7D6408 (5.68 white / 5.21 drawer / 4.51
 *   worst surface; dark primary 11.87:1 on #232323 card,
 *   8.59:1 on #3A3A3A; slider dots on fill 4.29:1). Pickable
 *   only, SILVER stays the grey default.
 * Worst text pair overall is 5.03:1 (PINK light primary on white).
 * Light primaries are also ≥ 5.0:1 against white and dark primaries
 * ≥ 11.8:1 against #121212, so accent icons and ring arcs stay
 * visible in both themes for every colour.
 *
 * Migration: the old saturated set (BLUE/RED/GREEN/GREY/
 * ORANGE/PURPLE) is gone. A stored old name fails `valueOf` and
 * (YELLOW now names the lemon accent above and RED the pastel
 * red, so a stored old explicit yellow/red choice lands on
 * lemon/pastel-red instead of SILVER.)
 * [AppPrefs] falls back to SILVER — no crash, no stale accent.
 * When SILVER became the default, only a never-explicitly-chosen
 * default was filled in as SILVER (the old PEACH default was never
 * persisted, so any stored colour is an explicit Customization
 * choice and stands) — see [AppPrefs].
 */
enum class AccentColor(
    val bubble: Color,
    val onBubble: Color,
    val primaryLight: Color,
    val onPrimaryLight: Color,
    val primaryDark: Color,
    val onPrimaryDark: Color,
    val ring: Color,
    /** Closest heart emoji to this accent — the default heart
     * colour follows the theme (see HEART_COLOUR_THEME). */
    val heartEmoji: String,
    /** Dark-theme fill when [bubble] would sink into the dark
     * background (BLACK only); null = [bubble] in both themes. */
    val bubbleDark: Color? = null,
) {
    SILVER(
        bubble = Color(0xFFD9DDE2),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF67707A),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFD9DDE2),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFB7BFC7),
        heartEmoji = "🤍",
    ),
    BEIGE(
        bubble = Color(0xFFE4DBD2),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF846A4F),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFE4DBD2),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFD7C9BC),
        heartEmoji = "🤎",
    ),
    PEACH(
        bubble = Color(0xFFFFD9B8),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFFB35300),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFFFD9B8),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFFFC694),
        heartEmoji = "🧡",
    ),
    RED(
        bubble = Color(0xFFF7B0AB),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFFD52215),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFF7B0AB),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFF2857D),
        heartEmoji = "❤️",
    ),
    PINK(
        bubble = Color(0xFFFCBADE),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFFD60979),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFFCBADE),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFFB98CE),
        heartEmoji = "🩷",
    ),
    LAVENDER(
        bubble = Color(0xFFDBC6F1),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF8F4DD3),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFDBC6F1),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFC9A9EA),
        heartEmoji = "💜",
    ),
    ICE(
        bubble = Color(0xFFCBE5FE),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF046DD3),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFCBE5FE),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFA8D3FD),
        heartEmoji = "💙",
    ),
    OLIVE(
        bubble = Color(0xFFD9E4B8),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF64751F),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFD9E4B8),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFB7C98A),
        heartEmoji = "💚",
    ),
    YELLOW(
        bubble = Color(0xFFEFE0A3),
        onBubble = Color(0xFF0A0A0A),
        primaryLight = Color(0xFF7D6408),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFEFE0A3),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFFCDB254),
        heartEmoji = "💛",
    ),
    BLACK(
        bubble = Color(0xFF1C1C1E),
        onBubble = Color(0xFFFAFAFA),
        primaryLight = Color(0xFF1C1C1E),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryDark = Color(0xFFE5E5E5),
        onPrimaryDark = Color(0xFF0A0A0A),
        ring = Color(0xFF48484A),
        heartEmoji = "🖤",
        bubbleDark = Color(0xFF2C2C2E),
    ),
    ;

    /** The fill colour for the given theme. */
    fun bubbleFor(dark: Boolean): Color =
        if (dark) bubbleDark ?: bubble else bubble
}
