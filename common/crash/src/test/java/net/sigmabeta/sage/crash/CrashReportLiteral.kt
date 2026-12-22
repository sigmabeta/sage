package net.sigmabeta.sage.crash

/** A report exactly as installed apps have it on disk. Never edit it to make a test pass. */
internal val CRASH_12345_JSON = """
    {
        "timestampMs": 12345,
        "threadName": "importer-1",
        "exceptionClass": "java.lang.IllegalStateException",
        "message": "kaboom",
        "stackTrace": "java.lang.IllegalStateException: kaboom\n\tat com.example.app.Importer.run(Importer.kt:42)\n",
        "appVersionName": "1.2.3",
        "appVersionCode": 7,
        "appBuildBranch": "beta",
        "isDebugBuild": true,
        "recentErrors": [
            {
                "timestampMs": 100,
                "tag": "Loader",
                "thread": "io",
                "message": "load failed"
            }
        ]
    }
""".trimIndent()
