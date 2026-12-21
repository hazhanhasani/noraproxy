package com.v2ray.ang.ui.main

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal sealed interface NoraManifestJournalState {
    data object Empty : NoraManifestJournalState
    data object Corrupt : NoraManifestJournalState
    data class Record(val revision: Long, val envelope: ByteArray) : NoraManifestJournalState
}

internal interface NoraManifestJournal {
    fun read(): NoraManifestJournalState
    fun write(record: NoraManifestJournalState.Record): Boolean
}

/**
 * Caller is the UI process's background repository. There is no fetch/endpoint or
 * live activation here. Rejected downloads never replace the last verified file.
 */
internal class NoraThemeManifestRepository(
    private val validator: NoraThemeManifestValidator,
    private val journal: NoraManifestJournal
) {
    fun current(now: Long): NoraThemeManifest? = synchronized(lock) {
        val record = journal.read() as? NoraManifestJournalState.Record ?: return@synchronized null
        validator.verify(record.envelope, now)?.takeIf { it.revision == record.revision }
    }

    fun accept(received: ByteArray, now: Long): Boolean {
        if (received.size !in 1..NoraThemeManifestValidator.MAX_ENVELOPE_BYTES) return false
        val immutable = received.copyOf()
        val candidate = validator.verify(immutable, now) ?: return false
        return synchronized(lock) {
            val floor = when (val state = journal.read()) {
                NoraManifestJournalState.Empty -> 0
                NoraManifestJournalState.Corrupt -> return@synchronized false
                is NoraManifestJournalState.Record -> state.revision
            }
            candidate.revision > floor &&
                journal.write(NoraManifestJournalState.Record(candidate.revision, immutable))
        }
    }

    companion object {
        private val lock = Any()
    }
}

/** The exact accepted bytes and persisted high-water revision are one durability transaction. */
internal class NoraAtomicManifestJournal internal constructor(private val base: File) : NoraManifestJournal {
    private val file = AtomicFile(base)

    override fun read(): NoraManifestJournalState {
        return try {
            DataInputStream(file.openRead()).use(NoraManifestJournalCodec::read)
        } catch (_: FileNotFoundException) {
            if (base.exists() || File(base.path + ".bak").exists() || File(base.path + ".new").exists()) {
                NoraManifestJournalState.Corrupt
            } else {
                NoraManifestJournalState.Empty
            }
        } catch (_: IOException) {
            NoraManifestJournalState.Corrupt
        }
    }

    override fun write(record: NoraManifestJournalState.Record): Boolean {
        val out = try {
            file.startWrite()
        } catch (_: IOException) {
            return false
        }
        return try {
            NoraManifestJournalCodec.write(DataOutputStream(out), record)
            out.fd.sync()
            file.finishWrite(out)
            // Android AtomicFile reports some rename/close failures via its system logs.
            // Do not present an acceptance unless the durable state reads back exactly.
            val saved = read() as? NoraManifestJournalState.Record
            saved?.revision == record.revision && saved.envelope.contentEquals(record.envelope)
        } catch (_: IOException) {
            file.failWrite(out)
            false
        }
    }

    companion object {
        fun inAppStorage(context: Context) =
            NoraAtomicManifestJournal(File(context.applicationContext.noBackupFilesDir, "nora-theme-v1"))
    }
}

internal object NoraManifestJournalCodec {
    private const val MAGIC = 0x4E544D31 // NTM1

    fun read(input: DataInputStream): NoraManifestJournalState {
        if (input.readInt() != MAGIC) return NoraManifestJournalState.Corrupt
        val revision = input.readLong()
        val length = input.readInt()
        if (revision !in 1..NoraThemeManifestValidator.MAX_REVISION ||
            length !in 1..NoraThemeManifestValidator.MAX_ENVELOPE_BYTES
        ) return NoraManifestJournalState.Corrupt
        val bytes = ByteArray(length).also { input.readFully(it) }
        if (input.read() != -1) return NoraManifestJournalState.Corrupt
        return NoraManifestJournalState.Record(revision, bytes)
    }

    fun write(output: DataOutputStream, record: NoraManifestJournalState.Record) {
        require(record.revision in 1..NoraThemeManifestValidator.MAX_REVISION &&
            record.envelope.size in 1..NoraThemeManifestValidator.MAX_ENVELOPE_BYTES)
        output.writeInt(MAGIC)
        output.writeLong(record.revision)
        output.writeInt(record.envelope.size)
        output.write(record.envelope)
        output.flush()
    }
}
