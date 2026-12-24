package io.github.hsd221.phonebridge

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.hsd221.phonebridge.ui.ActionRow
import io.github.hsd221.phonebridge.ui.BridgeIcon
import io.github.hsd221.phonebridge.ui.BridgeIconDrawable
import io.github.hsd221.phonebridge.ui.BridgeUi
import io.github.hsd221.phonebridge.ui.ButtonKind
import io.github.hsd221.phonebridge.ui.Field
import io.github.hsd221.phonebridge.ui.Group
import io.github.hsd221.phonebridge.ui.StatusRow
import io.github.hsd221.phonebridge.ui.Tone
import io.github.hsd221.phonebridge.ui.statusRow
import io.github.hsd221.phonebridge.ui.toneColor
import io.github.hsd221.phonebridge.ui.ToggleRow
import io.github.hsd221.phonebridge.ui.WidthBoundFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private companion object {
        const val SCAN_PAIRING = 23
        const val PICK_TRANSFER_TREE = 24
    }
    private lateinit var prefs: BridgePrefs
    private lateinit var ui: BridgeUi
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null
    private var tab = 0
    private val pages = mutableListOf<View>()
    private val navigation = mutableListOf<Button>()
    private val permissionViews = mutableMapOf<String, StatusRow>()
    private val toolRows = mutableMapOf<String, ToggleRow>()
    private val tabIcons = listOf(BridgeIcon.HOME, BridgeIcon.SHIELD, BridgeIcon.SETTINGS)
    private val optionalPermissions = mutableSetOf<String>()
    private val homeRows = mutableMapOf<String, StatusRow>()
    private val toolGroups = mutableMapOf<Group, List<String>>()
    private val openGroups = mutableSetOf<String>()
    private var pauseButton: Button? = null
    private var reconnectButton: Button? = null
    private lateinit var unlockRow: StatusRow
    private lateinit var allowedApps: LinearLayout
    private var allowedSignature: String? = null
    private lateinit var pauseOperations: ToggleRow
    private lateinit var shizukuToggle: ToggleRow
    private lateinit var liveUpdatesToggle: ToggleRow
    private lateinit var liveUpdatesStatus: TextView
    private lateinit var connectionNotificationRow: ActionRow
    private lateinit var connectionState: TextView
    private lateinit var connectionDetail: TextView
    private lateinit var transferFolder: ActionRow
    private lateinit var clearTransferFolder: Button
    private var address: Field? = null
    private var code: Field? = null
    private var pairingError: TextView? = null
    private var pairButton: Button? = null
    private var scanButton: Button? = null
    private var pairingQrDialog: AlertDialog? = null
    private var httpToggle: ToggleRow? = null
    private var draftAddress = ""
    private var allowHttp = false
    private lateinit var pairingRequest: PairingRequest
    private lateinit var updateCheckRequest: UpdateCheckRequest
    private lateinit var updateStatusText: TextView
    private lateinit var updateNotes: TextView
    private lateinit var checkUpdatesButton: Button
    private lateinit var downloadUpdateButton: Button
    private var updateDialog: AlertDialog? = null
    private var updateDialogTag: String? = null
    private var resumed = false
    private var notifyAfterPairing = false
    private var pairing = false
    private var pairingAttempted = false
    private var pairedAtRender = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = BridgePrefs(this); ui = BridgeUi(this)
        val retained = lastNonConfigurationInstance as? RetainedRequests
        pairingRequest = retained?.pairing ?: PairingRequest(applicationContext)
        updateCheckRequest = retained?.updates ?: UpdateCheckRequest()
        pairing = pairingRequest.busy
        tab = savedInstanceState?.getInt("tab", 0) ?: 0
        savedInstanceState?.getStringArrayList("openGroups")?.let(openGroups::addAll)
        draftAddress = savedInstanceState?.getString("address", "") ?: ""
        allowHttp = savedInstanceState?.getBoolean("allowHttp", false) ?: false
        render()
        pairingRequest.changed = ::pairingChanged
        updateCheckRequest.changed = ::updatesChanged
        pairingChanged()
    }
    private data class RetainedRequests(val pairing: PairingRequest, val updates: UpdateCheckRequest)
    override fun onRetainNonConfigurationInstance(): Any = RetainedRequests(pairingRequest, updateCheckRequest)
    override fun onResume() {
        super.onResume(); resumed = true; BridgeService.activityVisible = true
        requestNotificationAfterPairing()
        if (prefs.identity != null || prefs.pendingRevocation != null) BridgeService.start(this)
        refresh?.cancel()
        refresh = scope.launch { while (isActive) { updateStatus(); delay(1000) } }
        checkForUpdates((application as BridgeApplication).foregroundGeneration)
        showUpdatePrompt()
    }
    override fun onPause() { resumed = false; BridgeService.activityVisible = false; refresh?.cancel(); super.onPause() }
    override fun onStop() { updateDialog?.dismiss(); super.onStop() }
    override fun onDestroy() {
        pairingRequest.changed = null; updateCheckRequest.changed = null
        updateDialog?.setOnDismissListener(null); updateDialog?.dismiss(); updateDialog = null; updateDialogTag = null
        pairingQrDialog?.dismiss(); pairingQrDialog = null
        if (!isChangingConfigurations) updateCheckRequest.close()
        scope.cancel(); super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab); outState.putString("address", address?.input?.text?.toString() ?: draftAddress)
        outState.putBoolean("allowHttp", allowHttp); outState.putStringArrayList("openGroups", ArrayList(openGroups))
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        draftAddress = address?.input?.text?.toString() ?: draftAddress
        permissionViews.clear(); optionalPermissions.clear(); homeRows.clear(); toolGroups.clear(); toolRows.clear(); pauseButton = null; reconnectButton = null; pages.clear(); navigation.clear()
        address = null; code = null; pairingError = null; pairButton = null; scanButton = null; httpToggle = null
        pairedAtRender = prefs.identity != null
        val root = FrameLayout(this)
        val stage = WidthBoundFrame(this)
        root.addView(stage, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL))
        val frame = ui.column(); stage.addView(frame, FrameLayout.LayoutParams(-1, -1))
        val holder = FrameLayout(this); frame.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
        val contents = listOf(homePage(), accessPage(), settingsPage())
        contents.forEach { content ->
            val page = ui.scroll(content, bottom = 28)
            holder.addView(page, FrameLayout.LayoutParams(-1, -1)); pages.add(page)
        }
        // Docked below the page, so it never covers or shows through the content.
        val nav = ui.row().apply { setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6)) }
        val labels = listOf(getString(R.string.nav_connection), getString(R.string.nav_access), getString(R.string.nav_settings))
        val ids = listOf(R.id.nav_connection, R.id.nav_access, R.id.nav_settings)
        labels.forEachIndexed { index, label ->
            val button = ui.button(label, ButtonKind.QUIET, ids[index]) { selectTab(index) }
            nav.addView(button, LinearLayout.LayoutParams(0, -2, 1f)); navigation.add(button)
        }
        ui.divider(frame); frame.addView(nav, LinearLayout.LayoutParams(-1, -2))
        ui.attach(this, root)
        selectTab(tab); updateStatus(); setPairingBusy(pairing); renderUpdateStatus()
    }
    private fun selectTab(index: Int) {
        tab = index.coerceIn(0, 2)
        pages.forEachIndexed { i, page -> page.visibility = if (i == tab) View.VISIBLE else View.GONE }
        navigation.forEachIndexed { i, button ->
            button.isSelected = i == tab
            button.background = ui.pressSurface(if (i == tab) ui.accentSurface else android.graphics.Color.TRANSPARENT, 20)
            button.setTextColor(if (i == tab) ui.accent else ui.secondary)
            button.typeface = Typeface.create("sans-serif", if (i == tab) Typeface.BOLD else Typeface.NORMAL)
            button.textSize = 12f
            button.compoundDrawablePadding = ui.dp(5)
            button.setCompoundDrawablesWithIntrinsicBounds(null, BridgeIconDrawable(tabIcons[i], if (i == tab) ui.accent else ui.secondary, ui.dp(22)), null, null)
            button.stateDescription = if (i == tab) getString(R.string.current_page) else ""
        }
    }
    private fun homePage() = ui.column().apply {
        addView(ui.text(getString(R.string.app_name), 22f, true), ui.gap(bottom = 16))
        val hero = ui.card(this, 22)
        connectionState = ui.text("", 32f, true).apply {
            id = R.id.connection_state; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        hero.addView(connectionState, ui.gap(bottom = 10))
        connectionDetail = ui.text("", 15f, tint = ui.secondary)
        hero.addView(connectionDetail, ui.gap(bottom = 10))
        if (prefs.identity == null) {
            pairingCard(hero)
            return@apply
        }
        pauseButton = ui.addButton(hero, "", ButtonKind.DANGER, R.id.pause_all) {
            saveSettings { prefs.setFlag("pausedAll", !prefs.policy().pausedAll) }
        }
        reconnectButton = ui.addButton(hero, getString(R.string.reconnect), ButtonKind.SECONDARY, R.id.reconnect) { BridgeService.start(this@MainActivity, "reconnect"); updateStatus() }
        val checks = ui.section(this, getString(R.string.home_checks))
        fun check(key: String, title: Int, last: Boolean = false, action: () -> Unit) {
            homeRows[key] = ui.statusRow(getString(title), action = action).also { checks.addView(it) }
            if (!last) ui.divider(checks)
        }
        check("link", R.string.check_link) { selectTab(2) }
        check("accessibility", R.string.permission_accessibility) { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        check("apps", R.string.check_apps) { selectTab(1) }
        check("tools", R.string.check_tools) { selectTab(1) }
        check("unlock", R.string.check_unlock) { openUnlock() }
        check("battery", R.string.check_battery, last = true) { openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        ui.space(this, 8)
        val mode = ui.section(this, getString(R.string.home_limit))
        pauseOperations = ui.toggle(getString(R.string.home_view_only), getString(R.string.home_view_only_detail), R.id.pause_operations) { saveSettings { prefs.setFlag("pausedOperations", it) } }
        mode.addView(pauseOperations)
    }
    private fun openUnlock() { startActivity(Intent(this, UnlockSettingsActivity::class.java)) }
    private fun openApps(pkg: String? = null) {
        startActivity(Intent(this, AppPermissionsActivity::class.java).putExtra(AppPermissionsActivity.EDIT_PACKAGE, pkg))
    }
    private fun accessPage() = ui.column().apply {
        ui.heading(this, getString(R.string.nav_access), getString(R.string.access_intro))
        val apps = ui.section(this, getString(R.string.access_apps))
        allowedApps = ui.column(); allowedSignature = null
        apps.addView(allowedApps)
        ui.addButton(apps, getString(R.string.access_apps_change), ButtonKind.PRIMARY, R.id.manage_app_permissions) { openApps() }
        ui.space(this, 8)
        val lock = ui.section(this, getString(R.string.check_unlock))
        unlockRow = ui.statusRow(getString(R.string.access_unlock)) { openUnlock() }.apply { id = R.id.manage_unlock }
        lock.addView(unlockRow)
        ui.space(this, 8)
        val tools = ui.section(this, getString(R.string.access_tools))
        toolSpecs().forEachIndexed { index, spec ->
            if (index > 0) ui.divider(tools)
            val group = Group(ui, getString(spec.title), "tools$index", openGroups)
            toolGroups[group] = spec.tools.map { it.name }
            spec.tools.forEach { tool ->
                val row = ui.toggle(getString(tool.title).substringBefore(" · "), getString(tool.detail), tool.id) { enabled ->
                    saveSettings {
                        val selected = prefs.policy().tools.toMutableSet()
                        if (enabled) selected.add(tool.name) else selected.remove(tool.name)
                        prefs.setPermissions(tools = selected)
                    }
                }
                ui.divider(group.body); group.body.addView(row); toolRows[tool.name] = row
            }
            if (spec.title == R.string.group_files) {
                ui.divider(group.body)
                transferFolder = ui.actionRow(getString(R.string.select_transfer_folder), "") {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    try { startActivityForResult(intent, PICK_TRANSFER_TREE) }
                    catch (_: android.content.ActivityNotFoundException) { message(getString(R.string.err_transfer_folder)) }
                }.apply { id = R.id.select_transfer_tree }
                group.body.addView(transferFolder)
                clearTransferFolder = ui.addButton(group.body, getString(R.string.clear_transfer_folder), ButtonKind.QUIET, R.id.clear_transfer_tree) {
                    saveSettings { prefs.transferTree = null }
                }
            }
            tools.addView(group)
        }
        ui.divider(tools)
        val bulk = Group(ui, getString(R.string.group_bulk), "bulk", openGroups)
        ui.addButton(bulk.body, getString(R.string.disable_all_tools), viewId = R.id.capabilities_disable_all) { saveSettings(getString(R.string.disable_all_tools_success)) { prefs.setTools(false) } }
        ui.addButton(bulk.body, getString(R.string.enable_all_tools), ButtonKind.DANGER, R.id.capabilities_enable_all) {
            confirm(R.string.enable_all_tools, R.string.confirm_all_tools) { saveSettings(getString(R.string.enable_all_tools_success)) { prefs.setTools(true) } }
        }
        tools.addView(bulk)
        ui.note(this, getString(R.string.access_note))
    }
    private class ToolSpec(val name: String, val title: Int, val detail: Int, val id: Int)
    private class ToolGroup(val title: Int, val tools: List<ToolSpec>)
    private fun toolSpecs() = listOf(
        ToolGroup(R.string.group_view, listOf(
            ToolSpec("phone_ui", R.string.tool_ui, R.string.tool_ui_detail, R.id.tool_ui),
            ToolSpec("phone_screenshot", R.string.tool_screenshot, R.string.tool_screenshot_detail, R.id.tool_screenshot))),
        ToolGroup(R.string.group_touch, listOf(
            ToolSpec("phone_open_app", R.string.tool_open_app, R.string.tool_open_app_detail, R.id.tool_open_app),
            ToolSpec("phone_tap", R.string.tool_tap, R.string.tool_tap_detail, R.id.tool_tap),
            ToolSpec("phone_swipe", R.string.tool_swipe, R.string.tool_swipe_detail, R.id.tool_swipe),
            ToolSpec("phone_input", R.string.tool_input, R.string.tool_input_detail, R.id.tool_input),
            ToolSpec("phone_back", R.string.tool_back, R.string.tool_back_detail, R.id.tool_back),
            ToolSpec("phone_gesture", R.string.tool_gesture, R.string.tool_gesture_detail, R.id.tool_gesture),
            ToolSpec("phone_key", R.string.tool_key, R.string.tool_key_detail, R.id.tool_key))),
        ToolGroup(R.string.group_lock, listOf(
            ToolSpec("phone_unlock", R.string.tool_unlock, R.string.tool_unlock_detail, R.id.tool_unlock),
            ToolSpec("phone_lock", R.string.tool_lock, R.string.tool_lock_detail, R.id.tool_lock))),
        ToolGroup(R.string.group_private, listOf(
            ToolSpec("phone_notifications", R.string.tool_notifications, R.string.tool_notifications_detail, R.id.tool_notifications),
            ToolSpec("phone_clipboard", R.string.tool_clipboard, R.string.tool_clipboard_detail, R.id.tool_clipboard),
            ToolSpec("phone_set_clipboard", R.string.tool_set_clipboard, R.string.tool_set_clipboard_detail, R.id.tool_set_clipboard),
            ToolSpec("phone_media", R.string.tool_media, R.string.tool_media_detail, R.id.tool_media),
            ToolSpec("phone_media_read", R.string.tool_media_read, R.string.tool_media_read_detail, R.id.tool_media_read),
            ToolSpec("phone_location", R.string.tool_location, R.string.tool_location_detail, R.id.tool_location))),
        ToolGroup(R.string.group_device, listOf(
            ToolSpec("phone_device_info", R.string.tool_device_info, R.string.tool_device_info_detail, R.id.tool_device_info),
            ToolSpec("phone_apps", R.string.tool_apps, R.string.tool_apps_detail, R.id.tool_apps))),
        ToolGroup(R.string.group_files, listOf(
            ToolSpec("phone_file_list", R.string.tool_file_list, R.string.tool_file_list_detail, R.id.tool_file_list),
            ToolSpec("phone_file_transfer", R.string.tool_file_transfer, R.string.tool_file_transfer_detail, R.id.tool_file_transfer))),
    )
    private fun confirm(title: Int, detail: Int, action: () -> Unit) {
        ui.showDialog(AlertDialog.Builder(this).setTitle(title).setMessage(detail).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(title) { _, _ -> action() }.create())
    }
    private fun settingsPage() = ui.column().apply {
        ui.heading(this, getString(R.string.nav_settings))
        BridgeNotificationChannels.ensure(this@MainActivity)
        prefs.identity?.let { identity ->
            val link = ui.section(this, getString(R.string.settings_link))
            link.addView(ui.text(identity.url, 15f).apply { setTextIsSelectable(true) }, ui.gap(top = 14, bottom = 6))
            if (Uri.parse(identity.url).scheme == "http") ui.note(link, getString(R.string.http_warning))
            ui.addButton(link, getString(R.string.unpair), ButtonKind.DANGER, R.id.unpair) { confirmUnpair() }
            ui.space(this, 8)
        }
        val essential = ui.section(this, getString(R.string.settings_required))
        permissionRow(essential, "accessibility", getString(R.string.permission_accessibility), R.id.system_accessibility_status) { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        permissionRow(essential, "battery", getString(R.string.battery_optimization), R.id.system_battery_status) { openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        permissionRow(essential, "background", getString(R.string.system_background), R.id.system_background_status) { openAppSettings() }
        permissionRow(essential, "notifications", getString(R.string.permission_notifications), R.id.system_notification_status, last = true) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
            else openNotificationSettings()
        }
        ui.space(this, 8)
        val more = ui.section(this, getString(R.string.settings_more))
        val optional = Group(ui, getString(R.string.settings_optional), "optional", openGroups).also { more.addView(it) }.body
        ui.note(optional, getString(R.string.settings_optional_note))
        permissionRow(optional, "location", getString(R.string.permission_location), R.id.system_location_status, optional = true) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) openAppSettings()
            else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 10)
        }
        permissionRow(optional, "backgroundLocation", getString(R.string.permission_background_location), R.id.system_background_location_status, optional = true) { openAppSettings() }
        permissionRow(optional, "locationService", getString(R.string.permission_location_service), R.id.system_location_service_status, optional = true) { openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        permissionRow(optional, "notificationAccess", getString(R.string.permission_notification_access), R.id.system_notification_access_status, optional = true) {
            openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        permissionRow(optional, "mediaImages", getString(R.string.permission_media_images), R.id.system_media_images_status, optional = true) {
            requestMediaPermissions(images = true, videos = false)
        }
        permissionRow(optional, "mediaVideos", getString(R.string.permission_media_videos), R.id.system_media_videos_status, optional = true) {
            requestMediaPermissions(images = false, videos = true)
        }
        permissionRow(optional, "autostart", getString(R.string.vendor_autostart), R.id.system_autostart_status, last = true, optional = true) { openAppSettings() }
        ui.divider(more)
        val notifications = Group(ui, getString(R.string.settings_notifications), "notifications", openGroups).also { more.addView(it) }.body
        connectionNotificationRow = ui.actionRow(getString(R.string.connection_notification_settings), "") {
            openNotificationChannelSettings(BridgeNotificationChannels.CONNECTION)
        }.also { it.id = R.id.connection_notification_settings; notifications.addView(it) }
        ui.divider(notifications)
        notifications.addView(ui.actionRow(getString(R.string.tool_notification_settings), getString(R.string.tool_notification_settings_detail)) {
            openNotificationChannelSettings(BridgeNotificationChannels.TOOL_CALLS)
        }.apply { id = R.id.tool_notification_settings })
        ui.divider(notifications)
        liveUpdatesToggle = ui.toggle(getString(R.string.live_updates_toggle), getString(R.string.live_updates_toggle_detail), R.id.live_updates_enabled) { enabled ->
            saveSettings {
                if (!enabled || BridgeNotificationChannels.liveUpdateAvailability(this@MainActivity) == LiveUpdateAvailability.AVAILABLE)
                    prefs.liveUpdatesEnabled = enabled
            }
        }.also { notifications.addView(it) }
        liveUpdatesStatus = ui.note(notifications, "").apply { id = R.id.live_updates_status }
        if (Build.VERSION.SDK_INT >= 36) notifications.addView(ui.actionRow(getString(R.string.live_updates_system_settings), getString(R.string.live_updates_system_settings_detail)) {
            val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            if (promotion.resolveActivity(packageManager) != null) openSettings(promotion) else openNotificationSettings()
        }.apply { id = R.id.live_updates_system_settings })
        ui.divider(more)
        val enhanced = Group(ui, getString(R.string.settings_shizuku), "shizuku", openGroups).also { more.addView(it) }.body
        ui.note(enhanced, getString(R.string.shizuku_optional_detail))
        shizukuToggle = ui.toggle(getString(R.string.shizuku_enhancement), getString(R.string.shizuku_enhancement_detail), R.id.shizuku_enabled) { saveSettings { prefs.shizukuEnabled = it } }
        enhanced.addView(shizukuToggle); ui.divider(enhanced)
        val requestShizuku = { runCatching { ShizukuSupport(this@MainActivity).requestPermission() }.onFailure { message(it.message ?: getString(R.string.authorization_failed)) }; Unit }
        permissionRow(enhanced, "shizuku", "Shizuku", R.id.system_shizuku_status, optional = true, action = requestShizuku)
        permissionRow(enhanced, "adb", getString(R.string.permission_adb), R.id.system_adb_status, last = true, optional = true, action = requestShizuku)
        ui.divider(more)
        val updates = Group(ui, getString(R.string.app_updates), "updates", openGroups).also { more.addView(it) }.body
        updates.addView(ui.text(getString(R.string.current_version, BuildConfig.VERSION_NAME), 15f, true).apply {
            id = R.id.update_current_version
        }, ui.gap(top = 6, bottom = 6))
        ui.note(updates, getString(R.string.personal_build_note), ui.warning)
        updateStatusText = ui.note(updates, "", ui.secondary).apply {
            id = R.id.update_status; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        checkUpdatesButton = ui.addButton(updates, getString(R.string.check_updates), viewId = R.id.check_updates) { updateCheckRequest.start() }
        downloadUpdateButton = ui.addButton(updates, getString(R.string.download), ButtonKind.SECONDARY, R.id.download_update) {
            updateCheckRequest.release?.let { openReleaseLink(it.downloadUrl) }
        }
        updateNotes = ui.note(updates, "").apply { id = R.id.update_notes; visibility = View.GONE }
        updates.addView(ui.actionRow(getString(R.string.view_releases), getString(R.string.view_releases_detail)) {
            openReleaseLink(AppUpdates.RELEASES_URL)
        }.apply { id = R.id.open_releases })
        ui.note(this, getString(R.string.app_version_footer, BuildConfig.VERSION_NAME, Build.VERSION.RELEASE))
    }
    private fun renderUpdateStatus() {
        val request = updateCheckRequest
        val release = request.release
        updateStatusText.text = when {
            request.busy -> getString(R.string.checking_updates)
            request.error != null -> request.error
            release != null -> getString(R.string.new_version, release.tag)
            request.checked -> getString(R.string.up_to_date)
            else -> getString(R.string.automatic_update_note)
        }
        updateStatusText.setTextColor(when {
            request.error != null -> ui.warning
            release != null || request.checked -> ui.success
            else -> ui.secondary
        })
        checkUpdatesButton.isEnabled = !request.busy
        checkUpdatesButton.text = when { request.busy -> getString(R.string.checking); request.error != null -> getString(R.string.retry_check); else -> getString(R.string.check_updates) }
        downloadUpdateButton.visibility = if (release == null) View.GONE else View.VISIBLE
        updateNotes.text = release?.notes
        updateNotes.visibility = if (release?.notes.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    private fun updatesChanged() { renderUpdateStatus(); showUpdatePrompt() }
    internal fun checkForUpdates(generation: Int) { updateCheckRequest.onForeground(generation) }
    private fun showUpdatePrompt() {
        if (!resumed || isFinishing) return
        val release = updateCheckRequest.pendingPrompt
        if (updateDialog?.isShowing == true && updateDialogTag == release?.tag) return
        updateDialog?.dismiss()
        val available = release ?: return
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.new_version, available.tag))
            .setMessage(available.notes.ifBlank { getString(R.string.new_version_published) })
            .setNegativeButton(getString(R.string.later)) { _, _ -> updateCheckRequest.dismissPrompt() }
            .setPositiveButton(getString(R.string.download)) { _, _ ->
                updateCheckRequest.dismissPrompt(); openReleaseLink(available.downloadUrl)
            }
            .setOnCancelListener { updateCheckRequest.dismissPrompt() }.create()
        dialog.setOnDismissListener { if (updateDialog === dialog) { updateDialog = null; updateDialogTag = null } }
        updateDialog = ui.showDialog(dialog)
        updateDialogTag = available.tag
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).id = R.id.update_prompt_download
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).id = R.id.update_prompt_later
    }
    private fun openReleaseLink(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
            .onFailure { message(getString(R.string.open_download_error)) }
    }
    private fun permissionRow(parent: LinearLayout, key: String, label: String, viewId: Int, last: Boolean = false, optional: Boolean = false, action: () -> Unit) {
        val row = ui.statusRow(label, action = action)
        if (optional) optionalPermissions.add(key)
        row.detail.id = viewId
        permissionViews[key] = row
        parent.addView(row)
        if (!last) ui.divider(parent)
    }
    private fun pairingCard(parent: LinearLayout) {
        ui.space(parent, 4)
        scanButton = ui.addButton(parent, getString(R.string.scan_pairing), ButtonKind.SECONDARY, R.id.pair_scan) {
            if (!pairing && prefs.identity == null && prefs.pendingRevocation == null) {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(this, QrScannerActivity::class.java), SCAN_PAIRING)
            }
        }
        address = ui.field(getString(R.string.bridge_address), getString(R.string.bridge_url_hint), R.id.pair_address).also {
            it.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            it.input.imeOptions = EditorInfo.IME_ACTION_NEXT; it.input.setText(draftAddress)
            parent.addView(it)
        }
        code = ui.field(getString(R.string.one_time_code), getString(R.string.pairing_code_hint), R.id.pair_code).also {
            it.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            it.input.imeOptions = EditorInfo.IME_ACTION_DONE
            it.input.isSaveEnabled = false; it.input.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            it.input.setOnEditorActionListener { _, actionId, _ -> if (actionId == EditorInfo.IME_ACTION_DONE) { startPairing(); true } else false }
            parent.addView(it)
        }
        httpToggle = ui.toggle(getString(R.string.allow_local_http), getString(R.string.local_http_detail), R.id.pair_allow_http) {
            allowHttp = it
            if (pairingAttempted) validatePairing()
        }.also { it.bind(allowHttp); parent.addView(it) }
        pairingError = ui.text("", 14f, tint = ui.danger).apply {
            id = R.id.pair_error; visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }.also { parent.addView(it, ui.gap(top = 10, bottom = 6)) }
        pairButton = ui.addButton(parent, getString(R.string.pair_connect), ButtonKind.PRIMARY, R.id.pair_submit) { startPairing() }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (pairingAttempted) validatePairing()
                pairingError?.visibility = View.GONE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        address?.input?.addTextChangedListener(watcher); code?.input?.addTextChangedListener(watcher)
        address?.input?.setOnFocusChangeListener { _, focused ->
            if (!focused && !address?.input?.text.isNullOrBlank()) {
                pairingAttempted = true
                address?.error(runCatching { BridgeNetwork.normalizeUrl(address?.input?.text.toString(), allowHttp) }.exceptionOrNull()?.message)
            }
        }
        ui.note(parent, getString(R.string.pairing_note))
    }
    private fun validatePairing(): Boolean {
        val addressError = runCatching { BridgeNetwork.normalizeUrl(address?.input?.text.toString(), allowHttp) }.exceptionOrNull()?.message
        val codeError = if (code?.input?.text.isNullOrBlank()) getString(R.string.pairing_code_required) else null
        address?.error(addressError); code?.error(codeError)
        return addressError == null && codeError == null
    }
    @Deprecated("Platform result callback is used with the existing platform Activity base")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_TRANSFER_TREE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try { prefs.transferTree = uri }
            catch (_: SecurityException) { message(getString(R.string.err_transfer_folder)) }
            catch (_: IllegalStateException) { message(getString(R.string.save_error)) }
            updateStatus()
        }
        if (requestCode == SCAN_PAIRING && resultCode == RESULT_OK) {
            data?.getStringExtra(QrScannerActivity.RESULT_QR)?.let(::consumePairingQr)
        }
    }
    private fun consumePairingQr(raw: String) {
        if (pairing || prefs.identity != null || prefs.pendingRevocation != null) return
        val payload = runCatching { PairingPayload.parse(raw) }.getOrElse {
            showPairingError(getString(R.string.scan_pairing_invalid)); return
        }
        pairingQrDialog?.dismiss()
        val detail = getString(R.string.scan_pairing_confirm_detail, payload.url) +
            if (Uri.parse(payload.url).scheme == "http") "\n\n${getString(R.string.scan_pairing_http)}" else ""
        val dialog = AlertDialog.Builder(this).setTitle(R.string.scan_pairing_confirm)
            .setMessage(detail).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.scan_pairing_use) { _, _ ->
                if (payload.expiresAt <= System.currentTimeMillis() || pairing || prefs.identity != null || prefs.pendingRevocation != null) {
                    showPairingError(getString(R.string.scan_pairing_invalid))
                } else {
                    address?.input?.setText(payload.url); code?.input?.setText(payload.code)
                    // The existing Pair button and HTTP consent remain the only path to connect.
                    pairingError?.visibility = View.GONE
                }
            }.create()
        pairingQrDialog = dialog
        dialog.setOnDismissListener { if (pairingQrDialog === dialog) pairingQrDialog = null }
        ui.showDialog(dialog)
    }
    private fun startPairing() {
        if (pairing) return
        pairingAttempted = true
        if (!validatePairing()) {
            if (runCatching { BridgeNetwork.normalizeUrl(address?.input?.text.toString(), allowHttp) }.isFailure) address?.input?.requestFocus()
            else code?.input?.requestFocus()
            return
        }
        if (prefs.pendingRevocation != null) { showPairingError(getString(R.string.pending_revocation_detail)); return }
        val url = address!!.input.text.toString(); val pairCode = code!!.input.text.toString()
        pairingRequest.start(url, pairCode, allowHttp)
    }
    private fun pairingChanged() {
        pairing = pairingRequest.busy
        if (pairingRequest.completed) {
            pairingRequest.completed = false
            code?.input?.text?.clear()
            notifyAfterPairing = true
            render()
            requestNotificationAfterPairing()
        }
        setPairingBusy(pairing)
        pairingRequest.error?.let(::showPairingError)
    }
    private fun requestNotificationAfterPairing() {
        if (!resumed || !notifyAfterPairing) return
        notifyAfterPairing = false
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        }
    }
    private fun setPairingBusy(busy: Boolean) {
        pairButton?.apply {
            val pending = prefs.pendingRevocation != null
            isEnabled = !busy && !pending
            text = when { busy -> getString(R.string.pairing); pending -> getString(R.string.pending_revocation); else -> getString(R.string.pair_connect) }
        }
        address?.input?.isEnabled = !busy; code?.input?.isEnabled = !busy; httpToggle?.toggle?.isEnabled = !busy
        scanButton?.isEnabled = !busy && prefs.pendingRevocation == null
    }
    private fun showPairingError(value: String) { pairingError?.apply { text = value; visibility = View.VISIBLE } }
    /** The status loop runs every second; unchanged text must not emit accessibility events. */
    private fun android.widget.TextView.showText(value: String) { if (text?.toString() != value) text = value }
    private fun updateStatus() {
        val identity = prefs.identity
        if ((identity != null) != pairedAtRender) { render(); return }
        val pending = prefs.pendingRevocation != null
        val policy = prefs.policy()
        val systemStates = SystemPermissions.read(this)
        val accessible = systemStates.getValue("accessibility").allowed == true
        val linked = identity != null && BridgeService.connected
        val granted = policy.apps.filterKeys { it != packageName }.filterValues { it.read || it.operate }
        val noApps = policy.appMode == AppMode.ALLOWLIST && granted.isEmpty()
        val (title, detail, tone) = when {
            pending -> Triple(R.string.hero_pending, R.string.revoke_detail, Tone.WARN)
            identity == null -> Triple(R.string.unpaired, R.string.unpaired_detail, Tone.WARN)
            policy.pausedAll -> Triple(R.string.hero_stopped, R.string.hero_stopped_detail, Tone.DANGER)
            !linked -> Triple(R.string.hero_offline, R.string.hero_offline_detail, Tone.WARN)
            !accessible -> Triple(R.string.hero_setup, R.string.hero_accessibility_detail, Tone.WARN)
            noApps || policy.tools.isEmpty() -> Triple(R.string.hero_setup, R.string.hero_grant_detail, Tone.WARN)
            policy.pausedOperations -> Triple(R.string.hero_view_only, R.string.hero_view_only_detail, Tone.WARN)
            else -> Triple(R.string.hero_ready, R.string.hero_ready_detail, Tone.OK)
        }
        connectionState.showText(getString(title)); connectionState.setTextColor(ui.toneColor(tone))
        connectionDetail.showText(if (title == R.string.hero_offline) "${BridgeService.linkStatus(this)}\n${getString(detail)}" else getString(detail))
        if (!pairing) pairButton?.apply { isEnabled = !pending; showText(if (pending) getString(R.string.pending_revocation) else getString(R.string.pair_connect)) }
        scanButton?.isEnabled = !pairing && !pending
        if (identity != null) {
            pauseButton?.let { button ->
                button.showText(getString(if (policy.pausedAll) R.string.resume_all else R.string.stop_all))
                if (button.tag != policy.pausedAll) {
                    button.tag = policy.pausedAll
                    button.background = ui.pressSurface(if (policy.pausedAll) ui.accent else (ui.danger and 0x00FFFFFF) or 0x26000000, 15)
                    button.setTextColor(if (policy.pausedAll) ui.onAccent else ui.danger)
                }
            }
            reconnectButton?.visibility = if (linked) View.GONE else View.VISIBLE
            pauseOperations.bind(policy.pausedOperations)
        }
        val unlock = unlockState(policy)
        fun row(key: String, value: String, tone: Tone) { homeRows[key]?.bind(value, tone) }
        row("link", getString(if (linked) R.string.connected else R.string.state_offline), if (linked) Tone.OK else Tone.WARN)
        row("accessibility", getString(if (accessible) R.string.enabled else R.string.state_needs), if (accessible) Tone.OK else Tone.WARN)
        val appCount = when (policy.appMode) {
            AppMode.ALLOWLIST -> getString(R.string.state_count, granted.size)
            AppMode.BLOCKLIST -> getString(R.string.state_almost_all)
            AppMode.YOLO -> getString(R.string.state_all)
        }
        row("apps", appCount, if (noApps || policy.appMode != AppMode.ALLOWLIST) Tone.WARN else Tone.OK)
        row("tools", getString(R.string.state_on_count, policy.tools.size), if (policy.tools.isEmpty()) Tone.WARN else Tone.OK)
        row("unlock", unlock.first, unlock.second)
        val battery = systemStates.getValue("battery").allowed == true
        row("battery", getString(if (battery) R.string.state_ok else R.string.state_needs), if (battery) Tone.OK else Tone.WARN)
        unlockRow.bind(unlock.first, unlock.second, getString(R.string.access_unlock_detail))
        toolRows.forEach { (tool, row) -> row.bind(tool in policy.tools) }
        toolGroups.forEach { (group, tools) ->
            val on = tools.count { it in policy.tools }
            group.bind(if (on == 0) getString(R.string.state_all_off) else getString(R.string.state_ratio, on, tools.size), if (on == 0) Tone.OFF else Tone.OK)
        }
        renderAllowedApps(policy, granted)
        val tree = prefs.transferTree
        transferFolder.bindDetail(tree?.lastPathSegment ?: getString(R.string.transfer_folder_empty))
        clearTransferFolder.visibility = if (tree == null) View.GONE else View.VISIBLE
        shizukuToggle.bind(prefs.shizukuEnabled)
        val liveUpdates = BridgeNotificationChannels.liveUpdateAvailability(this)
        liveUpdatesToggle.toggle.isEnabled = liveUpdates == LiveUpdateAvailability.AVAILABLE
        liveUpdatesToggle.bind(prefs.liveUpdatesEnabled && liveUpdates == LiveUpdateAvailability.AVAILABLE)
        liveUpdatesStatus.showText(getString(liveUpdates.messageResource))
        val connectionHidden = getSystemService(android.app.NotificationManager::class.java)
            .getNotificationChannel(BridgeNotificationChannels.CONNECTION)?.importance == android.app.NotificationManager.IMPORTANCE_NONE
        connectionNotificationRow.bindDetail(getString(if (connectionHidden) R.string.connection_notification_hidden else R.string.connection_notification_visible))
        permissionViews.forEach { (key, view) ->
            val permission = systemStates.getValue(key)
            val (label, rowTone) = when (permission.allowed) {
                true -> R.string.state_ok to Tone.OK
                false -> if (key in optionalPermissions) R.string.state_none to Tone.OFF else R.string.state_needs to Tone.WARN
                null -> R.string.state_check to Tone.OFF
            }
            view.bind(getString(label), rowTone, permission.description)
        }
    }
    /** Remote unlock needs three separate things; name the first one that is missing. */
    private fun unlockState(policy: AccessPolicy): Pair<String, Tone> {
        val store = LocalUnlockStore(this)
        return when {
            !prefs.unlockEnabled && "phone_unlock" !in policy.tools -> getString(R.string.disabled) to Tone.OFF
            store.retryBlocked -> getString(R.string.unlock_state_blocked) to Tone.DANGER
            !store.configured -> getString(R.string.unlock_state_no_secret) to Tone.WARN
            !prefs.unlockEnabled || "phone_unlock" !in policy.tools -> getString(R.string.unlock_state_off_part) to Tone.WARN
            else -> getString(R.string.unlock_state_ready) to Tone.OK
        }
    }
    private fun renderAllowedApps(policy: AccessPolicy, granted: Map<String, AppAccess>) {
        val signature = "${policy.appMode}$granted"
        if (signature == allowedSignature) return
        allowedSignature = signature; allowedApps.removeAllViews()
        if (policy.appMode != AppMode.ALLOWLIST) {
            ui.note(allowedApps, getString(if (policy.appMode == AppMode.YOLO) R.string.yolo_note else R.string.access_blocklist_note), ui.warning); return
        }
        if (granted.isEmpty()) { ui.note(allowedApps, getString(R.string.access_no_apps), ui.warning); return }
        granted.map { (pkg, access) -> Triple(pkg, AppVisuals.label(this, pkg), access) }.sortedBy { it.second }.forEach { (pkg, label, access) ->
            allowedApps.addView(ui.statusRow(label, AppVisuals.icon(this, pkg)) { openApps(pkg) }.apply { bind(AppVisuals.access(this@MainActivity, access), AppVisuals.tone(access)) })
            ui.divider(allowedApps)
        }
    }
    private fun confirmUnpair() {
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.unpair_title))
            .setMessage(getString(R.string.unpair_detail))
            .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.unpair)) { _, _ ->
                runCatching {
                    val identity = prefs.identity ?: return@runCatching
                    prefs.setFlag("pausedAll", true); prefs.pendingRevocation = identity; prefs.identity = null
                    BridgeService.start(this); render()
                }.onFailure { message(it.message ?: getString(R.string.unpair_error)) }
            }.create()
        ui.showDialog(dialog)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ui.danger)
    }
    private fun saveSettings(success: String? = null, action: () -> Unit) {
        runCatching(action).onSuccess { success?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() } }
            .onFailure { message(it.message ?: getString(R.string.save_error)) }
        updateStatus()
    }
    private fun openAppSettings() { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    private fun openNotificationSettings() { openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
    private fun openNotificationChannelSettings(channel: String) {
        openSettings(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channel))
    }
    private fun requestMediaPermissions(images: Boolean, videos: Boolean) {
        val permissions = if (Build.VERSION.SDK_INT >= 33) buildList {
            if (images) add(Manifest.permission.READ_MEDIA_IMAGES)
            if (videos) add(Manifest.permission.READ_MEDIA_VIDEO)
        } else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (permissions.isEmpty()) return
        requestPermissions(permissions.toTypedArray(), 12)
    }
    private fun openSettings(intent: Intent) { runCatching { startActivity(intent) }.onFailure { message(getString(R.string.settings_entry_error)) } }
    private fun message(value: String) { ui.showDialog(AlertDialog.Builder(this).setMessage(value).setPositiveButton(getString(R.string.acknowledge), null).create()) }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (prefs.identity != null) BridgeService.start(this)
        updateStatus()
        if (grantResults.isNotEmpty() && grantResults.all { it != PackageManager.PERMISSION_GRANTED }) {
            ui.showDialog(AlertDialog.Builder(this).setMessage(getString(R.string.permission_not_granted))
                .setNegativeButton(getString(R.string.later), null).setPositiveButton(getString(R.string.open_settings)) { _, _ -> if (requestCode == 11) openNotificationSettings() else openAppSettings() }.create())
        }
    }
}
