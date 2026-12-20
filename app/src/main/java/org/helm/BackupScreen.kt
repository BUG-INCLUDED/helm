package org.helm

import android.net.Uri
import androidx.core.net.toUri
import android.content.Intent
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun BackupScreen(restoreFirst:Boolean,onRestored:()->Unit) {
    val c = LocalContext.current
    val access=LocalFinancialAccess.current
    val scope = rememberCoroutineScope()
    var secretField by remember { mutableStateOf(TextFieldState()) }
    var confirmField by remember { mutableStateOf(TextFieldState()) }
    val password = secretField.text.toString()
    val confirmation = confirmField.text.toString()
    var restoring by rememberSaveable { mutableStateOf(restoreFirst) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<Snapshot?>(null) }

    var destination by rememberSaveable { mutableStateOf<Destination?>(null) }
    var recovery by remember { mutableStateOf<String?>(null) }
    var recoveryScope by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var weekly by rememberSaveable { mutableStateOf(Destination.entries.any { Weekly.enabled(c,it) }) }
    fun transfer(uri: Uri?, importing: Boolean,slot:Destination?=null) {
        if (uri == null) return
        if (password.isEmpty() || !importing && (password.length<12 || password!=confirmation)) {
            message = "Re-enter your password or recovery key, then choose the file again."
            return
        }
        val secret = password.toCharArray()
        secretField = TextFieldState()
        confirmField = TextFieldState()
        busy = true
        message = ""
        scope.launch {
            try {
                var code:String?=null
                val result = withContext(Dispatchers.IO) {
                    fun read() = Archive.read(checkNotNull(c.contentResolver.openInputStream(uri)))
                    if (importing) {
                        Archive.open(read(),secret)
                    } else {
                        Archive.createKey(secret).use { key ->
                            if(slot!=null) Weekly.enable(c.applicationContext,slot,uri,key)
                            else {
                                val sealed = key.seal(Archive.snapshot(Delivery.database(c),c))
                                checkNotNull(c.contentResolver.openOutputStream(uri,"wt")).use { it.write(sealed) }
                                check(sealed.contentEquals(read()))
                            }
                            code=key.recovery()
                        }
                        null
                    }
                }
                if (result == null) {
                    version++
                    message=if(slot==null) "Backup saved and verified." else "Weekly backups are on. First copy verified."
                    recoveryScope=if(slot==null) "this backup" else "the weekly backups from this setup in the ${slot.label.lowercase()}"
                    recovery=code
                } else preview=result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message=if(importing) "Couldn’t open the backup. Your data hasn’t changed. Check the file and its password or recovery key, then try again."
                    else "Couldn’t verify the backup. Keep your last copy and try a different folder."
            } finally {
                secret.fill(0.toChar())
                busy=false
            }
        }
    }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        transfer(it,false)
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it,true) }
    val folder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        destination?.let { transfer(uri,false,it) }
        destination=null
    }
    Note("Backups include tasks, history, payments, plans and personal preferences. Device permissions and phone sleep estimates stay on this phone.")
    if (!restoring) Note("Save your password in a password manager. If you lose both the password and recovery key, you can’t restore this backup.")
    @Composable fun passwordField(label:String,field:TextFieldState) {
        OutlinedSecureTextField(field,Modifier.fillMaxWidth().padding(vertical=6.dp),
            label={Text(label)},enabled=!busy,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
    }
    passwordField(if(restoring) "Password or recovery key" else "Backup password",secretField)
    if(!restoring) {
        passwordField("Confirm password",confirmField)
        Note(if (confirmation.isNotEmpty() && password!=confirmation) "Passwords must match." else "Use 12 or more characters.")
    }
    Button({
        if(access.locked) access.unlock()
        else if(restoring) open.launch(arrayOf("*/*"))
        else create.launch("Helm-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))+".helm")
    },Modifier.fillMaxWidth().heightIn(min=48.dp),shape=shape,
        enabled=!busy && if(restoring) password.isNotEmpty() else password.length>=12 && password==confirmation) {
        Text(if(busy) (if(restoring) "Checking backup…" else "Updating backups…") else if(access.locked) "Unlock to continue" else if(restoring) "Choose backup file" else "Back up now")
    }
    TextButton({
        secretField=TextFieldState()
        confirmField=TextFieldState()
        message=""
        recovery=null
        restoring=!restoring
    },enabled=!busy) { Text(if(restoring) "Back up instead" else "Restore from backup") }
    if(message.isNotEmpty()) Note(message)
    if(recovery!=null && access.locked) UnlockFinance()
    else recovery?.let { code ->
        var reveal by remember(code) { mutableStateOf(false) }
        Section("Recovery key")
        Note("This key opens $recoveryScope. Store it separately now. Anyone with the key and file can read your data.")
        Entry(if(reveal) "Hide key" else "Show key","") { reveal=!reveal }
        if(reveal) SelectionContainer { Text(code) }
        TextButton({
            val email=Intent(Intent.ACTION_SENDTO,"mailto:".toUri())
                .putExtra(Intent.EXTRA_SUBJECT,"Helm backup recovery key")
                .putExtra(Intent.EXTRA_TEXT,"Helm recovery key for $recoveryScope\n\n$code\n\nKeep this key separate from the backup. Anyone with both can read the data.")
            try { c.startActivity(Intent.createChooser(email,"Choose an email app")) }
            catch(_:android.content.ActivityNotFoundException) { message="No email app found. Select Show key, then copy it to a safe place." }
        }) { Text("Draft email with recovery key") }
        Note("Review the draft before sending. Keep the backup file and password out of the email.")
        TextButton({recovery=null}) { Text("Dismiss recovery key") }
    }
    if(!restoring) {
        Entry("Weekly backups",if(weekly) "−" else "+") { weekly=!weekly }
        if(weekly && access.locked) UnlockFinance()
        else if(weekly) {
            Note("Confirm a password above and choose a dedicated folder for each location. Where possible, Helm keeps the latest 4 verified weekly copies. Manual backups stay in place.")
            Note("Android can delay backups. Check your provider for cloud uploads. Some providers only support manual backups.")
            key(version) {
                Destination.entries.forEach { slot ->
                    Section(slot.label)
                    if(Weekly.enabled(c,slot)) {
                        val date=java.text.DateFormat.getDateTimeInstance().format(java.util.Date(Weekly.success(c,slot)))
                        Note("Last verified · $date")
                        if(Weekly.failed(c,slot)) Note("Backup failed. Check folder access. Android will retry.")
                        TextButton({
                            busy=true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { Weekly.disable(c.applicationContext,slot) }
                                    message="Weekly backups stopped for this folder. Your existing files are still there."
                                    version++
                                } finally { busy=false }
                            }
                        },enabled=!busy) { Text("Stop weekly backups") }
                    } else TextButton({
                        destination=slot
                        folder.launch(null)
                    },enabled=!busy && password.length>=12 && password==confirmation) { Text("Choose folder") }
                }
            }
        }
    }
    if(preview!=null && access.locked) UnlockFinance()
    else preview?.let { data ->
        AlertDialog(onDismissRequest={preview=null},title={Text("Replace all tasks and history?")},
            text={ Text("Schedules in backup · ${data.tasks.count { !it.deleted }}\nPast reminders · ${data.events.count { it.result!=null }}\n\n${if(data.preferences==null) "This older backup has no preferences. Review allergies before meal suggestions resume." else "Personal preferences and monthly plans will also be replaced."}\n\nYou’ll lose newer changes. Only future reminders will resume.") },
            dismissButton={ TextButton({preview=null}) {Text("Cancel")} },
            confirmButton={ TextButton({
                preview=null
                busy=true
                var restored=false
                Delivery.run(c,committed={ restored=true },finished={
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        busy=false
                        if(restored) onRestored()
                        message=if(restored) "Backup restored." else "Couldn’t restore the backup. Check Tasks before trying again."
                    }
                }) { db ->
                    data.replace(db,LocalDateTime.now())
                    db.stageProfile(PendingProfile(payload=data.preferences))
                }
            }) {Text("Replace and restore")} })
    }
}
