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
    @SerialName("bost")
    data object Boost : TunerRoute

    @Serializable
    @SerialName("pro")
    data object Pro : TunerRoute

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
        title = "SENSI",
        shortLabel = "SENSI",
        icon = TunerIconKind.TUNER,
        testTag = "nav_sensi",
    ),
    TunerDestination(
        route = TunerRoute.Boost,
        title = "BOOST",
        shortLabel = "BOOST",
        icon = TunerIconKind.BOOST,
        testTag = "nav_boost",
    ),
    TunerDestination(
        route = TunerRoute.Curve,
        title = "CURVE",
        shortLabel = "CURVE",
        icon = TunerIconKind.CURVE,
        testTag = "nav_curve",
    ),
    TunerDestination(
        route = TunerRoute.Pro,
        title = "PRO",
        shortLabel = "PRO",
        icon = TunerIconKind.PRO,
        testTag = "nav_pro",
    ),
)
