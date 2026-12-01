package com.aegimobile.studio

object NativeBridge {
    init {
        System.loadLibrary("aegi_native")
    }

    external fun nativeSummarizeAss(source: String): String
    external fun nativeBuildStatus(): String
}
