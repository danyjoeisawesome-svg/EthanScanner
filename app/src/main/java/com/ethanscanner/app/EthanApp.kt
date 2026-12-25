package com.ethanscanner.app

import android.app.Application
import com.ethanscanner.app.data.Exporter
import com.ethanscanner.app.data.TextReader
import com.ethanscanner.app.data.Vault

class EthanApp : Application() {
    val vault by lazy { Vault(this) }
    val reader by lazy { TextReader(this) }
    val exporter by lazy { Exporter(this, vault) }
}
