package dev.tuner.app.core.boost

/**
 * Metadata for non-root package freeze/debloat entries on TECNO KE5 (Android 10, 2GB RAM, HiOS).
 */
data class DebloatEntry(
    val packageName: String,
    val label: String,
    val ramHint: String,
    val ffEffect: String,
    val warning: String? = null,
    val requiresConfirm: Boolean = false,
)

object DebloatCatalog {
    const val GMS_PACKAGE = "com.google.android.gms"

    /**
     * Packages that MUST NEVER be disabled or listed in debloat controls.
     */
    val NEVER_TOUCH: Set<String> = setOf(
        "com.transsion.batterylab",
        "com.transsion.zahooc",
        "com.android.systemui",
        "com.android.settings",
        "com.android.launcher",
        "com.android.launcher3",
        "com.transsion.hilauncher",
        "com.transsion.xoslauncher",
        "com.android.providers.settings",
        "com.android.providers.contacts",
        "com.android.providers.media",
        "com.android.providers.telephony",
    )

    /**
     * Heavy background services that reclaim substantial RAM on 2GB devices during matches.
     */
    val HEAVY_FREEZE: List<DebloatEntry> = listOf(
        DebloatEntry(
            packageName = GMS_PACKAGE,
            label = "Google Play Services",
            ramHint = "~180–300 MB RAM",
            ffEffect = "Biggest RAM drop + fewer mid-match GC spikes on 2GB devices.",
            warning = "Stops Google sign-in, Play Store, and push notifications until RESTORE ALL. Use Facebook/Email login in Free Fire.",
            requiresConfirm = true,
        ),
        DebloatEntry(
            packageName = "com.google.android.apps.docs",
            label = "Google Drive / Docs",
            ramHint = "~40–80 MB RAM",
            ffEffect = "Stops background Drive/Docs sync during matches.",
            warning = "Drive/Docs sync pauses until re-enabled.",
        ),
        DebloatEntry(
            packageName = "com.google.android.apps.maps",
            label = "Google Maps",
            ramHint = "~60–110 MB RAM",
            ffEffect = "Stops background location indexing and cache workers.",
            warning = "Maps navigation paused until re-enabled.",
        ),
        DebloatEntry(
            packageName = "com.facebook.katana",
            label = "Facebook",
            ramHint = "~120–220 MB RAM",
            ffEffect = "Stops heavy Meta background feed & prefetch jobs.",
            warning = "Notifications pause until re-enabled or RESTORE ALL.",
        ),
        DebloatEntry(
            packageName = "com.google.android.marvin.talkback",
            label = "TalkBack",
            ramHint = "~25–45 MB RAM",
            ffEffect = "Eliminates screen-reader touch interception lag.",
            warning = "Only freeze if you do not rely on TalkBack accessibility.",
        ),
    ).filter { it.packageName !in NEVER_TOUCH }

    /**
     * Exact 18 safe TECNO / HiOS bloatware packages that can be disabled per-user without bricking.
     */
    val SAFE_TECNO: List<DebloatEntry> = listOf(
        DebloatEntry(
            packageName = "com.transsnet.store",
            label = "Palm Store",
            ramHint = "~35–70 MB RAM",
            ffEffect = "Stops background store update checks & promos.",
        ),
        DebloatEntry(
            packageName = "net.bat.store",
            label = "AHA Games / BAT Store",
            ramHint = "~30–60 MB RAM",
            ffEffect = "Stops background game store ads & preloads.",
        ),
        DebloatEntry(
            packageName = "com.transsion.statisticalsales",
            label = "Transsion Sales Stats",
            ramHint = "~10–20 MB RAM",
            ffEffect = "Stops vendor telemetry wakeups.",
        ),
        DebloatEntry(
            packageName = "com.transsion.tecnospot",
            label = "TECNO Spot",
            ramHint = "~25–45 MB RAM",
            ffEffect = "Stops community feed background polling.",
        ),
        DebloatEntry(
            packageName = "com.transsion.carlcare",
            label = "Carlcare",
            ramHint = "~20–35 MB RAM",
            ffEffect = "Stops warranty app background checks.",
        ),
        DebloatEntry(
            packageName = "com.transsion.trancare",
            label = "TranCare",
            ramHint = "~15–30 MB RAM",
            ffEffect = "Stops idle device diagnostics service.",
        ),
        DebloatEntry(
            packageName = "com.transsion.hiparty",
            label = "HiParty",
            ramHint = "~20–35 MB RAM",
            ffEffect = "Frees idle multimedia sync process.",
        ),
        DebloatEntry(
            packageName = "com.transsion.letswitch",
            label = "Mobile Cloner",
            ramHint = "~15–25 MB RAM",
            ffEffect = "Stops dormant transfer helper.",
        ),
        DebloatEntry(
            packageName = "com.transsion.childmode",
            label = "Child Mode",
            ramHint = "~15–25 MB RAM",
            ffEffect = "Removes unused parental mode service.",
        ),
        DebloatEntry(
            packageName = "com.transsion.fmradio",
            label = "FM Radio",
            ramHint = "~10–20 MB RAM",
            ffEffect = "Prevents unused radio receiver service from lingering.",
        ),
        DebloatEntry(
            packageName = "com.transsion.repaircard",
            label = "Repair Card",
            ramHint = "~10–15 MB RAM",
            ffEffect = "Stops idle support card daemon.",
        ),
        DebloatEntry(
            packageName = "com.transsion.beez",
            label = "Beez",
            ramHint = "~20–40 MB RAM",
            ffEffect = "Stops background audio/social app polling.",
        ),
        DebloatEntry(
            packageName = "com.transsion.tabe",
            label = "Tabe",
            ramHint = "~15–30 MB RAM",
            ffEffect = "Reduces minor background RAM footprint.",
        ),
        DebloatEntry(
            packageName = "com.transsion.teop",
            label = "Teop",
            ramHint = "~15–30 MB RAM",
            ffEffect = "Stops unused Transsion helper process.",
        ),
        DebloatEntry(
            packageName = "com.idea.questionnaire",
            label = "Idea Questionnaire",
            ramHint = "~10–20 MB RAM",
            ffEffect = "Stops survey prompt wakeups.",
        ),
        DebloatEntry(
            packageName = "com.facebook.services",
            label = "Facebook Services",
            ramHint = "~35–65 MB RAM",
            ffEffect = "Stops background Meta telemetry & pre-caching.",
            warning = "Does not affect Free Fire Facebook login if Chrome/app is installed.",
        ),
        DebloatEntry(
            packageName = "com.facebook.system",
            label = "Facebook App Installer",
            ramHint = "~20–35 MB RAM",
            ffEffect = "Stops silent Facebook update background runs.",
        ),
        DebloatEntry(
            packageName = "com.facebook.appmanager",
            label = "Facebook App Manager",
            ramHint = "~25–45 MB RAM",
            ffEffect = "Frees persistent Meta app manager process.",
        ),
    ).filter { it.packageName !in NEVER_TOUCH }

    val ALL_FREEZABLE: List<DebloatEntry> = (HEAVY_FREEZE + SAFE_TECNO)
        .filter { it.packageName !in NEVER_TOUCH }
        .distinctBy { it.packageName }

    fun isProtected(packageName: String): Boolean = packageName in NEVER_TOUCH
}
