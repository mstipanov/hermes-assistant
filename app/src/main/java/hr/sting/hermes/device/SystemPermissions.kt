package hr.sting.hermes.device

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import hr.sting.hermes.R

/**
 * Everything Hermes needs from Android that the user grants outside the app's own
 * Allow / Confirm / Deny matrix: ordinary runtime permissions (a system prompt) and
 * the special accesses that only have a settings page.
 *
 * [actions] are canonical [DeviceActionCatalog] ids, so the Settings screen can name
 * the actions that need a grant without a second hand-written list.
 */
data class RuntimePermissionInfo(
    val permissions: List<String>,
    val labelRes: Int,
    val purposeRes: Int,
    val actions: List<String> = emptyList(),
    /** Android version that introduced the permission; older devices never ask. */
    val minSdk: Int = 0,
)

data class SpecialAccessInfo(
    val access: SpecialAccess,
    val labelRes: Int,
    val purposeRes: Int,
    val actions: List<String> = emptyList(),
)

object SystemPermissions {

    private const val PREFS = "permission_asks"

    /** Runtime permissions, grouped the way Android asks for them (fine + coarse together). */
    val runtime: List<RuntimePermissionInfo> = listOf(
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.READ_CONTACTS),
            labelRes = R.string.perm_contacts,
            purposeRes = R.string.perm_contacts_purpose,
            actions = listOf("lookup_contact", "place_call", "send_sms"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.CALL_PHONE),
            labelRes = R.string.perm_phone,
            purposeRes = R.string.perm_phone_purpose,
            actions = listOf("place_call"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.SEND_SMS),
            labelRes = R.string.perm_sms_send,
            purposeRes = R.string.perm_sms_send_purpose,
            actions = listOf("send_sms"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.READ_SMS),
            labelRes = R.string.perm_sms_read,
            purposeRes = R.string.perm_sms_read_purpose,
            actions = listOf("read_sms"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.READ_CALENDAR),
            labelRes = R.string.perm_calendar_read,
            purposeRes = R.string.perm_calendar_read_purpose,
            actions = listOf("read_calendar"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.WRITE_CALENDAR),
            labelRes = R.string.perm_calendar_write,
            purposeRes = R.string.perm_calendar_write_purpose,
            actions = listOf("add_calendar_event"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
            labelRes = R.string.perm_location,
            purposeRes = R.string.perm_location_purpose,
            actions = listOf("location"),
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.RECORD_AUDIO),
            labelRes = R.string.perm_mic,
            purposeRes = R.string.perm_mic_purpose,
        ),
        RuntimePermissionInfo(
            permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
            labelRes = R.string.perm_notifications,
            purposeRes = R.string.perm_notifications_purpose,
            minSdk = 33,
        ),
    )

    /** Accesses that have no runtime prompt: the only way in is their own system page. */
    val special: List<SpecialAccessInfo> = listOf(
        SpecialAccessInfo(
            access = SpecialAccess.NOTIFICATIONS,
            labelRes = R.string.access_notifications,
            purposeRes = R.string.access_notifications_purpose,
            actions = listOf("read_notifications"),
        ),
        SpecialAccessInfo(
            access = SpecialAccess.DO_NOT_DISTURB,
            labelRes = R.string.access_dnd,
            purposeRes = R.string.access_dnd_purpose,
            actions = listOf("do_not_disturb", "toggle_ringer"),
        ),
        SpecialAccessInfo(
            access = SpecialAccess.WRITE_SETTINGS,
            labelRes = R.string.access_write_settings,
            purposeRes = R.string.access_write_settings_purpose,
            actions = listOf("brightness"),
        ),
        SpecialAccessInfo(
            access = SpecialAccess.DISPLAY_OVER_OTHER_APPS,
            labelRes = R.string.access_overlay,
            purposeRes = R.string.access_overlay_purpose,
        ),
        SpecialAccessInfo(
            access = SpecialAccess.ACCESSIBILITY,
            labelRes = R.string.access_accessibility,
            purposeRes = R.string.access_accessibility_purpose,
        ),
        SpecialAccessInfo(
            access = SpecialAccess.ALL_FILES,
            labelRes = R.string.access_all_files,
            purposeRes = R.string.access_all_files_purpose,
        ),
        SpecialAccessInfo(
            access = SpecialAccess.USAGE_ACCESS,
            labelRes = R.string.access_usage,
            purposeRes = R.string.access_usage_purpose,
        ),
    )

    fun runtimeEntries(sdk: Int = Build.VERSION.SDK_INT): List<RuntimePermissionInfo> =
        runtime.filter { sdk >= it.minSdk }

    fun entryFor(permission: String): RuntimePermissionInfo? =
        runtime.firstOrNull { permission in it.permissions }

    fun isRuntime(permission: String): Boolean = entryFor(permission) != null

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isGranted(context: Context, entry: RuntimePermissionInfo): Boolean =
        entry.permissions.all { isGranted(context, it) }

    /** Location counts as granted with either accuracy, so `any` is the honest test. */
    fun anyGranted(context: Context, permissions: List<String>): Boolean =
        permissions.any { isGranted(context, it) }

    fun label(context: Context, permission: String): String {
        val entry = entryFor(permission) ?: return permission.substringAfterLast('.')
        return context.getString(entry.labelRes)
    }

    fun purpose(context: Context, permission: String): String =
        entryFor(permission)?.let { context.getString(it.purposeRes) }.orEmpty()

    /** True once this app has shown the system prompt for [permission] at least once. */
    fun wasAsked(context: Context, permission: String): Boolean =
        prefs(context).getBoolean(permission, false)

    fun rememberAsked(context: Context, permissions: Collection<String>) {
        val editor = prefs(context).edit()
        permissions.forEach { editor.putBoolean(it, true) }
        editor.apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ── Special access ────────────────────────────────────────────────────

    fun isGranted(context: Context, access: SpecialAccess): Boolean = when (access) {
        SpecialAccess.WRITE_SETTINGS -> Settings.System.canWrite(context)
        SpecialAccess.DO_NOT_DISTURB -> context.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true
        SpecialAccess.NOTIFICATIONS -> HermesNotificationListener.isEnabled(context)
        SpecialAccess.DISPLAY_OVER_OTHER_APPS -> Settings.canDrawOverlays(context)
        SpecialAccess.ACCESSIBILITY -> hasAccessibilityService(context)
        SpecialAccess.ALL_FILES -> Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
        SpecialAccess.USAGE_ACCESS -> hasUsageAccess(context)
    }

    private fun hasAccessibilityService(context: Context): Boolean {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }
    }

    @Suppress("DEPRECATION")
    private fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** The exact system page for [access], never the settings home screen. */
    fun intentFor(context: Context, access: SpecialAccess): Intent = when (access) {
        SpecialAccess.WRITE_SETTINGS ->
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri(context))

        SpecialAccess.DO_NOT_DISTURB ->
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

        SpecialAccess.NOTIFICATIONS ->
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        SpecialAccess.DISPLAY_OVER_OTHER_APPS ->
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri(context))

        SpecialAccess.ACCESSIBILITY ->
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

        SpecialAccess.ALL_FILES ->
            if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri(context))
            } else {
                appDetailsIntent(context)
            }

        SpecialAccess.USAGE_ACCESS ->
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }

    fun open(context: Context, access: SpecialAccess): Boolean =
        startSafely(context, intentFor(context, access))

    /** The app's own page, where a permission Android will not prompt for any more is toggled. */
    fun openAppSettings(context: Context): Boolean =
        startSafely(context, appDetailsIntent(context))

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))

    private fun startSafely(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrElse {
        false
    }

    private fun packageUri(context: Context): Uri = Uri.parse("package:${context.packageName}")
}
