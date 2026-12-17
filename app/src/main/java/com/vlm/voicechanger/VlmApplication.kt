package com.vlm.voicechanger

import android.app.Application
import com.indidevs.android.adbeesh.config.AdbSessionConfig
import com.indidevs.android.privilegehub.providers.AdbPrivilege
import com.indidevs.android.privilegehub.providers.AdbPrivilegeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class VlmApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _adbStatus = MutableStateFlow("ADB: not elevated")
    val adbStatus: StateFlow<String> = _adbStatus.asStateFlow()
    private val acquireMutex = Mutex()

    @Volatile
    var adbPrivilege: AdbPrivilege? = null
        private set

    lateinit var adbProvider: AdbPrivilegeProvider
        private set

    val isElevated: Boolean get() = adbPrivilege != null

    override fun onCreate() {
        super.onCreate()
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        adbProvider = AdbPrivilegeProvider(
            context = this,
            pairingId = "vlm_stage1",
            sessionConfig = AdbSessionConfig.Builder()
                .identityName("VLM Stage 1")
                .build(),
            requiredPermissions = listOf(
                "android.permission.MODIFY_AUDIO_ROUTING",
                "android.permission.CAPTURE_AUDIO_OUTPUT",
            ),
            scope = applicationScope,
        )
    }

    suspend fun acquireAdb() {
        acquireMutex.withLock {
            if (adbPrivilege != null) {
                _adbStatus.value = "ADB: elevated"
                return
            }
            _adbStatus.value = "ADB: pairing and elevating…"
            adbProvider.acquire()
                .onSuccess { privilege ->
                    adbPrivilege = privilege
                    _adbStatus.value = "ADB: elevated"
                }
                .onFailure { error ->
                    _adbStatus.value = "ADB: failed — ${error.message ?: error.javaClass.simpleName}"
                }
        }
    }
}
