package net.sigmabeta.sage.crash

/**
 * An ANR trace as Android writes one, made up by hand from the code that prints it (see `AnrTrace.kt`);
 * nothing in it is from a real device. The [CANARY] is everywhere an app or a user can put text.
 */
internal val ANR_TRACE = """
Subject: Input dispatching timed out ($CANARY is not responding. Waited 5001ms for MotionEvent)

----- pid 4200 at 2025-01-01 10:20:30.123456789+0000 -----
Cmd line: com.example.app $CANARY
Build fingerprint: 'example/$CANARY:16/user/release-keys'
ABI: 'arm64'
Zygote loaded classes=26000 post zygote classes=4000
#1 dalvik.system.PathClassLoader: [/data/app/$CANARY/base.apk], parent #0

DALVIK THREADS (3):
"Signal Catcher" daemon prio=10 tid=6 Runnable
  | group="system" sCount=0 ucsCount=0 flags=0 obj=0x15340288 self=0xb400007a
  native: #00 pc 0000000000111111  /apex/com.android.art/lib64/libart.so (art::DumpNativeStack+108)
  (no managed stack frames)

"main" prio=5 tid=1 Native
  | group="$CANARY" sCount=1 ucsCount=0 flags=1 obj=0x72c5a8f0 self=0xb400007b
  | sysTid=4200 nice=-10 cgrp=top-app sched=0/0 handle=0x7c1f2d4500
  | state=S schedstat=( 1 2 3 ) utm=10 stm=5 core=3 HZ=100
  | stack=0x7fd0000000-0x7fd0002000 stackSize=8188KB
  | held mutexes=
  native: #00 pc 000000000008a0dc  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28) (BuildId: 0123abcd)
  native: #01 pc 0000000000045678  /data/app/~~Secret==/com.example.app-Secret==/base.apk (offset 1c4000) (load+120)
  native: #02 pc 0000000000056789  /data/user/0/com.example.app/files/$CANARY (???)
  native: #03 pc 0000000000067890  /data/app/~~Secret==/com.example.app-Secret==/lib/arm64/libsample.so ($CANARY+4)
  native: #04 pc 0000007f00001234  ???
  at com.example.app.Store.load(Native method)
  - waiting to lock <0x0a1b2c3d> (a $CANARY) held by thread 9
  at com.example.app.Store.<init>(Store.kt:42)
  - locked <0x0a1b2c3e> (a java.lang.Object)
  at a.b.c(SourceFile:7)
  at $CANARY(Secret.kt:1)
  at com.example.app.Store.read($CANARY)
  at com.example.app.MainActivity.onCreate(unavailable:12)
  ... repeated 4 times
  at android.os.Handler.dispatchMessage(Handler.java:110)

"$CANARY" prio=5 tid=9 Waiting
  | group="main" sCount=1 ucsCount=0 flags=1 obj=0x12345678 self=0xb400007c
  at com.example.app.Secret.wait(Secret.kt:9)

----- end 4200 -----

----- Waiting Channels: pid 4200 at 2025-01-01 10:20:31.123456789+0000 -----
Cmd line: $CANARY
""".trimStart()

/** The frames of [ANR_TRACE]'s main thread that may be sent, and no more of them than that. */
internal val ANR_STACK = listOf(
    "\t#00 pc 000000000008a0dc  libc.so (syscall+28)",
    "\t#01 pc 0000000000045678  base.apk (load+120)",
    "\t#03 pc 0000000000067890  libsample.so",
    "\tat com.example.app.Store.load(Native method)",
    "\tat com.example.app.Store.<init>(Store.kt:42)",
    "\tat a.b.c(SourceFile:7)",
    "\tat com.example.app.MainActivity.onCreate(unavailable:12)",
    "\tat android.os.Handler.dispatchMessage(Handler.java:110)",
).joinToString("\n")
