package org.helm

import java.io.*
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.UUID
import java.util.Base64
import java.util.concurrent.Callable
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.*

data class Snapshot(val tasks:List<Routine>,val events:List<Occurrence>,val preferences:ByteArray?=null) {
    fun validate() {
        preferences?.let(PortablePreferences::decode)
        val ids=tasks.associateBy { it.id }
        require(ids.size==tasks.size)
        tasks.forEach { r ->
            UUID.fromString(r.id)
            require(r.currency == DEFAULT_CURRENCY || r.financial && validCurrency(r.currency))
            require(r.activityType==null || r.activityType in titleOptions[r.category].orEmpty())
            require(r.sleepRole==null || r.category=="Sleep")
            require(r.category in types && r.anchor in -1000000L..1000000L)
            require((r.activeFrom?:0L) in -1000000L..1000000L)
            require(r.attempts in 1..99 && r.interval in 1..1440 && r.every in 1..9999)
            require((r.prepMinutes?:0) in 0..720)
            require(!r.payment || r.category=="Finance")
            require(r.incomplete == null || r.incomplete in listOf("Set time","Set date",HISTORY_ONLY))
            require(r.installments == null || r.payment && r.installments in 1..1200)
            require(r.principal == null || r.payment && r.principal > 0)
            if (r.checkIn) require(r.incomplete != null || r.monthDay > 0)
            if(r.historyOnly) require(r.deleted && r.payment && r.scheduledFor==null && r.amount==null)
            else if(r.payment && r.amount!=null) require(r.amount>0)
        }
        // A scheduled edit must never change the unit of an existing series.
        tasks.filter { it.financial }.groupBy { it.group }.values.forEach { series ->
            require(series.all { it.currency==series.first().currency })
        }
        val queued=tasks.filter { it.scheduledFor!=null }
        queued.groupBy { it.group }.forEach { (group,slots) ->
            require(slots.all { !it.deleted && it.scheduledFor!! in -1000000L..1000000L })
            require(slots.map { it.scheduledFor }.distinct().size==1)
            require(tasks.any { it.group==group && it.scheduledFor==null && !it.deleted })
        }
        require(events.map { it.task to it.day }.toSet().size==events.size)
        events.forEach { o ->
            val task=ids.getValue(o.task)
            require(o.cycleStart==null || task.checkIn && o.cycleStart in (o.day-31)..o.day)
            require(o.income==null && o.extraIncome==null || o.balance!=null && validIncome(o.income,o.extraIncome))
            require(o.sleepRole==null || task.category=="Sleep")
            require(task.scheduledFor==null)
            require(o.date in -1000000L..1000000L && o.day in -1000000L..1000000L)
            require(o.minuteOf(task) in 0..1439 && o.sent in 0..99)
            require(o.balance==null && o.borrowed==null || task.checkIn && o.result==Result.DONE &&
                o.balance!=null && o.borrowed!=null && o.borrowed>=0)
            require(o.paidAmount==null || task.payment && o.result==Result.DONE && o.paidAmount>0)
        }
    }

    // Called inside Delivery's database transaction. Keep completed rows even after a series was deleted.
    fun replace(db:Records, now:LocalDateTime) {
        validate()
        db.clearHistory()
        db.clearTasks()
        tasks.forEach { db.save(if(it.deleted || it.incomplete!=null || it.scheduledFor!=null) it else it.activate(now,it)) }
        val byId=tasks.associateBy { it.id }
        for (o in events) {
            val r=byId.getValue(o.task)
            val future=o.dueAt(r,java.time.ZoneId.systemDefault()) >
                now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            // Keep past moved occurrences as excluded so the original slot cannot fire again.
            if (o.result!=null) db.store(o)
            else if (future && !r.deleted && r.incomplete==null) db.store(o.copy(revision=UUID.randomUUID().toString(),sent=0,last=0))
            else if (o.movedDay!=null) db.store(o.finish(Result.UNDELIVERED,System.currentTimeMillis()))
        }
    }
}

object Archive {
    const val LIMIT=16*1024*1024
    private val portable="HELM-03".toByteArray()
    private const val RECOVERY_PREFIX="HELM3-"

    // Pre-rename archives authenticate their exact seven-byte header. Preserve it
    // for reading versions 01–03 only. New files always use the Helm signature.
    private val previousMagic=java.nio.ByteBuffer.allocate(4).putInt(0x414C4553).array()
    private val previousPortable=previousMagic+"-03".toByteArray()
    private val previousHeader=previousMagic+"-02".toByteArray()
    private val previousLegacy=previousMagic+"-01".toByteArray()
    private val random=SecureRandom()

    fun snapshot(store:Store, context:android.content.Context?=null):Snapshot = store.runInTransaction(Callable {
        val db=store.records()
        check(db.pendingProfile()==null)
        Snapshot(db.allTasks(),db.allOccurrences(),context?.let(PortablePreferences::capture))
    })

    private fun key(password:CharArray,salt:ByteArray):SecretKeySpec {
        val spec=PBEKeySpec(password,salt,600000,256)
        try {
            val bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try { SecretKeySpec(bytes,"AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }

    private fun DataOutputStream.opt(value:Long?) = writeLong(value?:Long.MIN_VALUE)
    private fun DataOutputStream.flag(value:Boolean?) = writeByte(when(value){null -> 0; false -> 1; true -> 2})
    private fun DataInputStream.opt() = readLong().takeUnless { it==Long.MIN_VALUE }
    private fun DataInputStream.flag() = when(readByte().toInt()){0 -> null; 1 -> false; 2 -> true; else -> error("Invalid flag")}

    private fun encode(data:Snapshot):ByteArray {
        data.validate()
        val buffer=ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            with(out) {
                writeInt(data.tasks.size)
                for(r in data.tasks) {
                    writeUTF(r.title); writeUTF(r.category); writeInt(r.minute); writeLong(r.anchor)
                    writeInt(r.every); writeInt(r.weekdays); writeInt(r.attempts); writeInt(r.interval)
                    writeInt(r.monthDay); writeBoolean(r.payment); writeUTF(r.id); writeBoolean(r.deleted)
                    writeUTF(r.family.orEmpty()); opt(r.retiredAt); opt(r.changedAt); opt(r.activeFrom)
                    opt(r.amount); opt(r.prepMinutes?.toLong())
                    writeUTF(r.incomplete.orEmpty()); writeUTF(r.guide.orEmpty())
                    opt(r.installments?.toLong()); opt(r.principal)
                }
                writeInt(data.events.size)
                for(o in data.events) {
                    writeUTF(o.task); writeLong(o.day); writeInt(o.sent); writeLong(o.last)
                    writeUTF(o.result?.name.orEmpty()); opt(o.resolved); opt(o.originalMinute?.toLong())
                    writeUTF(o.label.orEmpty()); opt(o.movedDay); opt(o.movedMinute?.toLong())
                    flag(o.flexible); writeUTF(o.revision.orEmpty()); opt(o.paidAmount); flag(o.prepSent); opt(o.balance); opt(o.borrowed)
                }
            }
        }
        val scheduled=data.tasks.filter { it.scheduledFor!=null }
        // Optional role tables follow the existing schedule extension. Earlier files end before them.
        val roles=data.tasks.withIndex().filter { it.value.sleepRole!=null }
        val journal=data.events.withIndex().filter { it.value.sleepRole!=null }
        val kinds=data.tasks.withIndex().filter { it.value.activityType!=null }
        val checkIns=data.events.withIndex().filter { with(it.value) { income!=null || extraIncome!=null || cycleStart!=null } }
        val currencies=data.tasks.withIndex().filter { it.value.currency!=DEFAULT_CURRENCY }
        val extended=data.preferences!=null || kinds.isNotEmpty() || checkIns.isNotEmpty() || currencies.isNotEmpty()
        if(extended || scheduled.isNotEmpty() || roles.isNotEmpty() || journal.isNotEmpty()) DataOutputStream(buffer).apply {
            writeInt(scheduled.size)
            scheduled.forEach { writeUTF(it.id); writeLong(checkNotNull(it.scheduledFor)) }
            if(extended || roles.isNotEmpty() || journal.isNotEmpty()) {
                writeInt(roles.size)
                roles.forEach { writeInt(it.index); writeUTF(checkNotNull(it.value.sleepRole).name) }
                writeInt(journal.size)
                journal.forEach { writeInt(it.index); writeUTF(checkNotNull(it.value.sleepRole).name) }
            }
            if(extended) {
                writeInt(if(data.preferences!=null) 8 else if(currencies.isEmpty()) 6 else 7)
                writeInt(kinds.size)
                kinds.forEach { writeInt(it.index); writeUTF(checkNotNull(it.value.activityType)) }
                writeInt(checkIns.size)
                checkIns.forEach { writeInt(it.index); opt(it.value.income); opt(it.value.extraIncome); opt(it.value.cycleStart) }
                if(data.preferences!=null || currencies.isNotEmpty()) {
                    writeInt(currencies.size)
                    currencies.forEach { writeInt(it.index); writeUTF(it.value.currency) }
                }
                data.preferences?.let { writeInt(it.size); write(it) }
            }
        }
        require(buffer.size()+128<=LIMIT)
        return buffer.toByteArray()
    }

    // Each set of exports has its own high-entropy key, wrapped by the user's password.
    // Android Keystore only protects the unattended copy, never the portable file.
    private fun encrypt(bytes:ByteArray,key:SecretKeySpec,aad:ByteArray):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        require(cipher.iv.size==12)
        cipher.updateAAD(aad)
        return cipher.iv+cipher.doFinal(bytes)
    }

    private fun decrypt(bytes:ByteArray,key:SecretKeySpec,aad:ByteArray):ByteArray {
        require(bytes.size>=28)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(aad)
        return cipher.doFinal(bytes,12,bytes.size-12)
    }

    class ExportKey internal constructor(private val material:ByteArray) : Closeable {
        init { require(material.size==108) }
        internal fun bytes()=material.copyOf()
        internal fun recovery():String {
            val raw=material.copyOfRange(0,32)
            return try { RECOVERY_PREFIX+Base64.getUrlEncoder().withoutPadding().encodeToString(raw) }
            finally { raw.fill(0) }
        }
        fun seal(data:Snapshot):ByteArray {
            val prefix=portable+material.copyOfRange(32,108)
            val body=encode(data)
            return try { prefix+encrypt(body,SecretKeySpec(material,0,32,"AES"),prefix) }
                finally { body.fill(0) }
        }
        override fun close() { material.fill(0) }
    }

    fun createKey(password:CharArray):ExportKey {
        require(password.size>=12)
        val raw=ByteArray(32).also(random::nextBytes)
        val salt=ByteArray(16).also(random::nextBytes)
        return try { ExportKey(raw+salt+encrypt(raw,key(password,salt),portable+salt)) }
        finally { raw.fill(0) }
    }

    fun seal(data:Snapshot,password:CharArray):ByteArray = createKey(password).use { it.seal(data) }

    private fun unlock(file:ByteArray,password:CharArray,version:ByteArray):ByteArray {
        require(file.size>=111)
        val prefix=file.copyOfRange(0,83)
        val salt=file.copyOfRange(7,23)
        val raw=try {
            decrypt(file.copyOfRange(23,83),key(password,salt),version+salt)
        } catch(e:java.security.GeneralSecurityException) {
            val marker=if(version.contentEquals(portable)) RECOVERY_PREFIX
                else previousMagic.toString(Charsets.US_ASCII)+"3-"
            if(password.size!=49 || marker.indices.any { password[it]!=marker[it] }) throw e
            Base64.getUrlDecoder().decode(String(password,6,43)).also { require(it.size==32) }
        }
        return try { decrypt(file.copyOfRange(83,file.size),SecretKeySpec(raw,"AES"),prefix) }
        finally { raw.fill(0) }
    }

    fun open(file:ByteArray,password:CharArray):Snapshot {
        require(file.size in (portable.size+44)..LIMIT)
        val input=DataInputStream(file.inputStream())
        val version=ByteArray(portable.size).also(input::readFully)
        val wrapped=version.contentEquals(portable) || version.contentEquals(previousPortable)
        val current=wrapped || version.contentEquals(previousHeader)
        val plain=if(wrapped) unlock(file,password,version) else {
            require(current || version.contentEquals(previousLegacy))
            val salt=ByteArray(16).also(input::readFully)
            val iv=ByteArray(12).also(input::readFully)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(password,salt),GCMParameterSpec(128,iv))
            cipher.updateAAD(version)
            cipher.doFinal(input.readBytes())
        }
        return try {
            with(DataInputStream(plain.inputStream())) {
                val tasks=List(readInt().also { require(it in 0..100000) }) {
                    Routine(readUTF(),readUTF(),readInt(),readLong(),readInt(),readInt(),
                        readInt(),readInt(),readInt(),readBoolean(),readUTF(),readBoolean(),
                        readUTF().ifEmpty { null },opt(),opt(),opt(),opt(),opt()?.toInt(),
                        if(current) readUTF().ifEmpty { null } else null,
                        if(current) readUTF().ifEmpty { null } else null,
                        if(current) opt()?.toInt() else null,if(current) opt() else null)
                }
                val events=List(readInt().also { require(it in 0..250000) }) {
                    Occurrence(readUTF(),readLong(),readInt(),readLong(),
                        readUTF().takeIf { it.isNotEmpty() }?.let(Result::valueOf),opt(),opt()?.toInt(),
                        readUTF().ifEmpty { null },opt(),opt()?.toInt(),flag(),readUTF().ifEmpty { null },opt(),flag(),if(current) opt() else null,if(current) opt() else null)
                }
                val queued=mutableMapOf<String,Long>()
                if(available()>0 && wrapped) {
                    repeat(readInt().also { require(it in 0..tasks.size) }) {
                        require(queued.put(readUTF(),readLong())==null)
                    }
                    require(tasks.count { it.id in queued }==queued.size)
                }
                fun readRoles(size:Int):Map<Int,SleepRole> {
                    val roles=mutableMapOf<Int,SleepRole>()
                    repeat(readInt().also { require(it in 0..size) }) {
                        val i=readInt()
                        require(i in 0 until size && roles.put(i,SleepRole.valueOf(readUTF()))==null)
                    }
                    return roles
                }
                val hasRoles=available()>0 && wrapped
                val roles=if(hasRoles) readRoles(tasks.size) else emptyMap()
                val journal=if(hasRoles) readRoles(events.size) else emptyMap()
                val kinds=mutableMapOf<Int,String>()
                val balances=mutableMapOf<Int,Occurrence>()
                val currencies=mutableMapOf<Int,String>()
                var preferences:ByteArray?=null
                if(hasRoles && available()>0) {
                    val format=readInt()
                    require(format in 6..8)
                    repeat(readInt().also { require(it in 0..tasks.size) }) {
                        val i=readInt()
                        require(i in tasks.indices && kinds.put(i,readUTF())==null)
                    }
                    repeat(readInt().also { require(it in 0..events.size) }) {
                        val i=readInt()
                        require(i in events.indices && i !in balances)
                        balances[i]=events[i].copy(income=opt(),extraIncome=opt(),cycleStart=opt())
                    }
                    if(format>=7) repeat(readInt().also { require(it in 0..tasks.size) }) {
                        val i=readInt()
                        require(i in tasks.indices && currencies.put(i,readUTF())==null)
                    }
                    if(format==8) preferences=ByteArray(readInt().also {
                        require(it in 1..PortablePreferences.LIMIT && it<=available())
                    }).also(::readFully)
                }
                require(available()==0)
                Snapshot(tasks.mapIndexed { i,r -> r.copy(scheduledFor=queued[r.id],sleepRole=roles[i],activityType=kinds[i],currency=currencies[i] ?: DEFAULT_CURRENCY) },
                    events.mapIndexed { i,o -> balances[i] ?: if(i in journal) o.copy(sleepRole=journal[i]) else o },preferences).also { it.validate() }
            }
        } finally { plain.fill(0) }
    }

    fun read(stream:InputStream):ByteArray = stream.use {
        val output=ByteArrayOutputStream()
        val chunk=ByteArray(32768)
        while(true) {
            val n=it.read(chunk)
            if(n<0) break
            require(output.size()+n<=LIMIT)
            output.write(chunk,0,n)
        }
        output.toByteArray()
    }
}
