package dev.tuner.app.navigation

import dev.tuner.app.ui.components.TunerIconKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val ROUTE_BOOTSTRAP = "bootstrap"

/**
 * Short @SerialName values keep Navigation Compose's generated destination IDs
 * (serialName.hashCode()) inside Android's non-resource range (1..0x00FFFFFF),
 * preventing AssetManager "No package ID XX found for resource ID" log errors.
 */
@Serializable
sealed interface TunerRoute {
    @Serializable
    @SerialName("boot")
    data object Bootstrap : TunerRoute

    @Serializable
    @SerialName("tune")
    data object Tuner : TunerRoute

    @Serializable
    @SerialName("expl")
    data object Explorer : TunerRoute

    @Serializable
    @SerialName("curv")
    data object Curve : TunerRoute

    @Serializable
    @SerialName("shpr")
    data object Shaper : TunerRoute

    @Serializable
    @SerialName("lock")
    data object Locks : TunerRoute

    @Serializable
    @SerialName("cwiz")
    data object CircleWizard : TunerRoute

    @Serializable
    @SerialName("wiz")
    data object Wizard : TunerRoute

    @Serializable
    @SerialName("sh")
    data object Shell : TunerRoute

    @Serializable
    @SerialName("tele")
    data object Telemetry : TunerRoute

    @Serializable
    @SerialName("prof")
    data object Profiles : TunerRoute

    @Serializable
    @SerialName("alog")
    data object AuditLog : TunerRoute

    @Serializable
    @SerialName("sets")
    data object Settings : TunerRoute
}

data class TunerDestination(
    val route: TunerRoute,
    val title: String,
    val shortLabel: String,
    val icon: TunerIconKind,
    val testTag: String,
)

val tunerDestinations: List<TunerDestination> = listOf(
    TunerDestination(
        route = TunerRoute.Tuner,
        title = "TUNER",
        shortLabel = "TUNE",
        icon = TunerIconKind.TUNER,
        testTag = "nav_tuner",
    ),
    TunerDestination(
        route = TunerRoute.Explorer,
        title = "EXPLORER",
        shortLabel = "EXPL",
        icon = TunerIconKind.EXPLORER,
        testTag = "nav_explorer",
    ),
    TunerDestination(
        route = TunerRoute.Curve,
        title = "CURVE",
        shortLabel = "CURV",
        icon = TunerIconKind.CURVE,
        testTag = "nav_curve",
    ),
    TunerDestination(
        route = TunerRoute.Shaper,
        title = "SHAPER",
        shortLabel = "SHAP",
        icon = TunerIconKind.SHAPER,
        testTag = "nav_shaper",
    ),
    TunerDestination(
        route = TunerRoute.Locks,
        title = "LOCKS",
        shortLabel = "LOCK",
        icon = TunerIconKind.LOCK,
        testTag = "nav_locks",
    ),
    TunerDestination(
        route = TunerRoute.Shell,
        title = "SHELL",
        shortLabel = "SH",
        icon = TunerIconKind.SHELL,
        testTag = "nav_shell",
    ),
    TunerDestination(
        route = TunerRoute.Telemetry,
        title = "TELEMETRY",
        shortLabel = "TELE",
        icon = TunerIconKind.TELEMETRY,
        testTag = "nav_telemetry",
    ),
    TunerDestination(
        route = TunerRoute.Profiles,
        title = "PROFILES",
        shortLabel = "PROF",
        icon = TunerIconKind.PROFILES,
        testTag = "nav_profiles",
    ),
    TunerDestination(
        route = TunerRoute.Settings,
        title = "SETTINGS",
        shortLabel = "SET",
        icon = TunerIconKind.SETTINGS,
        testTag = "nav_settings",
    ),
)
