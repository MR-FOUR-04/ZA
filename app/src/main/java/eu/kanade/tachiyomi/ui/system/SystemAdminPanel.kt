package eu.kanade.tachiyomi.ui.system

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.data.backend.AdminAuditEntry
import eu.kanade.tachiyomi.data.backend.AdminDonation
import eu.kanade.tachiyomi.data.backend.AdminOverview
import eu.kanade.tachiyomi.data.backend.AdminUser
import eu.kanade.tachiyomi.data.backend.VerseSystemApi
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_admin_amount
import tachiyomi.i18n.verse_admin_announcement
import tachiyomi.i18n.verse_admin_approve
import tachiyomi.i18n.verse_admin_audit
import tachiyomi.i18n.verse_admin_ban
import tachiyomi.i18n.verse_admin_confirm
import tachiyomi.i18n.verse_admin_donations
import tachiyomi.i18n.verse_admin_done
import tachiyomi.i18n.verse_admin_failed
import tachiyomi.i18n.verse_admin_grant_xp
import tachiyomi.i18n.verse_admin_overview
import tachiyomi.i18n.verse_admin_publish
import tachiyomi.i18n.verse_admin_reason
import tachiyomi.i18n.verse_admin_reject
import tachiyomi.i18n.verse_admin_revoke_xp
import tachiyomi.i18n.verse_admin_search_user
import tachiyomi.i18n.verse_admin_title
import tachiyomi.i18n.verse_admin_unban
import tachiyomi.i18n.verse_admin_unlock_all
import tachiyomi.i18n.verse_admin_users
import tachiyomi.i18n.verse_system_consent_cancel
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Owner admin panel. Shown only when the server says isAdmin for the
 * signed-in Google account; every action is re-checked server-side,
 * rate-limited and written to the audit log. Destructive actions
 * (ban, revoke XP) ask for confirmation first.
 */
@Composable
fun SystemAdminPanel() {
    val api = remember { Injekt.get<VerseSystemApi>() }
    val scope = rememberCoroutineScope()
    var overview by remember { mutableStateOf<AdminOverview?>(null) }
    var query by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<AdminUser>>(emptyList()) }
    var donations by remember { mutableStateOf<List<AdminDonation>>(emptyList()) }
    var audit by remember { mutableStateOf<List<AdminAuditEntry>>(emptyList()) }
    var amount by remember { mutableStateOf("1000") }
    var reason by remember { mutableStateOf("") }
    var announcement by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val doneText = stringResource(MR.strings.verse_admin_done)
    val failedText = stringResource(MR.strings.verse_admin_failed)

    fun reload() {
        scope.launch {
            overview = runCatching { api.adminOverview() }.getOrNull()
            donations = runCatching { api.adminDonations().donations }.getOrDefault(emptyList())
            audit = runCatching { api.adminAudit().entries }.getOrDefault(emptyList())
        }
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            message =
                try {
                    block()
                    doneText
                } catch (_: Exception) {
                    failedText
                }
            reload()
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(Modifier.fillMaxWidth().padding(4.dp)) {
        Text(
            stringResource(MR.strings.verse_admin_title),
            color = SystemVisuals.alertRed,
            fontWeight = FontWeight.Black,
            fontSize = 18.sp,
        )
        overview?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                "${stringResource(MR.strings.verse_admin_overview)}: " +
                    "${stringResource(MR.strings.verse_admin_users)} ${it.users} · " +
                    "XP ${it.totalXp} · ${stringResource(MR.strings.verse_admin_donations)} ${it.pendingDonations}",
                color = SystemVisuals.textSecondary,
                fontSize = 13.sp,
            )
        }
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message!!, color = SystemVisuals.goldBright, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(MR.strings.verse_admin_search_user)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    users = runCatching { api.adminUsers(query).users }.getOrDefault(emptyList())
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
        ) {
            Text(stringResource(MR.strings.verse_admin_users), color = Color.Black, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.filter { c -> c.isDigit() } },
                label = { Text(stringResource(MR.strings.verse_admin_amount)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it },
                label = { Text(stringResource(MR.strings.verse_admin_reason)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
        }
        users.forEach { user ->
            val username = user.username ?: return@forEach
            Spacer(Modifier.height(12.dp))
            Row {
                SystemAvatarFrame(
                    SystemVisuals.of("frame_bronze"),
                    username,
                    user.avatarUrl,
                    Modifier.size(44.dp),
                )
                Spacer(Modifier.size(10.dp))
                Column {
                    Text(
                        "$username · ${user.rank} · ${user.xp} XP" + if (user.banned) " · BANNED" else "",
                        color = SystemVisuals.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Text(user.email ?: "", color = SystemVisuals.textSecondary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row {
                OutlinedButton(
                    onClick = {
                        val delta = amount.toIntOrNull() ?: 0
                        if (delta > 0) act { api.adminXp(username, delta, reason.ifBlank { null }) }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(MR.strings.verse_admin_grant_xp), fontSize = 12.sp) }
                Spacer(Modifier.size(6.dp))
                OutlinedButton(
                    onClick = {
                        val delta = amount.toIntOrNull() ?: 0
                        if (delta > 0) {
                            confirmAction = {
                                act { api.adminXp(username, -delta, reason.ifBlank { null }) }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(MR.strings.verse_admin_revoke_xp), fontSize = 12.sp) }
            }
            Row {
                OutlinedButton(
                    onClick = { act { api.adminUnlockAll(username) } },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(MR.strings.verse_admin_unlock_all), fontSize = 12.sp) }
                Spacer(Modifier.size(6.dp))
                OutlinedButton(
                    onClick = {
                        if (user.banned) {
                            act { api.adminBan(username, false, reason.ifBlank { null }) }
                        } else {
                            confirmAction = {
                                act { api.adminBan(username, true, reason.ifBlank { null }) }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(
                            if (user.banned) MR.strings.verse_admin_unban else MR.strings.verse_admin_ban,
                        ),
                        fontSize = 12.sp,
                        color = SystemVisuals.alertRed,
                    )
                }
            }
        }
        if (donations.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(MR.strings.verse_admin_donations),
                color = SystemVisuals.goldBright,
                fontWeight = FontWeight.Bold,
            )
            donations.forEach { donation ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "${donation.username} · $${donation.amountUsd ?: 0} · ${donation.xp ?: 0} XP · ${donation.status}",
                    color = SystemVisuals.textPrimary,
                    fontSize = 13.sp,
                )
                Row {
                    OutlinedButton(
                        onClick = { act { api.adminReviewDonation(donation.id, true) } },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(MR.strings.verse_admin_approve), fontSize = 12.sp) }
                    Spacer(Modifier.size(6.dp))
                    OutlinedButton(
                        onClick = {
                            confirmAction = { act { api.adminReviewDonation(donation.id, false) } }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(MR.strings.verse_admin_reject), fontSize = 12.sp) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = announcement,
            onValueChange = { announcement = it },
            label = { Text(stringResource(MR.strings.verse_admin_announcement)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                if (announcement.isNotBlank()) {
                    act { api.adminAnnouncement("Verse", announcement) }
                    announcement = ""
                }
            },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SystemVisuals.gold),
        ) {
            Text(stringResource(MR.strings.verse_admin_publish), color = Color.Black, fontWeight = FontWeight.Bold)
        }
        if (audit.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(MR.strings.verse_admin_audit),
                color = SystemVisuals.goldBright,
                fontWeight = FontWeight.Bold,
            )
            audit.take(20).forEach { entry ->
                Text(
                    "${entry.action} · ${entry.target ?: ""} · ${entry.detail ?: ""}",
                    color = SystemVisuals.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }
    }

    confirmAction?.let { action ->
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text(stringResource(MR.strings.verse_admin_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAction = null
                        action()
                    },
                ) { Text(stringResource(MR.strings.verse_admin_confirm), color = SystemVisuals.alertRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) {
                    Text(stringResource(MR.strings.verse_system_consent_cancel))
                }
            },
        )
    }
}
