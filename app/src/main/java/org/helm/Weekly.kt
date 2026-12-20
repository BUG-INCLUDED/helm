package org.helm

import android.app.job.*
import android.content.*
import android.net.Uri
import androidx.core.net.toUri
import android.os.PersistableBundle
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*

internal enum class Destination(val label:String,val jobId:Int) {
    LOCAL("First folder",7101), PROVIDER("Second folder",7102)
}

internal object Weekly {
    private inline fun bestEffort(action:()->Unit) {
        try { action() } catch (_:Exception) {
            android.util.Log.w("Helm","Could not finish backup cleanup")
        }
    }

    private fun prefs(c:Context,d:Destination)=c.getSharedPreferences("weekly.${d.name}",Context.MODE_PRIVATE)
    fun enabled(c:Context,d:Destination)=prefs(c,d).contains("tree")
    fun success(c:Context,d:Destination)=prefs(c,d).getLong("success",0)
    fun failed(c:Context,d:Destination)=prefs(c,d).getBoolean("failed",false)
    private fun alias(d:Destination)="helm.weekly.${d.name}"
    private fun keystore()=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun protect(d:Destination,key:Archive.ExportKey):String {
        val secret=keystore().getKey(alias(d),null) as? SecretKey ?:
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias(d),KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,secret)
        val plain=key.bytes()
        return try { Base64.getEncoder().encodeToString(cipher.iv+cipher.doFinal(plain)) }
        finally { plain.fill(0) }
    }

    private fun unprotect(d:Destination,encoded:String):Archive.ExportKey {
        val secret=keystore().getKey(alias(d),null) as SecretKey
        val bytes=Base64.getDecoder().decode(encoded)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,bytes,0,12))
        return Archive.ExportKey(cipher.doFinal(bytes,12,bytes.size-12))
    }

    private const val grants=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    // Never enumerate/delete a user's folder. Only rotate URIs created by this installation.
    internal fun save(c:Context,tree:Uri,key:Archive.ExportKey):String {
        val data=key.seal(Archive.snapshot(Delivery.database(c),c))
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val name="Helm-weekly-${System.currentTimeMillis()}-${UUID.randomUUID()}.helm"
        val cr=c.contentResolver
        val uri=checkNotNull(DocumentsContract.createDocument(cr,parent,"application/octet-stream",name))
        checkNotNull(cr.openOutputStream(uri,"wt")).use { it.write(data) }
        val read=Archive.read(checkNotNull(cr.openInputStream(uri)))
        check(data.contentEquals(read))
        return uri.toString()
    }

    @Synchronized fun enable(c:Context,d:Destination,tree:Uri,key:Archive.ExportKey) {
        require(!enabled(c,d))
        require(Destination.entries.none { prefs(c,it).getString("tree",null)==tree.toString() })
        val wrapped=protect(d,key)
        c.contentResolver.takePersistableUriPermission(tree,grants)
        try {
            val first=save(c,tree,key)
            val job=JobInfo.Builder(d.jobId,ComponentName(c,BackupJob::class.java))
                .setPeriodic(TimeUnit.DAYS.toMillis(7)).setPersisted(true)
                .setRequiresBatteryNotLow(true)
                .setExtras(PersistableBundle().apply { putString("slot",d.name) }).build()
            check(c.getSystemService(JobScheduler::class.java).schedule(job)==JobScheduler.RESULT_SUCCESS)
            val ok=prefs(c,d).edit().putString("tree",tree.toString()).putString("key",wrapped)
                .putLong("success",System.currentTimeMillis()).putString("files",first).commit()
            check(ok)
        } catch(e:Exception) {
            disable(c,d)
            bestEffort { c.contentResolver.releasePersistableUriPermission(tree,grants) }
            throw e
        }
    }

    @Synchronized fun disable(c:Context,d:Destination) {
        c.getSystemService(JobScheduler::class.java).cancel(d.jobId)
        val p=prefs(c,d)
        val tree=p.getString("tree",null)
        p.edit(commit=true) { clear() }
        bestEffort { keystore().deleteEntry(alias(d)) }
        if(tree!=null) bestEffort { c.contentResolver.releasePersistableUriPermission(tree.toUri(),grants) }
    }

    @Synchronized fun run(c:Context,d:Destination):Boolean {
        val p=prefs(c,d)
        val tree=p.getString("tree",null)?:return true
        try {
            val uri=unprotect(d,checkNotNull(p.getString("key",null))).use { save(c,tree.toUri(),it) }
            val old=p.getString("files","").orEmpty().lines().filter { it.isNotBlank() }
            val files=listOf(uri)+old
            p.edit(commit=true) {
                putLong("success",System.currentTimeMillis())
                putBoolean("failed",false)
                putString("files",files.take(4).joinToString("\n"))
            }
            for(file in files.drop(4)) {
                if(file in files.take(4)) continue
                bestEffort {
                    val target=file.toUri()
                    val name=c.contentResolver.query(target,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null }
                    if(name!=null && name.endsWith(".helm") &&
                        name.startsWith("Helm-weekly-"))
                        DocumentsContract.deleteDocument(c.contentResolver,target)
                }
            }
            return true
        } catch (_:Exception) {
            p.edit { putBoolean("failed",true) }
            return false
        }
    }
}

class BackupJob:JobService() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val jobs=mutableMapOf<Int,Job>()
    override fun onStartJob(params:JobParameters):Boolean {
        val dest=Destination.entries.find { it.name==params.extras.getString("slot") }?:return false
        jobs[params.jobId]=scope.launch {
            val retry=!Weekly.run(applicationContext,dest)
            withContext(Dispatchers.Main) {
                jobs.remove(params.jobId)
                jobFinished(params,retry)
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
