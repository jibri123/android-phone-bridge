package io.github.hsd221.phonebridge

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.UserManager
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import io.github.hsd221.phonebridge.ui.BridgeUi
import io.github.hsd221.phonebridge.ui.ButtonKind
import io.github.hsd221.phonebridge.ui.Field
import io.github.hsd221.phonebridge.ui.ToggleRow
import io.github.hsd221.phonebridge.ui.WidthBoundFrame

/** Non-exported, secure, local-only configuration. Existing secrets are never filled back in. */
class UnlockSettingsActivity : Activity() {
    private lateinit var ui: BridgeUi
    private lateinit var prefs: BridgePrefs
    private lateinit var store: LocalUnlockStore
    private lateinit var enabled: ToggleRow
    private lateinit var field: Field
    private lateinit var patternGrid: LinearLayout
    private lateinit var patternState: android.widget.TextView
    private lateinit var status: android.widget.TextView
    private lateinit var statusDetail: android.widget.TextView
    private lateinit var count: android.widget.TextView
    private lateinit var formTitle: android.widget.TextView
    private lateinit var form: LinearLayout
    private lateinit var scroll: android.widget.ScrollView
    private lateinit var reveal: Button
    private lateinit var saveButton: Button
    private lateinit var resetButton: Button
    private lateinit var changeButton: Button
    private lateinit var deleteButton: Button
    private var editing = false
    private var revealed = false
    private val points = mutableListOf<Button>()
    private var sequence = ""
    private var kind = UnlockKind.PIN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        prefs = BridgePrefs(this); store = LocalUnlockStore(this); ui = BridgeUi(this)
        val body = ui.column()
        body.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val top = ui.row()
        top.addView(ui.button(getString(R.string.back_with_symbol), ButtonKind.QUIET) { finish() }, LinearLayout.LayoutParams(-2, -2))
        body.addView(top)
        body.addView(ui.text(getString(R.string.check_unlock), 26f, true), ui.gap(top = 6, bottom = 16))
        val hero = ui.card(body, 22)
        status = ui.text("", 26f, true).apply { id = R.id.unlock_status; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        hero.addView(status, ui.gap(bottom = 8))
        statusDetail = ui.text("", 15f, tint = ui.secondary)
        hero.addView(statusDetail, ui.gap(bottom = 6))
        resetButton = ui.addButton(hero, getString(R.string.unlock_reset_short), ButtonKind.PRIMARY, R.id.unlock_reset_attempt) {
            save { requireLocalUser(); store.allowNextAttempt() }
        }
        changeButton = ui.addButton(hero, getString(R.string.unlock_change), ButtonKind.SECONDARY) { editing = !editing; clearInput(); refresh() }
        form = ui.column(); body.addView(form)
        val credential = ui.section(form, getString(R.string.unlock_form_new))
        formTitle = form.getChildAt(0) as android.widget.TextView
        val modes = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        UnlockKind.entries.forEach { mode ->
            modes.addView(RadioButton(this).apply {
                id = when (mode) { UnlockKind.PIN -> R.id.unlock_kind_pin; UnlockKind.PASSWORD -> R.id.unlock_kind_password; UnlockKind.PATTERN -> R.id.unlock_kind_pattern }
                text = getString(mode.labelRes); minHeight = ui.dp(52); setTextColor(ui.ink); textSize = 14f; setSingleLine(); setPadding(0, 0, ui.dp(8), 0)
                isSaveEnabled = false
                setOnCheckedChangeListener { _, checked -> if (checked) { kind = mode; updateKind() } }
            })
        }
        credential.addView(modes, ui.gap(top = 6))
        field = ui.field(getString(R.string.pin_password), getString(R.string.credential_hint), R.id.unlock_credential)
        field.input.apply {
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        reveal = ui.button(getString(R.string.unlock_show), ButtonKind.SECONDARY) { revealed = !revealed; applyInputType() }.apply { minWidth = ui.dp(88); minimumWidth = ui.dp(88) }
        // The state sits above the field, where the keyboard cannot cover it.
        count = ui.text("", 16f, true).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; labelFor = field.input.id }
        credential.addView(count, ui.gap(top = 4, bottom = 10))
        field.getChildAt(0).visibility = View.GONE
        val entry = ui.row().apply { gravity = android.view.Gravity.TOP }
        entry.addView(field, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(10) })
        entry.addView(reveal, LinearLayout.LayoutParams(-2, ui.dp(54)))
        credential.addView(entry)
        field.input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = bindEntry()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        patternGrid = ui.column()
        patternGrid.addView(ui.text(getString(R.string.pattern_note), 14f))
        for (row in 0..2) {
            val line = ui.row()
            for (column in 0..2) {
                val index = row * 3 + column + 1
                val point = ui.button(index.toString(), ButtonKind.SECONDARY) {
                    sequence = PatternSequence.normalize(sequence + index)
                    bindPattern()
                }.apply {
                    contentDescription = getString(R.string.pattern_node, index)
                    isSaveEnabled = false
                }
                points.add(point)
                line.addView(point, LinearLayout.LayoutParams(0, ui.dp(60), 1f).apply { setMargins(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3)) })
            }
            patternGrid.addView(line)
        }
        patternState = ui.text("", 14f).apply { id = R.id.unlock_pattern_state }
        patternGrid.addView(patternState, ui.gap(top = 8))
        ui.addButton(patternGrid, getString(R.string.clear_pattern), ButtonKind.QUIET, R.id.unlock_pattern_clear) { sequence = ""; bindPattern() }
        credential.addView(patternGrid)
        saveButton = ui.addButton(credential, getString(R.string.unlock_save_action), ButtonKind.PRIMARY, R.id.unlock_save) {
            save {
                requireLocalUser()
                val value = UnlockCredential(kind, if (kind == UnlockKind.PATTERN) sequence else field.input.text.toString())
                store.save(value)
                clearInput(); editing = false
                getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(field.input.windowToken, 0)
                scroll.scrollTo(0, 0)
                Toast.makeText(this, getString(R.string.credential_saved), Toast.LENGTH_LONG).show()
            }
        }
        ui.note(credential, getString(R.string.unlock_test_note))
        val access = ui.section(body, getString(R.string.nav_access))
        enabled = ui.toggle(getString(R.string.unlock_allow), getString(R.string.unlock_allow_detail), R.id.unlock_enabled) { value ->
            save {
                requireLocalUser()
                // One visible switch drives both the unlock consent and its tool, so they cannot disagree.
                prefs.setPermissions(tools = prefs.policy().tools.let { if (value) it + "phone_unlock" else it - "phone_unlock" })
                prefs.unlockEnabled = value
            }
        }
        access.addView(enabled)
        ui.space(body, 8)
        ui.note(body, getString(R.string.local_unlock_subtitle))
        ui.note(body, getString(R.string.recovery_detail))
        deleteButton = ui.addButton(body, getString(R.string.unlock_delete_short), ButtonKind.DANGER, R.id.unlock_delete) {
            ui.showDialog(android.app.AlertDialog.Builder(this).setTitle(R.string.unlock_delete_short).setMessage(R.string.unlock_delete_confirm)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.unlock_delete_short) { _, _ ->
                    save { requireLocalUser(); prefs.unlockEnabled = false; store.clear(); clearInput(); editing = false }
                }.create())
        }
        scroll = ui.scroll(body)
        // When the keyboard opens, bring the whole form (state, field and save button) above it.
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top < oldBottom - oldTop && field.input.hasFocus()) scroll.post { scroll.smoothScrollTo(0, form.top) }
        }
        val root = FrameLayout(this)
        root.addView(WidthBoundFrame(this).apply { addView(scroll) }, FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER_HORIZONTAL))
        ui.attach(this, root)
        modes.check(R.id.unlock_kind_pin)
        updateKind(); refresh()
    }
    override fun onResume() {
        super.onResume()
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) { finish(); return }
        refresh()
    }
    override fun onPause() { clearInput(); super.onPause() }
    private fun requireLocalUser() {
        check(!getSystemService(KeyguardManager::class.java).isKeyguardLocked && getSystemService(UserManager::class.java).isUserUnlocked) { getString(R.string.unlock_user_required) }
    }
    private fun clearInput() { field.input.text.clear(); sequence = ""; revealed = false; applyInputType(); bindPattern() }
    private fun updateKind() {
        clearInput()
        field.visibility = if (kind == UnlockKind.PATTERN) View.GONE else View.VISIBLE
        patternGrid.visibility = if (kind == UnlockKind.PATTERN) View.VISIBLE else View.GONE
        (field.parent as View).visibility = field.visibility
    }
    private fun applyInputType() {
        val pin = kind == UnlockKind.PIN
        val type = when {
            pin && revealed -> InputType.TYPE_CLASS_NUMBER
            pin -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            revealed -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (field.input.inputType != type) { field.input.inputType = type; field.input.setSelection(field.input.text.length) }
        reveal.setText(if (revealed) R.string.unlock_hide else R.string.unlock_show)
        bindEntry()
    }
    /** Shows how much is typed and that it is not saved yet; the value itself is never written here. */
    private fun bindEntry() {
        val length = if (kind == UnlockKind.PATTERN) sequence.length else field.input.text.length
        val valid = runCatching { UnlockCredential(kind, if (kind == UnlockKind.PATTERN) sequence else field.input.text.toString()) }.isSuccess
        val entered = getString(if (kind == UnlockKind.PIN) R.string.unlock_count_pin else R.string.unlock_count_password, length)
        count.text = when {
            length == 0 -> getString(R.string.unlock_count_empty)
            length < 4 -> getString(R.string.unlock_count_short, entered)
            else -> entered
        }
        count.setTextColor(if (length == 0) ui.secondary else ui.warning)
        reveal.isEnabled = length > 0
        saveButton.isEnabled = valid
        saveButton.background = ui.pressSurface(if (valid) ui.accent else ui.mutedSurface, 15)
    }
    private fun bindPattern() {
        points.forEachIndexed { index, button ->
            val order = sequence.indexOf(('1'.code + index).toChar())
            button.text = if (order >= 0) "${index + 1} · ${order + 1}" else (index + 1).toString()
            button.isEnabled = order < 0
        }
        patternState.text = resources.getQuantityString(R.plurals.unlock_pattern_points, sequence.length, sequence.length)
        bindEntry()
    }
    private fun refresh() {
        val saved = store.configured
        enabled.bind(prefs.unlockEnabled && "phone_unlock" in prefs.policy().tools)
        val kindName = runCatching { store.read()?.kind }.getOrNull()?.let { getString(it.labelRes) }
        status.text = when {
            !saved -> getString(R.string.unlock_hero_none)
            store.retryBlocked -> getString(R.string.unlock_hero_blocked)
            kindName != null -> getString(R.string.unlock_hero_saved, kindName)
            else -> getString(R.string.unlock_hero_unknown)
        }
        status.setTextColor(if (!saved) ui.warning else if (store.retryBlocked) ui.danger else ui.success)
        statusDetail.text = when {
            !saved -> getString(R.string.unlock_none_detail)
            store.retryBlocked -> getString(R.string.unlock_blocked_detail)
            store.savedAt > 0 -> getString(R.string.unlock_saved_at, android.text.format.DateUtils.formatDateTime(this, store.savedAt,
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME))
            else -> getString(R.string.unlock_saved_plain)
        }
        resetButton.visibility = if (store.retryBlocked) View.VISIBLE else View.GONE
        changeButton.visibility = if (saved) View.VISIBLE else View.GONE
        changeButton.setText(if (editing) R.string.unlock_change_cancel else R.string.unlock_change)
        deleteButton.visibility = if (saved) View.VISIBLE else View.GONE
        form.visibility = if (!saved || editing) View.VISIBLE else View.GONE
        formTitle.setText(if (saved) R.string.unlock_form_change else R.string.unlock_form_new)
    }
    private fun save(action: () -> Unit) {
        runCatching(action).onFailure {
            // Never reflect crypto/input exceptions, which could include sensitive data.
            val message = if (it is IllegalArgumentException) getString(R.string.credential_format_error) else getString(R.string.unlock_save_error)
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        refresh()
    }
}
