package com.example.ringo.core.diagnostics

import com.example.ringo.core.security.KeystoreCrypto
import com.example.ringo.data.db.DiagnosticLogDao
import com.example.ringo.data.db.DiagnosticLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class DiagnosticsLogger(
    private val dao: DiagnosticLogDao,
    private val knownSecretsProvider: () -> List<String> = { emptyList() }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val recentLogs: Flow<List<DiagnosticLogEntity>> = dao.observeRecent()

    fun info(tag: String, msg: String) = log("INFO", tag, msg)
    fun warn(tag: String, msg: String) = log("WARN", tag, msg)
    fun error(tag: String, msg: String) = log("ERROR", tag, msg)

    private fun log(level: String, tag: String, msg: String) {
        val safeMsg = KeystoreCrypto.scrubSecrets(msg, knownSecretsProvider())
        scope.launch {
            runCatching {
                dao.insert(DiagnosticLogEntity(tag = tag, level = level, message = safeMsg))
            }
        }
    }

    suspend fun clear() {
        dao.clear()
    }
}
