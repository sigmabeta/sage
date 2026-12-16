package net.sigmabeta.sage.localservice.server

import io.ktor.server.application.createApplicationPlugin
import net.sigmabeta.sage.localservice.ApiContract

/** Configuration of [ApiVersionHeader]. */
class ApiVersionHeaderConfig {
    /** The contract whose header and version every response carries. Required. */
    var contract: ApiContract? = null
}

/**
 * Adds the [ApiContract]'s version header to every response, errors and unknown routes included, so a client can
 * check the version before it reads anything else.
 *
 * ```kotlin
 * install(ApiVersionHeader) { contract = ApiContract(versionHeader = "My-App-Api-Version") }
 * ```
 */
val ApiVersionHeader = createApplicationPlugin("ApiVersionHeader", ::ApiVersionHeaderConfig) {
    val contract = requireNotNull(pluginConfig.contract) { "ApiVersionHeader needs a contract" }
    onCall { call -> call.response.headers.append(contract.versionHeader, contract.version) }
}
