package net.sigmabeta.sage.crash

import java.io.ByteArrayOutputStream

/** Text that must never leave the device, as a user's own file, title or address would look. */
internal const val CANARY = "Secret Title for alice@example.org in /home/alice/Secret Title.txt"

/** What Android keeps of a thread named `OkHttp https://zelda-server/...`: its last 15 characters. */
internal const val HOST_TAIL = "elda-server/..."

/**
 * A tombstone as Android 16 writes one for a native crash, made up by hand from AOSP's `tombstone.proto`
 * (see `Tombstone.kt` for the revision); nothing in it is from a real device. Every field that can hold free
 * text has the [CANARY], two of the crashing thread's frames included; that thread's name is [HOST_TAIL].
 */
internal fun tombstone(
    signal: String = "SIGABRT",
    threadName: String = HOST_TAIL,
    tid: Long = 4242,
): ByteArray = tombstoneThroughCrashingThread(signal, threadName, tid) + restOfTombstone()

/** The part of [tombstone] that ends with the crashing thread: nothing after it is used. */
internal fun tombstoneThroughCrashingThread(
    signal: String = "SIGABRT",
    threadName: String = HOST_TAIL,
    tid: Long = 4242,
): ByteArray = proto {
    number(1, 1) // arch: ARM64
    text(2, "example/$CANARY:16/user/release-keys") // build_fingerprint
    text(3, CANARY) // revision
    text(4, "2025-01-01 $CANARY") // timestamp
    number(5, 4200) // pid
    number(6, tid)
    number(7, 10_123) // uid
    text(8, "u:r:untrusted_app:$CANARY") // selinux_label
    text(9, "com.example.app") // command_line
    text(9, CANARY)
    // signal_info
    message(10) {
        number(1, 6)
        text(2, signal)
        text(4, CANARY) // code_name
        message(10) { memoryDump() } // fault_adjacent_metadata
    }
    text(14, CANARY) // abort_message
    message(15) { text(1, CANARY) } // causes: human_readable
    // threads: a map entry
    message(16) {
        number(1, 4200)
        message(2) {
            number(1, 4200)
            text(2, CANARY)
            message(4) { frame(0x1111, "otherThread", 4, "/system/lib64/libother.so") }
        }
    }
    message(16) {
        number(1, tid)
        message(2) { crashingThread(threadName) }
    }
}

private fun restOfTombstone(): ByteArray = proto {
    // memory_mappings
    message(17) {
        number(1, 0x7000)
        text(7, "/data/user/0/com.example.app/files/$CANARY")
    }
    // log_buffers
    message(18) {
        text(1, "main")
        message(2) {
            text(5, CANARY)
            text(6, CANARY)
        }
    }
    // open_fds
    message(19) {
        number(1, 42)
        text(2, "/storage/emulated/0/$CANARY")
        text(3, CANARY)
    }
    number(20, 77) // process_uptime
    // crash_details
    message(21) {
        text(1, CANARY)
        text(2, CANARY)
    }
    // guest_threads
    message(25) {
        number(1, 4242)
        message(2) { text(2, CANARY) }
    }
}

/** The frames of [tombstone]'s crashing thread that may be sent, and no more of them than that. */
internal val TOMBSTONE_STACK = listOf(
    "\t#00 pc 000000000004f3a8  libc.so (abort+180)",
    "\t#01 pc 0000000000012340  libsample_codec.so (sample::Decoder::decode+64)",
    "\t#02 pc 0000000000023450  libsample.so",
    "\t#03 pc 0000000000003000  (com.example.app.Decoder.decode+12)",
    "\t#06 pc 0000000000006000  base.odex (com.example.app.MainActivity.<init>)",
).joinToString("\n")

private fun ProtoWriter.crashingThread(name: String) {
    number(1, 4242)
    text(2, name)
    // registers
    message(3) {
        text(1, CANARY)
        number(2, 0x5ec4e7)
    }
    val install = "/data/app/~~Secret==/com.example.app-Secret=="
    message(4) { frame(0x4f3a8, "abort", 180, "/apex/com.android.runtime/lib64/bionic/libc.so") }
    message(4) {
        frame(0x12340, "sample::Decoder::decode(std::string const&, int)", 64, "$install/base.apk!libsample_codec.so")
    }
    message(4) { frame(0x23450, CANARY, 8, "$install/lib/arm64/libsample.so") }
    message(4) { frame(0x3000, "com.example.app.Decoder.decode", 12, "/data/user/0/com.example.app/files/$CANARY") }
    message(4) { frame(0x4000, CANARY, 16, CANARY) }
    message(4) { frame(0x7f00005000, "", 0, "<anonymous:7f00000000>") }
    message(4) { frame(0x6000, "com.example.app.MainActivity.<init>", 0, "$install/oat/arm64/base.odex") }
    message(5) { memoryDump() }
    text(7, CANARY) // backtrace_note
    text(9, "/data/user/0/com.example.app/files/$CANARY") // unreadable_elf_files
}

internal fun ProtoWriter.frame(relPc: Long, function: String, offset: Long, file: String) {
    number(1, relPc)
    number(2, 0x7f00000000 + relPc) // pc
    number(3, 0x7ff0000000) // sp
    text(4, function)
    number(5, offset)
    text(6, file)
    number(7, 0) // file_map_offset
    text(8, CANARY) // build_id
}

private fun ProtoWriter.memoryDump() {
    text(1, "x0")
    text(2, CANARY)
    text(4, CANARY)
}

internal fun proto(build: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(build).toByteArray()

/** Just enough of protobuf's wire format to write a fixture. */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun number(field: Int, value: Long) {
        varint(field.toLong() shl 3)
        varint(value)
    }

    fun text(field: Int, value: String) = bytes(field, value.encodeToByteArray())

    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, proto(build))

    fun bytes(field: Int, value: ByteArray) {
        varint((field.toLong() shl 3) or 2)
        varint(value.size.toLong())
        out.write(value, 0, value.size)
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun varint(value: Long) {
        var rest = value
        while (rest and 0x7f.inv() != 0L) {
            out.write((rest and 0x7f or 0x80).toInt())
            rest = rest ushr 7
        }
        out.write(rest.toInt())
    }
}
