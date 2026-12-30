package net.sigmabeta.sage.perfbench

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The physical device a result was measured on, plus the app build it measured.
 *
 * There is only one fingerprint class — every result comes from a real Android device.
 * [appVersion] makes a result visibly tied to the build it was recorded from without needing a
 * git process in the build.
 *
 * [androidRelease] is the platform release as `ro.build.version.release` reports it, which a custom
 * ROM's [androidBuild] fingerprint can misname (e.g. the manufacturer's old version). [rom] is the
 * custom ROM and its version (e.g. `"LineageOS 24.0"`), left out when no known ROM is found. Both
 * are optional, so documents written before they existed keep their exact shape.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DeviceFingerprint(
    val manufacturer: String,
    val model: String,
    @SerialName("android_build") val androidBuild: String,
    val abi: String,
    @SerialName("thermal_status") val thermalStatus: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("android_release")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val androidRelease: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val rom: String? = null,
)

/** The raw device facts, decoupled from how they were probed so [deviceFingerprint] stays pure. */
data class DeviceEnvironment(
    val manufacturer: String,
    val model: String,
    val androidBuild: String,
    val abi: String,
    val thermalStatus: String,
    val appVersion: String,
    val androidRelease: String? = null,
    val rom: String? = null,
)

/** Builds a [DeviceFingerprint] from probed facts. */
fun deviceFingerprint(environment: DeviceEnvironment): DeviceFingerprint = DeviceFingerprint(
    manufacturer = environment.manufacturer,
    model = environment.model,
    androidBuild = environment.androidBuild,
    abi = environment.abi,
    thermalStatus = environment.thermalStatus,
    appVersion = environment.appVersion,
    androidRelease = environment.androidRelease,
    rom = environment.rom,
)

private val LINEAGE_VERSION = Regex("[A-Za-z0-9][A-Za-z0-9._]*")

/**
 * The ROM label for the value of `ro.lineage.version`, e.g. `"LineageOS 24.0"` for
 * `"24.0-20261221-NIGHTLY-guacamole"`: the part before the first dash, without build date, build
 * type or device. An unreadable or odd value means no known ROM (`null`), never a failure.
 */
fun romFromLineageVersion(value: String?): String? {
    val trimmed = value?.trim().orEmpty()
    val version = trimmed.substringBefore('-')
    val valid = trimmed.isNotEmpty() &&
        trimmed.none { it.isWhitespace() } &&
        '-' in trimmed &&
        LINEAGE_VERSION.matches(version)
    return if (valid) "LineageOS $version" else null
}
