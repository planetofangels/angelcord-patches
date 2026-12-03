package app.angelcord.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel

private const val BRIDGE = "Lcom/facebook/react/bridge/"
private const val PROMISE = "${BRIDGE}Promise;"
private const val CALLBACK = "${BRIDGE}Callback;"

/** What a telemetry method answers instead of doing its work. */
internal enum class Answer {
    VOID, TRUE, FALSE, NULL, SELF, EMPTY_STRING, EMPTY_MAP,
    PROMISE_NULL, PROMISE_TRUE, PROMISE_FALSE, PROMISE_EMPTY_ARRAY, AD_ID_MAP,
    CALLBACK_NULL, CALLBACK_FALSE, CALLBACK_EMPTY_STRING, AF_SUCCESS,
}

/** A method found by its stable name: React Native modules keep theirs because JS calls them by name. */
internal data class Stub(
    val owner: String,
    val name: String,
    val parameters: List<String>?,
    val answer: Answer,
)

/**
 * Builds the smali that answers [answer] and returns. Uses only local registers (v0..), so the
 * method's parameters stay untouched when the stub is skipped. Returns the code and how many
 * locals it needs.
 */
private fun stubCode(method: MutableMethod, answer: Answer): Pair<String, Int> {
    val lastParam = "p${method.parameterRegisters() - 1}"
    val ret = method.returnType
    // Small methods can pass the parameter register straight to invoke-interface (4-bit registers);
    // bigger ones copy it into v1 first, which needs a second free local.
    val direct = (method.implementation?.registerCount ?: 99) <= 16
    fun call(iface: String, sig: String, value: String) =
        if (direct) {
            "$value\ninvoke-interface {$lastParam, v0}, $iface->$sig\nreturn-void" to 1
        } else {
            "move-object/from16 v1, $lastParam\n$value\ninvoke-interface {v1, v0}, $iface->$sig\nreturn-void" to 2
        }
    fun promise(value: String) = call(PROMISE, "resolve(Ljava/lang/Object;)V", value)
    fun callback(value: String) = call(
        CALLBACK, "invoke([Ljava/lang/Object;)V",
        "$value\nfilled-new-array {v0}, [Ljava/lang/Object;\nmove-result-object v0",
    )
    val createMap = "invoke-static {}, ${BRIDGE}Arguments;->createMap()${BRIDGE}WritableMap;\nmove-result-object v0"
    return when (answer) {
        Answer.VOID -> "return-void" to 1
        Answer.TRUE -> "const/4 v0, 0x1\nreturn v0" to 1
        Answer.FALSE -> "const/4 v0, 0x0\nreturn v0" to 1
        Answer.NULL -> "const/4 v0, 0x0\nreturn-object v0" to 1
        Answer.SELF -> "move-object/from16 v0, p0\nreturn-object v0" to 1
        Answer.EMPTY_STRING -> "const-string v0, \"\"\nreturn-object v0" to 1
        Answer.EMPTY_MAP -> "$createMap\nreturn-object v0" to 1
        Answer.PROMISE_NULL -> promise("const/4 v0, 0x0")
        Answer.PROMISE_TRUE -> promise("sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;")
        Answer.PROMISE_FALSE -> promise("sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;")
        Answer.PROMISE_EMPTY_ARRAY -> promise(
            "invoke-static {}, ${BRIDGE}Arguments;->createArray()${BRIDGE}WritableArray;\nmove-result-object v0",
        )
        // What Android reports after "Delete advertising ID": no ID, limited ad tracking.
        Answer.AD_ID_MAP ->
            "$createMap\nconst-string v1, \"googleAdvertisingId\"\n" +
                "invoke-interface {v0, v1}, ${BRIDGE}WritableMap;->putNull(Ljava/lang/String;)V\n" +
                "const-string v1, \"isLimitAdTrackingEnabled\"\nconst/4 v2, 0x1\n" +
                "invoke-interface {v0, v1, v2}, ${BRIDGE}WritableMap;->putBoolean(Ljava/lang/String;Z)V\n" +
                "move-object/from16 v1, $lastParam\n" +
                "invoke-interface {v1, v0}, $PROMISE->resolve(Ljava/lang/Object;)V\nreturn-void" to 3
        Answer.CALLBACK_NULL -> callback("const/4 v0, 0x0")
        Answer.CALLBACK_FALSE -> callback("sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;")
        Answer.CALLBACK_EMPTY_STRING -> callback("const-string v0, \"\"")
        Answer.AF_SUCCESS ->
            "move-object/from16 v0, $lastParam\nif-eqz v0, :ac_af_done\n" +
                "invoke-interface {v0}, Lcom/appsflyer/attribution/AppsFlyerRequestListener;->onSuccess()V\n" +
                ":ac_af_done\nreturn-void" to 1
    }.also { (_, needed) ->
        // Sanity: the answer must fit the method's return type.
        val fits = when (answer) {
            Answer.VOID, Answer.AF_SUCCESS, Answer.PROMISE_NULL, Answer.PROMISE_TRUE, Answer.PROMISE_FALSE,
            Answer.PROMISE_EMPTY_ARRAY, Answer.AD_ID_MAP, Answer.CALLBACK_NULL, Answer.CALLBACK_FALSE,
            Answer.CALLBACK_EMPTY_STRING -> ret == "V"
            Answer.TRUE, Answer.FALSE -> ret == "Z"
            Answer.EMPTY_STRING -> ret == "Ljava/lang/String;"
            Answer.EMPTY_MAP -> ret == "${BRIDGE}WritableMap;"
            Answer.NULL, Answer.SELF -> ret.startsWith("L") || ret.startsWith("[")
        }
        check(fits) { "${method.definingClass}->${method.name} returns $ret, can't answer $answer" }
        check(needed >= 0)
    }
}

/**
 * Adds a stub at the start of [method] that runs only while "Disable telemetry" is on
 * (Settings.telemetryOff()). When it is off, the original code runs untouched.
 */
internal fun installTelemetryStub(method: MutableMethod, answer: Answer) {
    val (code, needed) = stubCode(method, answer)
    val locals = method.localRegisters()
    check(locals >= needed) {
        "${method.definingClass}->${method.name}: needs $needed free registers, has $locals"
    }
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static {}, $SETTINGS->telemetryOff()Z
            move-result v0
            if-eqz v0, :ac_original
        """ + "\n" + code,
        ExternalLabel("ac_original", method.getInstruction(0)),
    )
}

private fun l(vararg types: String) = types.toList()

/** React Native modules whose only job is crash reports, telemetry or tracking. */
private val moduleStubs = listOf(
    // Crash reporting (Sentry through Discord's own module).
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "initializeManager", l(), Answer.VOID),
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "getDidCrashDuringPreviousExecution", l(CALLBACK), Answer.CALLBACK_FALSE),
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "getLastCrashReport", l(CALLBACK), Answer.CALLBACK_NULL),
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "getSystemLog", l(CALLBACK), Answer.CALLBACK_EMPTY_STRING),
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "setUser", null, Answer.VOID),
    Stub("Lcom/discord/crash_reporting/CrashReportingModule;", "markCrashHandled", null, Answer.VOID),
    Stub("Lcom/discord/crash_reporting/CrashReporting;", "addBreadcrumbBatchBinary", null, Answer.VOID),
    Stub("Lcom/discord/crash_reporting/CrashReporting;", "libdiscoreAddBreadcrumb", null, Answer.VOID),
    Stub("Lcom/discord/crash_reporting/TelemetryRingModule;", "append", null, Answer.VOID),
    Stub("Lcom/discord/crash_reporting/TelemetryRingModule;", "snapshot", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/android/core/SentryInitProvider;", "onCreate", l(), Answer.TRUE),
    // Sentry's React Native bridge.
    Stub("Lio/sentry/react/RNSentryModule;", "initNativeSdk", null, Answer.PROMISE_FALSE),
    Stub("Lio/sentry/react/RNSentryModule;", "captureEnvelope", null, Answer.PROMISE_TRUE),
    Stub("Lio/sentry/react/RNSentryModule;", "captureReplay", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "captureScreenshot", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchViewHierarchy", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchNativeDeviceContexts", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchNativeAppStart", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchNativeFrames", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchNativeLogAttributes", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "fetchModules", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "initNativeReactNavigationNewFrameTracking", null, Answer.PROMISE_NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "addBreadcrumb", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setContext", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setExtra", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setTag", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setAttribute", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setAttributes", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "setUser", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "enableNativeFramesTracking", null, Answer.VOID),
    Stub("Lio/sentry/react/RNSentryModule;", "startProfiling", null, Answer.EMPTY_MAP),
    Stub("Lio/sentry/react/RNSentryModule;", "stopProfiling", null, Answer.EMPTY_MAP),
    Stub("Lio/sentry/react/RNSentryModule;", "getCurrentReplayId", null, Answer.NULL),
    Stub("Lio/sentry/react/RNSentryModule;", "setActiveSpanId", null, Answer.FALSE),
    // Touch logging, smoothness ("jank") stats, metrics and startup timing.
    Stub("Lcom/discord/analytics/touch/TouchEventAnalyticsModule;", "enableTouchLogging", l(), Answer.VOID),
    Stub("Lcom/discord/analytics/touch/TouchEventAnalyticsModule;", "onEventRecognized", null, Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankStatsModule;", "requestReport", l(), Answer.NULL),
    Stub("Lcom/discord/jank_stats/JankStatsModule;", "startTracking", l(), Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "beginScreenTransition", l(), Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "nameCurrentScreen", null, Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "setScreenContext", null, Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "settleCurrentScreen", l(), Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "hydrateLaunchId", null, Answer.VOID),
    Stub("Lcom/discord/jank_stats/JankSessionModule;", "getPendingReports", null, Answer.PROMISE_EMPTY_ARRAY),
    Stub("Lcom/discord/tti_manager/TTIModule;", "getAndroidArtProfileTelemetry", null, Answer.PROMISE_NULL),
    Stub("Lcom/discord/tti_manager/TTIManagerModule;", "getAllNativeTimestamps", null, Answer.PROMISE_EMPTY_ARRAY),
    Stub("Lcom/discord/tti_manager/TTIManagerModule;", "trackTTILogged", l(), Answer.VOID),
    // Advertising ID and install source.
    Stub("Lcom/discord/ads/AdsModule;", "getGoogleAdvertisingId", null, Answer.AD_ID_MAP),
    Stub("Lcom/discord/analytics/InstallReferrerModule;", "get", null, Answer.PROMISE_NULL),
)

/** AppsFlyer's public API. Its implementation class is obfuscated, so it's found as the subclass of AppsFlyerLib. */
private val appsFlyerStubs = listOf(
    "init" to Answer.SELF, "isStopped" to Answer.TRUE, "logSession" to Answer.VOID, "logLocation" to Answer.VOID,
    "logAdRevenue" to Answer.VOID, "setCustomerIdAndLogSession" to Answer.VOID,
    "updateServerUninstallToken" to Answer.VOID, "performOnAppAttribution" to Answer.VOID,
    "performOnDeepLinking" to Answer.VOID, "setAdditionalData" to Answer.VOID, "setAndroidIdData" to Answer.VOID,
    "setImeiData" to Answer.VOID, "setOaidData" to Answer.VOID, "setCustomerUserId" to Answer.VOID,
    "setPhoneNumber" to Answer.VOID, "setUserEmails" to Answer.VOID, "setPartnerData" to Answer.VOID,
    "getAppsFlyerUID" to Answer.EMPTY_STRING, "getAttributionId" to Answer.EMPTY_STRING,
)

private fun BytecodePatchContext.installStubs(stubs: List<Stub>): Pair<Int, List<String>> {
    var ok = 0
    val missing = mutableListOf<String>()
    for (stub in stubs) {
        val classDef = runCatching { mutableClassDefBy(stub.owner) }.getOrNull()
        val methods = classDef?.methods?.filter { m ->
            m.name == stub.name && m.implementation != null &&
                (stub.parameters == null || m.parameterTypes.map(CharSequence::toString) == stub.parameters)
        }.orEmpty()
        if (methods.isEmpty()) {
            missing += "${stub.owner.substringAfterLast('/').trimEnd(';')}.${stub.name}"
            continue
        }
        for (m in methods) {
            try {
                installTelemetryStub(m, stub.answer)
                ok++
            } catch (t: Throwable) {
                missing += "${stub.name}: ${t.message}"
            }
        }
    }
    return ok to missing
}

@Suppress("unused")
val disableTelemetryPatch = bytecodePatch(
    name = "Disable telemetry",
    description = "Blocks Discord's analytics, crash reports (Sentry), performance and touch logging, " +
        "AppsFlyer install tracking, the advertising ID and the install referrer. It can be switched off " +
        "in AngelCord settings (with a warning); it is on by default.",
) {
    compatibleWith(COMPATIBILITY_DISCORD)
    dependsOn(extensionPatch)

    execute {
        guarded("telemetry modules") {
            val (n, missing) = installStubs(moduleStubs)
            println("[angelcord] telemetry modules: $n stubs, missing: $missing")
            check(n > moduleStubs.size / 2) { "only $n of ${moduleStubs.size} found: $missing" }
        }

        guarded("AppsFlyer") {
            var impl: String? = null
            classDefForEach { if (it.superclass == "Lcom/appsflyer/AppsFlyerLib;") impl = it.type }
            val owner = impl ?: error("AppsFlyer implementation not found")
            val stubs = appsFlyerStubs.map { (name, answer) -> Stub(owner, name, null, answer) }
            // start/logEvent with a listener report success; the others just return.
            val withListener = listOf("start", "logEvent").flatMap { name ->
                mutableClassDefBy(owner).methods.filter { it.name == name }.map { m ->
                    val listener = m.parameterTypes.lastOrNull()?.toString() == "Lcom/appsflyer/attribution/AppsFlyerRequestListener;"
                    Stub(owner, name, m.parameterTypes.map(CharSequence::toString), if (listener) Answer.AF_SUCCESS else Answer.VOID)
                }
            }
            val (n, missing) = installStubs(stubs + withListener)
            println("[angelcord] AppsFlyer ($owner): $n stubs, missing: $missing")
            check(n > 0) { "no AppsFlyer methods stubbed" }
        }

        guarded("Sentry DSNs") {
            // Every Sentry address in the app goes through Privacy.dsn, which empties it while
            // telemetry is off. An empty DSN turns the Sentry SDK off.
            val n = filterStrings(
                match = { it.contains("ingest.sentry.io") || it.contains("/error-reporting-proxy/") },
                filter = "$PRIVACY->dsn(Ljava/lang/String;)Ljava/lang/String;",
            )
            check(n > 0) { "no Sentry DSN found" }
            println("[angelcord] Sentry DSNs: $n")
        }

        guarded("JS network filter") {
            // Every fetch/XHR from Discord's JavaScript passes NetworkingModule.sendRequest. Privacy.url
            // points tracking endpoints at an address that doesn't exist; Privacy.headers trims device
            // details and applies the timezone/region choice.
            val method = mutableClassDefBy("Lcom/facebook/react/modules/network/NetworkingModule;")
                .methods.single { it.name == "sendRequest" && it.parameterTypes.size == 9 }
            // p0 this, p1 method, p2 url, p3-p4 requestId (double), p5 headers, ...
            // sendRequest has no spare registers: the headers are handed over first (kept per thread),
            // then the URL check reads them.
            method.addInstructions(
                0,
                """
                    invoke-static/range { p5 .. p5 }, $PRIVACY->requestHeaders(${BRIDGE}ReadableArray;)V
                    invoke-static/range { p2 .. p2 }, $PRIVACY->url(Ljava/lang/String;)Ljava/lang/String;
                    move-result-object p2
                    invoke-static/range { p5 .. p5 }, $PRIVACY->headers(${BRIDGE}ReadableArray;)${BRIDGE}ReadableArray;
                    move-result-object p5
                """,
            )
        }

        guarded("OkHttp filter") {
            // Backup layer for Discord's native (Java/Kotlin) requests: OkHttp's bridge interceptor runs for
            // every OkHttp request. Privacy.checkOkHttp throws IOException for tracking endpoints, so the
            // call fails like a network error.
            val i = findOkHttpInterceptor()
            check(i.method.localRegisters() >= 3) { "interceptor has too few free registers" }
            i.method.addInstructions(
                0,
                """
                    move-object/from16 v0, p1
                    iget-object v0, v0, ${i.request}
                    iget-object v1, v0, ${i.headersField}
                    const-string v2, "User-Agent"
                    invoke-virtual { v1, v2 }, ${i.headerGet}
                    move-result-object v1
                    invoke-static { v0, v1 }, $PRIVACY->checkOkHttp(Ljava/lang/Object;Ljava/lang/String;)V
                """,
            )
            println("[angelcord] OkHttp filter: ${i.type}->${i.method.name}")
        }

        guarded("install referrer service") {
            val n = filterStrings(
                match = { it == "com.google.android.finsky.BIND_GET_INSTALL_REFERRER_SERVICE" },
                filter = "$PRIVACY->referrerAction(Ljava/lang/String;)Ljava/lang/String;",
            )
            check(n > 0) { "referrer service not found" }
        }
    }
}

@Suppress("unused")
val spoofTimezoneRegionPatch = bytecodePatch(
    name = "Timezone and region spoofing",
    description = "Lets you choose which timezone and region Discord sees, in AngelCord settings → Privacy. " +
        "Off until you pick something.",
) {
    compatibleWith(COMPATIBILITY_DISCORD)
    dependsOn(extensionPatch)

    execute {
        guarded("timezone") {
            val n = redirectCalls(
                isTarget = {
                    it.definingClass == "Ljava/util/TimeZone;" && it.name == "getDefault" && it.parameterTypes.isEmpty()
                },
                replacement = "$PRIVACY->timeZone()Ljava/util/TimeZone;",
                inClass = { !it.type.startsWith("Landroid") && !it.type.startsWith("Ljava") },
            )
            check(n > 0) { "no TimeZone.getDefault calls" }
            println("[angelcord] timezone: $n calls")
        }
        guarded("region") {
            val n = redirectCalls(
                isTarget = {
                    it.definingClass == "Ljava/util/Locale;" && it.name == "getDefault" && it.parameterTypes.isEmpty()
                },
                replacement = "$PRIVACY->locale()Ljava/util/Locale;",
                inClass = { !it.type.startsWith("Landroid") && !it.type.startsWith("Ljava") },
            )
            check(n > 0) { "no Locale.getDefault calls" }
            println("[angelcord] region: $n calls")
        }
    }
}
