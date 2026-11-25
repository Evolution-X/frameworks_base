/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package com.android.systemui.shared.clocks

import android.app.ActivityManager
import android.app.UserSwitchObserver
import android.app.customization.clock.ClockDescription
import android.app.customization.clock.ClockManager
import android.app.customization.clock.IClockManagerCallback
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.PersistableBundle
import android.os.Trace
import android.os.UserHandle
import android.provider.Settings
import androidx.annotation.OpenForTesting
import com.android.systemui.log.LogcatOnlyMessageBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.core.Logger
import com.android.systemui.log.core.MessageBuffer
import com.android.systemui.plugins.PluginLifecycleManager
import com.android.systemui.plugins.PluginListener
import com.android.systemui.plugins.PluginManager
import com.android.systemui.plugins.keyguard.VPointF
import com.android.systemui.plugins.keyguard.VRectF
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAssets
import com.android.systemui.plugins.keyguard.ui.clocks.ClockController
import com.android.systemui.plugins.keyguard.ui.clocks.ClockEventListener
import com.android.systemui.plugins.keyguard.ui.clocks.ClockId
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMessageBuffers
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMetadata
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPickerConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProvider
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderEventListener
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderPlugin
import com.android.systemui.plugins.keyguard.ui.clocks.ClockSettings
import com.android.systemui.util.ThreadAssert
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val KEY_TIMESTAMP = "appliedTimestamp"
private val KNOWN_PLUGINS: Map<String, List<ClockMetadata>> =
    mapOf(
        "com.android.systemui.clocks.atlas" to listOf(ClockMetadata("DIGITAL_CLOCK_ATLAS")),
        "com.android.systemui.clocks.bignum" to listOf(ClockMetadata("ANALOG_CLOCK_BIGNUM")),
        "com.android.systemui.clocks.calligraphy" to
            listOf(ClockMetadata("DIGITAL_CLOCK_CALLIGRAPHY")),
        "com.android.systemui.clocks.flex" to listOf(ClockMetadata("DIGITAL_CLOCK_FLEX")),
        "com.android.systemui.clocks.growth" to listOf(ClockMetadata("DIGITAL_CLOCK_GROWTH")),
        "com.android.systemui.clocks.inflate" to listOf(ClockMetadata("DIGITAL_CLOCK_INFLATE")),
        "com.android.systemui.clocks.metro" to listOf(ClockMetadata("DIGITAL_CLOCK_METRO")),
        "com.android.systemui.clocks.numoverlap" to
            listOf(ClockMetadata("DIGITAL_CLOCK_NUMBEROVERLAP")),
        "com.android.systemui.clocks.weather" to listOf(ClockMetadata("DIGITAL_CLOCK_WEATHER")),
    )
private const val TRACE_CLOCK_CHANGE = "LOCKSCREEN_CLOCK_CHANGE"
private const val TRACE_STYLE_CHANGE = "LOCKSCREEN_CLOCK_STYLE_CHANGE"

private fun <TKey : Any, TVal : Any> ConcurrentHashMap<TKey, TVal>.concurrentGetOrPut(
    key: TKey,
    value: TVal,
    onNew: (TVal) -> Unit,
): TVal {
    val result = this.putIfAbsent(key, value)
    if (result == null) {
        onNew(value)
    }
    return result ?: value
}

/** ClockRegistry aggregates providers and plugins */
open class ClockRegistry(
    val context: Context,
    val pluginManager: PluginManager,
    val scope: CoroutineScope,
    val mainDispatcher: CoroutineDispatcher,
    val bgDispatcher: CoroutineDispatcher,
    val handleAllUsers: Boolean,
    defaultClockProvider: ClockProvider,
    private val fallbackClockId: ClockId = DEFAULT_CLOCK_ID,
    val clockBuffers: ClockMessageBuffers? = null,
    val keepAllLoaded: Boolean,
    subTag: String,
    val assert: ThreadAssert = ThreadAssert(),
) {
    private val TAG = "${ClockRegistry::class.simpleName} ($subTag)"
    private val logger: Logger =
        Logger(clockBuffers?.infraMessageBuffer ?: LogcatOnlyMessageBuffer(LogLevel.DEBUG), TAG)

    interface ClockChangeListener {
        // Called when the active clock changes
        fun onCurrentClockChanged() {}

        // Called when the list of available clocks changes
        fun onAvailableClocksChanged() {}
    }

    private val replacementMap = ConcurrentHashMap<ClockId, ClockId>()
    private val availableClocks = ConcurrentHashMap<ClockId, ClockInfo>()

    // Managers that have been detached can still have a load callback in flight. Once detached,
    // they must never register clocks again or they will be impossible to clean up.
    private val detachedManagers = mutableSetOf<PluginLifecycleManager<ClockProviderPlugin>>()

    // Managers rejected because one of their clock IDs conflicts with another plugin. Retrying
    // them immediately only creates a load/unload loop, so wait for a state change instead.
    private val failedManagers = mutableSetOf<PluginLifecycleManager<ClockProviderPlugin>>()

    private val clockChangeListeners = mutableListOf<ClockChangeListener>()
    private val settingObserver =
        object : ContentObserver(null) {
            override fun onChange(
                selfChange: Boolean,
                uris: Collection<Uri>,
                flags: Int,
                userId: Int,
            ) {
                scope.launch(bgDispatcher) { querySettings() }
            }
        }

    private val clockChangedListener = ClockManager.OnClockChangedListener {
        scope.launch(bgDispatcher) { querySettings() }
        triggerOnCurrentClockChanged()
        triggerOnAvailableClocksChanged()
    }

    private fun isManagerDetached(
        manager: PluginLifecycleManager<ClockProviderPlugin>
    ): Boolean = synchronized(availableClocks) { manager in detachedManagers }

    private val pluginListener =
        object : PluginListener<ClockProviderPlugin> {
            override val logBuffer: MessageBuffer = logger.buffer

            override fun onPluginAttached(
                manager: PluginLifecycleManager<ClockProviderPlugin>
            ): Boolean {
                if (isManagerDetached(manager)) {
                    logger.w({ "Ignoring attach from detached clock plugin: $str1" }) {
                        str1 = manager.toString()
                    }
                    return false
                }
                synchronized(availableClocks) { failedManagers.remove(manager) }

                if (keepAllLoaded) {
                    // Always load new plugins if requested
                    logger.d({ "Loading clock package: $str1" }) { str1 = manager.packageName }
                    return true
                }

                val knownClocks = KNOWN_PLUGINS[manager.packageName]
                if (knownClocks == null) {
                    logger.w({ "Loading unrecognized clock package: $str1" }) {
                        str1 = manager.packageName
                    }
                    return true
                }

                logger.i({ "Skipping initial load of known clock package: $str1" }) {
                    str1 = manager.packageName
                }

                var isCurrentClock = false
                var isClockListChanged = false
                for (metadata in knownClocks) {
                    val id = metadata.clockId
                    val info =
                        availableClocks.concurrentGetOrPut(id, ClockInfo(metadata, null, manager)) {
                            isClockListChanged = true
                            onConnected(it)
                        }

                    if (manager != info.manager) {
                        logger.e({
                            "Clock Id conflict on attach: " +
                                "$str1 is double registered by $str2 and $str3. " +
                                "Using $str2 since it was attached first."
                        }) {
                            str1 = id
                            str2 = info.manager?.toString() ?: info.provider?.toString()
                            str3 = manager.toString()
                        }
                        continue
                    }

                    isCurrentClock = isCurrentClock || currentClockId == metadata.clockId
                    info.provider = null
                }

                if (isClockListChanged) {
                    triggerOnAvailableClocksChanged()
                }
                verifyLoadedProviders()

                // Load immediately if it's the current clock, otherwise let verifyLoadedProviders
                // load and unload clocks as necessary on the background thread.
                return isCurrentClock
            }

            override fun onPluginLoaded(
                plugin: ClockProviderPlugin,
                pluginContext: Context,
                manager: PluginLifecycleManager<ClockProviderPlugin>,
            ) {
                plugin.initialize(
                    bgDispatcher.asExecutor(),
                    clockBuffers,
                    object : ClockProviderEventListener {
                        override fun onClockAvailabilityChanged() {
                            triggerOnAvailableClocksChanged()
                        }
                    },
                )

                val clocks = plugin.getClocks()
                val disconnected = mutableListOf<ClockInfo>()
                val connected = mutableListOf<ClockInfo>()
                val loaded = mutableListOf<ClockInfo>()
                val conflictIds = mutableListOf<ClockId>()
                var conflictManager: PluginLifecycleManager<ClockProviderPlugin>? = null
                var isClockListChanged = false
                plugin ?: return
                var isDetached = false

                synchronized(availableClocks) {
                    if (manager in detachedManagers) {
                        isDetached = true
                    } else {
                        // Validate every clock before registering any of them. A partial
                        // registration would leave the plugin loaded with only some of its
                        // clocks, which is what turned an update race into a permanent loop.
                        for (clock in clocks) {
                            val info = availableClocks[clock.clockId] ?: continue
                            val owner = info.manager
                            if (owner === manager) {
                                continue
                            }
                            if (owner != null && owner.componentName == manager.componentName) {
                                // A previous instance of this plugin. It is superseded by
                                // the instance currently loading; evict it below.
                                continue
                            }
                            // A null owner is the default clock provider. It always wins.
                            conflictIds.add(clock.clockId)
                            if (conflictManager == null) {
                                conflictManager = owner
                            }
                        }
                    }

                    if (!isDetached && conflictIds.isEmpty()) {
                        failedManagers.remove(manager)

                        // Remove any clocks owned by another instance of the same plugin.
                        // This also repairs a stale registration left behind by an earlier
                        // failed load without requiring a SystemUI restart.
                        val iterator = availableClocks.entries.iterator()
                        while (iterator.hasNext()) {
                            val info = iterator.next().value
                            val owner = info.manager ?: continue
                            if (owner !== manager && owner.componentName == manager.componentName) {
                                disconnected.add(info)
                                iterator.remove()
                            }
                        }

                        if (disconnected.isNotEmpty()) {
                            isClockListChanged = true
                            // Evicting a stale instance may unblock another manager that
                            // previously failed to load.
                            failedManagers.clear()
                        }

                        for (clock in clocks) {
                            val id = clock.clockId
                            val info = availableClocks[id]
                            if (info == null) {
                                val newInfo = ClockInfo(clock, plugin, manager)
                                availableClocks[id] = newInfo
                                connected.add(newInfo)
                                loaded.add(newInfo)
                                isClockListChanged = true
                            } else {
                                info.provider = plugin
                                loaded.add(info)
                            }
                            clock.replacementTarget?.let { replacementMap[id] = it }
                        }
                    } else if (conflictIds.isNotEmpty()) {
                        failedManagers.add(manager)
                    }
                }

                if (isDetached) {
                    logger.w({ "Ignoring late load from detached clock plugin: $str1" }) {
                        str1 = manager.toString()
                    }
                    manager.unloadPlugin()
                    verifyLoadedProviders()
                    return
                }

                if (conflictIds.isNotEmpty()) {
                    logger.e({
                        "Clock Id conflict on load: " +
                            "$str1 is double registered by $str2 and $str3. " +
                            "Rejecting $str3."
                    }) {
                        str1 = conflictIds.joinToString()
                        str2 = conflictManager?.toString() ?: "unknown"
                        str3 = manager.toString()
                    }
                    manager.unloadPlugin()
                    verifyLoadedProviders()
                    return
                }

                if (disconnected.isNotEmpty()) {
                    logger.i(
                        "Replacing ${disconnected.size} stale clock(s) for " +
                            "package ${manager.packageName}"
                    )
                }
                disconnected.forEach(::onDisconnected)
                connected.forEach(::onConnected)
                loaded.forEach(::onLoaded)
                if (isClockListChanged) {
                    triggerOnAvailableClocksChanged()
                }
                verifyLoadedProviders()
            }

            override fun onPluginUnloaded(
                plugin: ClockProviderPlugin,
                manager: PluginLifecycleManager<ClockProviderPlugin>,
            ) {
                plugin ?: return
                val unloaded = mutableListOf<ClockInfo>()
                var isDetached = false

                synchronized(availableClocks) {
                    if (manager in detachedManagers) {
                        isDetached = true
                    } else {
                        // Clear every clock owned by this manager, even if its clock list
                        // changed. Entries owned by other managers are left alone.
                        for (info in availableClocks.values) {
                            if (info.manager === manager) {
                                info.provider = null
                                unloaded.add(info)
                            }
                        }
                    }
                }

                if (isDetached) {
                    logger.d({ "Ignoring unload from detached clock plugin: $str1" }) {
                        str1 = manager.toString()
                    }
                    return
                }

                unloaded.forEach(::onUnloaded)
                verifyLoadedProviders()
            }

            override fun onPluginDetached(manager: PluginLifecycleManager<ClockProviderPlugin>) {
                val removed = mutableListOf<ClockInfo>()

                synchronized(availableClocks) {
                    // Mark first so that an in-flight load callback cannot register clocks
                    // after the entries below have been removed.
                    detachedManagers.add(manager)
                    failedManagers.remove(manager)

                    val iterator = availableClocks.entries.iterator()
                    while (iterator.hasNext()) {
                        val info = iterator.next().value
                        if (info.manager === manager) {
                            removed.add(info)
                            iterator.remove()
                        }
                    }

                    // Removing a conflicting plugin may unblock managers that previously
                    // failed to load.
                    if (removed.isNotEmpty()) {
                        failedManagers.clear()
                    }
                }

                removed.forEach(::onDisconnected)
                if (removed.isNotEmpty()) {
                    triggerOnAvailableClocksChanged()
                    verifyLoadedProviders()
                }
            }
        }

    private val userSwitchObserver =
        object : UserSwitchObserver() {
            var currentListeningUserId = UserHandle.USER_NULL

            override fun onUserSwitchComplete(newUserId: Int) {
                // Shift the ClockManager listener to the new user profile
                val clockManager = ClockManager.getInstance(context)
                if (currentListeningUserId != UserHandle.USER_NULL) {
                    clockManager?.removeOnClockChangedListenerAsUser(
                        clockChangedListener,
                        currentListeningUserId,
                    )
                }
                currentListeningUserId = newUserId
                clockManager?.addOnClockChangedListenerAsUser(
                    clockChangedListener,
                    currentListeningUserId,
                )

                scope.launch(bgDispatcher) { querySettings() }
            }
        }

    // TODO(b/267372164): Migrate to flows
    var settings: ClockSettings? = null
        protected set(value) {
            if (field != value) {
                beginChangeTrace(field?.clockId, value?.clockId)
                field = value
                // A clock change is a new opportunity to load a manager that previously hit
                // a clock id conflict.
                synchronized(availableClocks) { failedManagers.clear() }
                verifyLoadedProviders()
                triggerOnCurrentClockChanged()
            }
        }

    private var nextTraceCookie = 0
    private var endChangeTrace: (() -> Unit)? = null

    private fun beginChangeTrace(current: ClockId?, next: ClockId?) {
        if (keepAllLoaded) return
        val label = if (current != next) TRACE_CLOCK_CHANGE else TRACE_STYLE_CHANGE
        val cookie = nextTraceCookie++
        var isEnded = false

        Trace.beginAsyncSection(label, cookie)
        endChangeTrace = {
            if (!isEnded) {
                Trace.endAsyncSection(label, cookie)
                isEnded = true
            }
        }
    }

    private fun attachEndChangeTrace(clock: ClockController) {
        if (keepAllLoaded) return
        val onComplete = endChangeTrace?.also { endChangeTrace = null } ?: return
        clock.eventListeners.attach(
            object : ClockEventListener {
                override fun onBoundsChanged(currentBounds: VRectF, isLargeClock: Boolean) {}

                override fun onMaxSizeChanged(maxSize: VPointF, isLargeClock: Boolean) {}

                override fun onChangeComplete() = onComplete()
            }
        )
    }

    var isRegistered: Boolean = false
        private set

    fun refreshSettings() {
        scope.launch(bgDispatcher) {
            availableClocks["DIGITAL_CLOCK_ATLAS"]?.manager?.let { manager ->
                if (!manager.isLoaded) return@let
                manager.unloadPlugin()
                delay(250)
                manager.loadPlugin()
            }

            querySettings()
            triggerOnCurrentClockChanged()
            triggerOnAvailableClocksChanged()
        }
    }

    private fun parseClockSettingsOrNull(raw: String?): ClockSettings? {
        if (raw.isNullOrBlank()) return null
        if (raw.equals("null", ignoreCase = true)) return null

        return try {
            ClockSettings.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    @OpenForTesting
    open fun querySettings() {
        assert.isNotMainThread()
        val result =
            try {
                val json =
                    if (handleAllUsers) {
                        Settings.Secure.getStringForUser(
                            context.contentResolver,
                            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                            ActivityManager.getCurrentUser(),
                        )
                    } else {
                        Settings.Secure.getString(
                            context.contentResolver,
                            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                        )
                    }
                parseClockSettingsOrNull(json)
            } catch (ex: Exception) {
                logger.e("Failed to parse clock settings", ex)
                null
            }
        settings = result
    }

    @OpenForTesting
    open fun applySettings(value: ClockSettings?) {
        assert.isNotMainThread()

        try {
            val json =
                value?.let {
                    it.metadata.put(KEY_TIMESTAMP, System.currentTimeMillis())
                    ClockSettings.toJson(it)
                } ?: ""

            if (handleAllUsers) {
                Settings.Secure.putStringForUser(
                    context.contentResolver,
                    Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                    json.toString(),
                    ActivityManager.getCurrentUser(),
                )
            } else {
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                    json.toString(),
                )
            }
        } catch (ex: Exception) {
            logger.e("Failed to set clock settings", ex)
        }
        settings = value
    }

    private var isClockChanged = AtomicBoolean(false)

    private fun triggerOnCurrentClockChanged() {
        val shouldSchedule = isClockChanged.compareAndSet(false, true)
        if (!shouldSchedule) {
            return
        }

        scope.launch(mainDispatcher) {
            assert.isMainThread()
            isClockChanged.set(false)
            clockChangeListeners.forEach { it.onCurrentClockChanged() }
        }
    }

    private var isClockListChanged = AtomicBoolean(false)

    private fun triggerOnAvailableClocksChanged() {
        val shouldSchedule = isClockListChanged.compareAndSet(false, true)
        if (!shouldSchedule) {
            return
        }

        scope.launch(mainDispatcher) {
            assert.isMainThread()
            isClockListChanged.set(false)
            clockChangeListeners.forEach { it.onAvailableClocksChanged() }
        }
    }

    suspend fun mutateSetting(mutator: (ClockSettings) -> ClockSettings) {
        withContext(bgDispatcher) {
            applySettings(mutator(settings ?: ClockSettings()))

            // Update ClockManager if the clock is not DIGITAL_CLOCK_ATLAS
            val clockManager: ClockManager? = ClockManager.getInstance(context)
            val currentClockId = settings?.clockId ?: DEFAULT_CLOCK_ID
            if (clockManager != null && currentClockId != "DIGITAL_CLOCK_ATLAS") {
                val componentName =
                    availableClocks[currentClockId]?.manager?.componentName
                        ?: ComponentName("UNKNOWN_CLOCK_PACKAGE_NAME", "UNKNOWN_CLOCK_CLASS_NAME")
                val clockDescription =
                    ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ currentClockId,
                        /* title= */ null,
                        /* description= */ null,
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        PersistableBundle(),
                    )
                clockManager.setClock(
                    clockDescription,
                    null,
                    object : IClockManagerCallback.Stub() {
                        override fun onClockChanged() {
                            logger.i("setClock with id $currentClockId completed")
                        }
                    },
                )
            }
        }
    }

    var currentClockId: ClockId
        get() = settings?.clockId ?: fallbackClockId
        set(value) {
            scope.launch(bgDispatcher) { mutateSetting { it.copy(clockId = value) } }
        }

    var seedColor: Int?
        get() = settings?.seedColor
        set(value) {
            scope.launch(bgDispatcher) { mutateSetting { it.copy(seedColor = value) } }
        }

    // Returns currentClockId if clock is connected, otherwise DEFAULT_CLOCK_ID. Since this
    // is dependent on which clocks are connected, it may change when a clock is installed or
    // removed from the device (unlike currentClockId).
    // TODO: Merge w/ CurrentClockId when we convert to a flow. We shouldn't need both behaviors.
    val activeClockId: String
        get() {
            val id = currentClockId
            if (!availableClocks.containsKey(id)) {
                return DEFAULT_CLOCK_ID
            }
            return replacementMap[id] ?: id
        }

    init {
        // Initialize & register default clock designs
        defaultClockProvider.initialize(
            bgDispatcher.asExecutor(),
            clockBuffers,
            object : ClockProviderEventListener {
                override fun onClockAvailabilityChanged() {
                    triggerOnAvailableClocksChanged()
                }
            },
        )
        for (clock in defaultClockProvider.getClocks()) {
            availableClocks[clock.clockId] = ClockInfo(clock, defaultClockProvider, null)
            clock.replacementTarget?.let { replacementMap[clock.clockId] = it }
        }

        // Something has gone terribly wrong if the default clock isn't present
        if (!availableClocks.containsKey(DEFAULT_CLOCK_ID)) {
            throw IllegalArgumentException(
                "$defaultClockProvider did not register clock at $DEFAULT_CLOCK_ID"
            )
        }
    }

    fun registerListeners() {
        if (isRegistered) {
            return
        }

        isRegistered = true

        pluginManager.addPluginListener(
            pluginListener,
            ClockProviderPlugin::class.java,
            /*allowMultiple=*/ true,
        )

        ClockManager.getInstance(context)?.addOnClockChangedListener(clockChangedListener)

        scope.launch(bgDispatcher) { querySettings() }
        if (handleAllUsers) {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE),
                /*notifyForDescendants=*/ false,
                settingObserver,
                UserHandle.USER_ALL,
            )

            ActivityManager.getService().registerUserSwitchObserver(userSwitchObserver, TAG)
        } else {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE),
                /*notifyForDescendants=*/ false,
                settingObserver,
            )
        }
    }

    fun unregisterListeners() {
        if (!isRegistered) {
            return
        }

        isRegistered = false

        pluginManager.removePluginListener(pluginListener)
        ClockManager.getInstance(context)?.removeOnClockChangedListener(clockChangedListener)
        context.contentResolver.unregisterContentObserver(settingObserver)
        if (handleAllUsers) {
            ActivityManager.getService().unregisterUserSwitchObserver(userSwitchObserver)
        }
    }

    private var isQueued = AtomicBoolean(false)

    fun verifyLoadedProviders() {
        val shouldSchedule = isQueued.compareAndSet(false, true)
        if (!shouldSchedule) {
            logger.v("verifyLoadedProviders: shouldSchedule=false")
            return
        }

        scope.launch(bgDispatcher) {
            // TODO(b/267372164): Use better threading approach when converting to flows
            val toLoad = LinkedHashSet<PluginLifecycleManager<ClockProviderPlugin>>()
            val toUnload = LinkedHashSet<PluginLifecycleManager<ClockProviderPlugin>>()

            synchronized(availableClocks) {
                isQueued.set(false)
                if (keepAllLoaded) {
                    logger.i("verifyLoadedProviders: keepAllLoaded=true")
                    // Enforce that all plugins are loaded if requested
                    for ((_, info) in availableClocks) {
                        val manager = info.manager ?: continue
                        if (manager !in detachedManagers && manager !in failedManagers) {
                            toLoad.add(manager)
                        }
                    }
                } else {
                    val currentClock = availableClocks[currentClockId]
                    if (currentClock == null) {
                        logger.i("verifyLoadedProviders: currentClock=null")
                        // Current Clock missing, load no plugins and use default
                        for ((_, info) in availableClocks) {
                            val manager = info.manager ?: continue
                            if (manager !in detachedManagers) {
                                toUnload.add(manager)
                            }
                        }
                    } else {
                        logger.i("verifyLoadedProviders: load currentClock")
                        val currentManager = currentClock.manager
                        if (currentManager != null &&
                            currentManager !in detachedManagers &&
                            currentManager !in failedManagers
                        ) {
                            toLoad.add(currentManager)
                        }

                        for ((_, info) in availableClocks) {
                            val manager = info.manager ?: continue
                            if (manager !== currentManager && manager !in detachedManagers) {
                                toUnload.add(manager)
                            }
                        }
                    }
                }
            }

            // Run lifecycle callbacks outside the lock. Loading a plugin can synchronously
            // call back into this listener, which may need to take the same lock.
            toLoad.forEach { it.loadPlugin() }
            toUnload.forEach { it.unloadPlugin() }
        }
    }

    private fun onConnected(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Connected $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }
    }

    private fun onLoaded(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Loaded $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }

        if (isCurrent) {
            triggerOnCurrentClockChanged()
        }
    }

    private fun onUnloaded(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.WARNING else LogLevel.DEBUG,
            { "Unloaded $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }

        if (isCurrent) {
            triggerOnCurrentClockChanged()
        }
    }

    private fun onDisconnected(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Disconnected $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }
    }

    fun getClocks(includeDeprecated: Boolean = false): List<ClockMetadata> {
        return when {
            includeDeprecated -> availableClocks.map { (_, clock) -> clock.metadata }
            else -> availableClocks.map { (_, clock) -> clock.metadata }.filter { !it.isDeprecated }
        }
    }

    fun getClockPickerConfig(clockId: ClockId): ClockPickerConfig? {
        val clockSettings =
            settings?.let { if (clockId == it.clockId) it else null } ?: ClockSettings(clockId)
        return availableClocks[clockId]?.provider?.getClockPickerConfig(clockSettings)
    }

    fun createExampleClock(
        ctx: Context,
        clockId: ClockId,
        assets: ClockAssets? = null,
    ): ClockController? {
        return createClock(ctx, clockId, assets)
    }

    suspend fun createPreviewClockAsync(
        ctx: Context,
        settings: ClockSettings,
        assets: ClockAssets? = null,
    ): Deferred<ClockController> {
        return withContext(bgDispatcher) {
            async {
                synchronized(availableClocks) {
                    availableClocks[settings.clockId]?.manager?.loadPlugin()
                    val result = createClock(ctx, settings, assets)
                    verifyLoadedProviders()

                    if (result != null) {
                        return@async result
                    }

                    logger.e({ "Failed to create preview clock: '$str1'; using default" }) {
                        str1 = settings.clockId
                    }
                    return@async createDefaultClock(ctx)
                }
            }
        }
    }

    /**
     * Adds [listener] to receive future clock changes.
     *
     * Calling from main thread to make sure the access is thread safe.
     */
    fun registerClockChangeListener(listener: ClockChangeListener) {
        assert.isMainThread()
        clockChangeListeners.add(listener)
    }

    /**
     * Removes [listener] from future clock changes.
     *
     * Calling from main thread to make sure the access is thread safe.
     */
    fun unregisterClockChangeListener(listener: ClockChangeListener) {
        assert.isMainThread()
        clockChangeListeners.remove(listener)
    }

    private fun createDefaultClock(
        ctx: Context,
        func: ClockController.() -> Unit = {},
    ): ClockController {
        val clock = createClock(ctx, DEFAULT_CLOCK_ID)!!
        func(clock)
        return clock
    }

    fun createCurrentClock(ctx: Context): ClockController {
        val clockId = currentClockId
        if (clockId.isEmpty()) {
            return createDefaultClock(ctx) { attachEndChangeTrace(this) }
        }

        val clock = createClock(ctx, clockId)
        if (clock != null) {
            logger.i({ "Rendering clock $str1" }) { str1 = clockId }
            attachEndChangeTrace(clock)
            return clock
        }

        if (availableClocks.containsKey(clockId)) {
            logger.w({ "Clock $str1 not loaded; using default" }) { str1 = clockId }
            return createDefaultClock(ctx) { verifyLoadedProviders() }
        }

        logger.e({ "Clock $str1 not found; using default" }) { str1 = clockId }
        return createDefaultClock(ctx) { attachEndChangeTrace(this) }
    }

    private fun createClock(
        ctx: Context,
        targetClockId: ClockId,
        assets: ClockAssets? = null,
    ): ClockController? {
        var settings = this.settings ?: ClockSettings()
        if (targetClockId != settings.clockId) {
            settings = settings.copy(clockId = targetClockId)
        }
        return createClock(ctx, settings, assets)
    }

    private fun createClock(
        ctx: Context,
        settings: ClockSettings,
        assets: ClockAssets? = null,
    ): ClockController? {
        if (handleAllUsers && settings.clockId == "DIGITAL_CLOCK_ATLAS" && assets == null) {
            val currentUserId = ActivityManager.getCurrentUser()
            val currentUserHandle = UserHandle.of(currentUserId)
            val userContext = ctx.createContextAsUser(currentUserHandle, 0 /* flags */)

            return availableClocks[settings.clockId]
                ?.provider
                ?.createClock(userContext, settings, assets)
        }
        return availableClocks[settings.clockId]?.provider?.createClock(ctx, settings, assets)
    }

    fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("ClockRegistry:")
        pw.println("  settings = $settings")
        for ((id, info) in availableClocks) {
            pw.println("  availableClocks[$id] = $info")
        }
    }

    private data class ClockInfo(
        val metadata: ClockMetadata,
        var provider: ClockProvider?,
        val manager: PluginLifecycleManager<ClockProviderPlugin>?,
    )
}
